package com.tasker.config;

import org.springframework.beans.factory.InitializingBean;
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
 */
@Component
public class SecretsCheck implements InitializingBean {

    static final String SANDBOX = "https://sandbox.safaricom.co.ke";

    private static final List<String> REQUIRED = List.of(
            "app.jwt.secret", "app.data-key", "sms.username", "sms.api-key", "mpesa.consumer-key", "mpesa.consumer-secret", "mpesa.passkey",
            "mpesa.shortcode", "mpesa.initiator-name", "mpesa.security-credential", "mpesa.callback-base-url", "spring.datasource.password");

    /** Every secret-like value that is or was written in this repository. */
    private static final Set<String> PUBLIC_VALUES = Set.of(
            "defaultDevSecretKeyThatIsAtLeast256BitsLong12345", "development-only-not-a-secret-0123456789",
            "development-only-not-a-data-key-0123456789",
            "sandbox_key", "sandbox_secret", "sandbox_passkey", "https://your-domain.com", "postgres");

    private final Environment environment;

    public SecretsCheck(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void afterPropertiesSet() {
        List<String> problems = new ArrayList<>();
        if (!SANDBOX.equals(environment.getProperty("mpesa.base-url"))) {
            problems.add("mpesa.base-url must be the M-Pesa sandbox");
        }
        for (String name : List.of("app.jwt.secret", "app.data-key")) {
            if (environment.getProperty(name, "").getBytes(StandardCharsets.UTF_8).length < 32) {
                problems.add(name + " needs at least 32 characters");
            }
        }
        if (!environment.acceptsProfiles(Profiles.of("dev"))) {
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
