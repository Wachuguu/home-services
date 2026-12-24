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

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Talks to Safaricom's Daraja. */
@Component
public class DarajaGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(DarajaGateway.class);
    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {};
    /** Only results that certainly mean "not paid". Anything else is asked about again. */
    private static final Set<String> NOT_PAID = Set.of("1", "17", "1019", "1025", "1032", "1037", "2001");

    private final MpesaConfig config;
    private final RestTemplate http;
    private final Clock clock;

    public DarajaGateway(MpesaConfig config, RestTemplate http, Clock clock) {
        this.config = config;
        this.http = http;
        this.clock = clock;
    }

    @Override
    public GatewayResult requestPayment(String phoneNumber, int amountKes, String reference, String token) {
        Map<String, Object> body = withPassword();
        body.put("TransactionType", "CustomerPayBillOnline");
        body.put("Amount", amountKes);
        body.put("PartyA", digits(phoneNumber));
        body.put("PartyB", config.getShortcode());
        body.put("PhoneNumber", digits(phoneNumber));
        body.put("CallBackURL", hook("stk", token));
        body.put("AccountReference", reference);
        body.put("TransactionDesc", "Zeidi booking"); // at most 13 characters
        return send("/mpesa/stkpush/v1/processrequest", body, "CheckoutRequestID");
    }

    @Override
    public PaymentCheck checkPayment(String checkoutId) {
        Map<String, Object> body = withPassword();
        body.put("CheckoutRequestID", checkoutId);
        try {
            Map<String, Object> answer = post("/mpesa/stkpushquery/v1/query", body, accessToken());
            Object result = answer == null ? null : answer.get("ResultCode");
            if (result == null || !"0".equals(String.valueOf(answer.get("ResponseCode")))
                    || !checkoutId.equals(answer.get("CheckoutRequestID"))) {
                return new PaymentCheck.NotClear();
            }
            String code = result.toString();
            if (code.equals("0")) return new PaymentCheck.Paid();
            if (NOT_PAID.contains(code)) return new PaymentCheck.Failed(code);
            log.warn("M-Pesa answered a payment check with code {}, which we do not know", code);
        } catch (RestClientException e) {
            // Daraja also answers with an error while the client is still typing the PIN.
            log.info("No clear answer to a payment check: {}", e.getClass().getSimpleName());
        }
        return new PaymentCheck.NotClear();
    }

    @Override
    public GatewayResult payOut(String phoneNumber, int amountKes, String ourId, String token) {
        Map<String, Object> body = new HashMap<>();
        body.put("OriginatorConversationID", ourId);
        body.put("InitiatorName", config.getInitiatorName());
        body.put("SecurityCredential", config.getSecurityCredential());
        body.put("CommandID", "BusinessPayment");
        body.put("Amount", amountKes);
        body.put("PartyA", config.getShortcode());
        body.put("PartyB", digits(phoneNumber));
        body.put("Remarks", "Zeidi");
        body.put("Occassion", ""); // spelled like this by Safaricom
        return sendTransfer("/mpesa/b2c/v3/paymentrequest", body, "transfer", token);
    }

    @Override
    public GatewayResult reverse(String receipt, int amountKes, String token) {
        Map<String, Object> body = new HashMap<>();
        body.put("Initiator", config.getInitiatorName());
        body.put("SecurityCredential", config.getSecurityCredential());
        body.put("CommandID", "TransactionReversal");
        body.put("TransactionID", receipt);
        body.put("Amount", amountKes);
        body.put("ReceiverParty", config.getShortcode());
        body.put("RecieverIdentifierType", "11"); // spelled like this by Safaricom
        body.put("Remarks", "Zeidi refund");
        return sendTransfer("/mpesa/reversal/v1/request", body, "transfer", token);
    }

    @Override
    public GatewayResult askAboutTransfer(String id, String token) {
        Map<String, Object> body = new HashMap<>();
        body.put("Initiator", config.getInitiatorName());
        body.put("SecurityCredential", config.getSecurityCredential());
        body.put("CommandID", "TransactionStatusQuery");
        body.put("OriginalConversationID", id);
        body.put("PartyA", config.getShortcode());
        body.put("IdentifierType", "4");
        body.put("Remarks", "Zeidi");
        body.put("Occasion", "");
        return sendTransfer("/mpesa/transactionstatus/v1/query", body, "transfer-check", token);
    }

    // ---- sending

    private GatewayResult sendTransfer(String path, Map<String, Object> body, String kind, String token) {
        if (isEmpty(config.getInitiatorName()) || isEmpty(config.getSecurityCredential())) {
            return new GatewayResult.Rejected("The M-Pesa initiator is not set up"); // nothing was sent
        }
        body.put("ResultURL", hook(kind, token));
        // A question that ran out of time has no answer. That is not the same as a transfer that did.
        body.put("QueueTimeOutURL", hook(kind.equals("transfer") ? "transfer-timeout" : kind, token));
        return send(path, body, "ConversationID");
    }

    private GatewayResult send(String path, Map<String, Object> body, String referenceField) {
        String token;
        try {
            token = accessToken();
        } catch (RestClientException e) {
            log.warn("M-Pesa login failed: {}", e.getClass().getSimpleName());
            return new GatewayResult.Rejected("Could not log in to M-Pesa"); // nothing was sent
        }
        try {
            Map<String, Object> answer = post(path, body, token);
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
            return e.getStatusCode().value() == 408 ? new GatewayResult.Unknown("M-Pesa ran out of time")
                    : new GatewayResult.Rejected("M-Pesa refused, status " + e.getStatusCode().value());
        } catch (RestClientException e) {
            log.warn("No clear answer from M-Pesa: {}", e.getClass().getSimpleName());
            return new GatewayResult.Unknown("No clear answer from M-Pesa");
        }
    }

    private Map<String, Object> post(String path, Map<String, Object> body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(config.getBaseUrl() + path, HttpMethod.POST, new HttpEntity<>(body, headers), JSON).getBody();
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

    private Map<String, Object> withPassword() {
        String timestamp = LocalDateTime.now(clock.withZone(NAIROBI)).format(TIMESTAMP);
        Map<String, Object> body = new HashMap<>();
        body.put("BusinessShortCode", config.getShortcode());
        body.put("Password", Base64.getEncoder().encodeToString(
                (config.getShortcode() + config.getPasskey() + timestamp).getBytes(StandardCharsets.UTF_8)));
        body.put("Timestamp", timestamp);
        return body;
    }

    private String hook(String kind, String token) {
        return config.getCallbackBaseUrl() + "/api/v1/hooks/mpesa/" + kind + "/" + token;
    }

    /** M-Pesa writes 254712345678, without the plus. */
    private static String digits(String phoneNumber) {
        return phoneNumber.replace("+", "");
    }

    private static boolean isEmpty(String value) {
        return value == null || value.isBlank();
    }
}
