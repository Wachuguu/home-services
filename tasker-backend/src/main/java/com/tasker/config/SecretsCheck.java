package com.tasker.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * SYS-05. The server refuses to start when a secret is missing or is a value that anyone can read
 * in this repository. Only the development profile may use such values, and that profile's
 * settings are not inside the finished server. Real M-Pesa is refused everywhere (A-15).
 * This runs before anything else, so a refused server never touches a database.
 * The demo is another build: the real server refuses to be a demo, and the demo refuses real keys and other databases.
 */
@Component
public class SecretsCheck implements BeanFactoryPostProcessor, EnvironmentAware {

    static final String SANDBOX = "https://sandbox.safaricom.co.ke";

    private static final List<String> REQUIRED = List.of(
            "app.jwt.secret", "app.data-key", "sms.username", "sms.api-key", "mpesa.consumer-key", "mpesa.consumer-secret", "mpesa.passkey",
            "mpesa.shortcode", "mpesa.initiator-name", "mpesa.security-credential", "mpesa.callback-base-url", "spring.datasource.password");

    /** Every secret-like value that is or was written in this repository. */
    private static final Set<String> PUBLIC_VALUES = Set.of(
            "defaultDevSecretKeyThatIsAtLeast256BitsLong12345", "development-only-not-a-secret-0123456789",
            "development-only-not-a-data-key-0123456789",
            "sandbox_key", "sandbox_secret", "sandbox_passkey", "https://your-domain.com", "postgres");

    /** The demo's own database, thrown away every day. */
    static final String DEMO_DATABASE = "jdbc:postgresql://localhost:5432/zeidi_demo";

    /** Settings that only a real server has. */
    private static final List<String> NOT_IN_A_DEMO = List.of(
            "sms.username", "sms.api-key", "mpesa.consumer-key", "mpesa.consumer-secret", "mpesa.passkey", "mpesa.shortcode",
            "mpesa.initiator-name", "mpesa.security-credential", "mpesa.callback-base-url", "ADMIN_PHONE", "ADMIN_PASSWORD");

    private final boolean demoBuild;
    private Environment environment;

    public SecretsCheck() {
        this(SecretsCheck.class.getResource("/application-demo.yml") != null);
    }

    /** @param demoBuild the demo's files are inside. They are left out of the real server (see pom.xml). */
    SecretsCheck(boolean demoBuild) {
        this.demoBuild = demoBuild;
    }

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beans) {
        check();
    }

    void check() {
        List<String> problems = new ArrayList<>();
        boolean demo = environment.acceptsProfiles(Profiles.of("demo"));
        if (demo && !demoBuild) {
            throw new IllegalStateException("The server will not start: this is the real server, and it never runs as a demo");
        }
        if (demo) {
            if (environment.acceptsProfiles(Profiles.of("dev"))) {
                problems.add("a demo has no development accounts");
            }
            if (!DEMO_DATABASE.equals(environment.getProperty("spring.datasource.url"))) {
                problems.add("a demo only uses its own database");
            }
            NOT_IN_A_DEMO.stream().filter(name -> !environment.getProperty(name, "").isBlank()).forEach(name -> problems.add(name + " does not belong in a demo"));
        }
        if (!SANDBOX.equals(environment.getProperty("mpesa.base-url"))) {
            problems.add("mpesa.base-url must be the M-Pesa sandbox");
        }
        for (String name : List.of("app.jwt.secret", "app.data-key")) {
            if (environment.getProperty(name, "").getBytes(StandardCharsets.UTF_8).length < 32) {
                problems.add(name + " needs at least 32 characters");
            }
        }
        if (!demo && !environment.acceptsProfiles(Profiles.of("dev"))) {
            if (environment.getProperty("app.web.allowed-origins", "").contains("*")) {
                problems.add("app.web.allowed-origins must list exact addresses, without *");
            }
            // 0700 000 000 was only a sample in the drawings. People in trouble must reach somebody.
            if (com.tasker.account.PhoneNumbers.find(environment.getProperty("app.support-phone", "")).filter(phone -> !phone.equals("+254700000000")).isEmpty()) {
                problems.add("app.support-phone must be our real support number");
            }
            for (String name : REQUIRED) {
                String value = environment.getProperty(name, "");
                if (value.isBlank()) {
                    problems.add(name + " is missing");
                } else if (PUBLIC_VALUES.contains(value)) {
                    problems.add(name + " still has its example value");
                }
            }
        }
        if (!problems.isEmpty()) {
            // Names only. A secret's value never goes into the logs.
            throw new IllegalStateException("The server will not start: " + String.join("; ", problems));
        }
    }
}
