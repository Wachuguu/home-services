package com.tasker.payment;

import com.tasker.config.MpesaConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/** Talks to Safaricom's Daraja. */
@Component
public class DarajaGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(DarajaGateway.class);
    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {};

    private final MpesaConfig config;
    private final RestTemplate http;
    private final Clock clock;

    public DarajaGateway(MpesaConfig config, RestTemplate http, Clock clock) {
        this.config = config;
        this.http = http;
        this.clock = clock;
    }

    @Override
    public GatewayResult requestPayment(String phoneNumber, BigDecimal amount, String accountReference) {
        String timestamp = LocalDateTime.now(clock.withZone(NAIROBI)).format(TIMESTAMP);
        Map<String, Object> body = new HashMap<>();
        body.put("BusinessShortCode", config.getShortcode());
        body.put("Password", base64(config.getShortcode() + config.getPasskey() + timestamp));
        body.put("Timestamp", timestamp);
        body.put("TransactionType", "CustomerPayBillOnline");
        body.put("Amount", amount);
        body.put("PartyA", phoneNumber);
        body.put("PartyB", config.getShortcode());
        body.put("PhoneNumber", phoneNumber);
        body.put("CallBackURL", config.getCallbackBaseUrl() + "/api/v1/mpesa/stk-callback");
        body.put("AccountReference", accountReference);
        body.put("TransactionDesc", "Payment for Job");
        return send("/mpesa/stkpush/v1/processrequest", body, "CheckoutRequestID");
    }

    @Override
    public GatewayResult payOut(String phoneNumber, BigDecimal amount, String remarks) {
        // Needs the initiator's credentials. They are added with payouts in Group 6.
        return new GatewayResult.Rejected("Payouts are not built yet");
    }

    private GatewayResult send(String path, Map<String, Object> body, String referenceField) {
        String token;
        try {
            token = accessToken();
        } catch (RestClientException e) {
            log.warn("M-Pesa login failed: {}", e.getClass().getSimpleName());
            return new GatewayResult.Rejected("Could not log in to M-Pesa"); // nothing was sent
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            Map<String, Object> answer =
                    http.exchange(config.getBaseUrl() + path, HttpMethod.POST, new HttpEntity<>(body, headers), JSON).getBody();
            if (answer == null || answer.get("ResponseCode") == null) {
                return new GatewayResult.Unknown("M-Pesa sent an answer we cannot read");
            }
            if (!"0".equals(answer.get("ResponseCode").toString())) {
                return new GatewayResult.Rejected("M-Pesa refused, code " + answer.get("ResponseCode"));
            }
            return answer.get(referenceField) instanceof String reference && !reference.isBlank()
                    ? new GatewayResult.Accepted(reference)
                    : new GatewayResult.Unknown("M-Pesa accepted without a reference");
        } catch (HttpClientErrorException e) {
            log.warn("M-Pesa refused a request: {}", e.getStatusCode());
            return new GatewayResult.Rejected("M-Pesa refused, status " + e.getStatusCode().value());
        } catch (RestClientException e) {
            log.warn("No clear answer from M-Pesa: {}", e.getClass().getSimpleName());
            return new GatewayResult.Unknown("No clear answer from M-Pesa");
        }
    }

    private String accessToken() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBasicAuth(config.getConsumerKey(), config.getConsumerSecret());
        Map<String, Object> answer = http.exchange(
                config.getBaseUrl() + "/oauth/v1/generate?grant_type=client_credentials",
                HttpMethod.GET, new HttpEntity<>(headers), JSON).getBody();
        if (answer == null || !(answer.get("access_token") instanceof String token)) {
            throw new RestClientException("No access token in the answer");
        }
        return token;
    }

    private static String base64(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }
}
