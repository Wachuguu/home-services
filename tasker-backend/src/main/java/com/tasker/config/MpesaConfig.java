package com.tasker.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** The M-Pesa settings, read from environment variables. SecretsCheck refuses to start with missing keys or a live address. */
@Configuration
@ConfigurationProperties(prefix = "mpesa")
@Getter
@Setter
public class MpesaConfig {
    private String consumerKey;
    private String consumerSecret;
    private String passkey;
    private String shortcode;
    private String initiatorName;
    private String securityCredential;
    private String callbackBaseUrl;
    private String baseUrl;
}
