package com.tasker.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SYS-05: missing or known secrets stop the server, and only the M-Pesa sandbox is accepted. */
class SecretsCheckTest {

    private final MockEnvironment settings = new MockEnvironment()
            .withProperty("app.jwt.secret", "k3Jq9vTz7mXw2RbYc8LsNf5HdGp4Ea6U")
            .withProperty("app.data-key", "Zb4Wm8Xr2Qk6Tn9Vc3Ys7Jd5Hf1Lg0Pa")
            .withProperty("sms.username", "sandbox")
            .withProperty("sms.api-key", "sms-1")
            .withProperty("spring.datasource.password", "a-real-database-password")
            .withProperty("mpesa.consumer-key", "ck-1")
            .withProperty("mpesa.consumer-secret", "cs-1")
            .withProperty("mpesa.passkey", "pk-1")
            .withProperty("mpesa.shortcode", "174379")
            .withProperty("mpesa.initiator-name", "in-1")
            .withProperty("app.support-phone", "0722 123 456")
            .withProperty("mpesa.security-credential", "sc-1")
            .withProperty("mpesa.callback-base-url", "https://api.example.co.ke")
            .withProperty("mpesa.base-url", "https://sandbox.safaricom.co.ke");

    @Test
    void startsWhenEverySecretIsSet() {
        assertThatCode(this::check).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"app.jwt.secret", "app.data-key", "sms.username", "sms.api-key", "mpesa.consumer-key", "mpesa.consumer-secret", "mpesa.passkey",
            "mpesa.shortcode", "mpesa.initiator-name", "mpesa.security-credential", "mpesa.callback-base-url", "spring.datasource.password"})
    void refusesAMissingSecret(String name) {
        settings.setProperty(name, "");
        assertThatThrownBy(this::check).hasMessageContaining(name);
    }

    @ParameterizedTest
    @CsvSource({
            "app.jwt.secret, defaultDevSecretKeyThatIsAtLeast256BitsLong12345",
            "app.jwt.secret, development-only-not-a-secret-0123456789",
            "app.data-key, development-only-not-a-data-key-0123456789",
            "mpesa.consumer-key, sandbox_key",
            "mpesa.passkey, sandbox_passkey",
            "mpesa.callback-base-url, https://your-domain.com",
            "spring.datasource.password, postgres"})
    void refusesAValueThatIsInTheRepository(String name, String value) {
        settings.setProperty(name, value);
        assertThatThrownBy(this::check).hasMessageContaining(name).hasMessageNotContaining(value);
    }

    @Test
    void refusesAShortLoginSecretEvenInDevelopment() {
        settings.setActiveProfiles("dev");
        settings.setProperty("app.jwt.secret", "short");
        assertThatThrownBy(this::check).hasMessageContaining("app.jwt.secret");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://api.safaricom.co.ke", "https://sandbox.safaricom.co.ke.evil.example", ""})
    void refusesAnythingButTheSandboxEvenInDevelopment(String address) {
        settings.setActiveProfiles("dev");
        settings.setProperty("mpesa.base-url", address);
        assertThatThrownBy(this::check).hasMessageContaining("mpesa.base-url");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0700 000 000", "0700000000", "+254700000000", "call us"})
    void refusesToOpenWithoutARealSupportNumber(String phone) {
        settings.setProperty("app.support-phone", phone);
        assertThatThrownBy(this::check).hasMessageContaining("app.support-phone");
        settings.setActiveProfiles("dev");
        assertThatCode(this::check).doesNotThrowAnyException();
    }

    @Test
    void refusesToOpenTheApiToEveryWebsite() {
        settings.setProperty("app.web.allowed-origins", "https://*");
        assertThatThrownBy(this::check).hasMessageContaining("app.web.allowed-origins");
    }

    private void check() {
        new SecretsCheck(settings).afterPropertiesSet();
    }
}
