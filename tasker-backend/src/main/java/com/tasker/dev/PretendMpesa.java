package com.tasker.dev;

import com.tasker.payment.GatewayResult;
import com.tasker.payment.PaymentCheck;
import com.tasker.payment.PaymentGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import tools.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * M-Pesa on your own computer and in the demo, without keys and without money. This folder is not in the finished server.
 * Every payment succeeds after about 15 seconds (5 in the demo), except from a phone number that ends with:
 * 91 (not enough money), 92 (cancelled on the phone), 93 (M-Pesa does not take the request), 94 (no answer for a long time).
 * With MPESA_CONSUMER_KEY set, the real sandbox is used instead.
 */
@Component
@Primary
@Profile({"dev", "demo"})
@ConditionalOnExpression("'${mpesa.consumer-key:}'.isEmpty()")
public class PretendMpesa implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(PretendMpesa.class);
    private final Duration typingThePin;

    private record Prompt(String phone, Instant at) {}

    private final Map<String, Prompt> prompts = new ConcurrentHashMap<>();
    private final RestTemplate http;
    private final ObjectMapper json;
    private final Clock clock;
    private final int port;

    PretendMpesa(RestTemplate http, ObjectMapper json, Clock clock, @Value("${server.port}") int port,
                 @Value("${app.pretend-mpesa-seconds:15}") int seconds) {
        this.typingThePin = Duration.ofSeconds(seconds);
        this.http = http;
        this.json = json;
        this.clock = clock;
        this.port = port;
    }

    @Override
    public GatewayResult requestPayment(String phoneNumber, int amountKes, String reference, String token) {
        if (phoneNumber.endsWith("93")) return new GatewayResult.Rejected("pretended");
        String id = "ws_pretend_" + UUID.randomUUID();
        prompts.put(id, new Prompt(phoneNumber, clock.instant()));
        log.info("Pretend M-Pesa: {} is asked for KES {}", phoneNumber, amountKes);
        if (phoneNumber.endsWith("91") || phoneNumber.endsWith("92")) {
            send("stk", token, Map.of("Body", Map.of("stkCallback", Map.of("CheckoutRequestID", id, "ResultCode", phoneNumber.endsWith("91") ? 1 : 1032))));
        } else if (!phoneNumber.endsWith("94")) {
            send("stk", token, Map.of("Body", Map.of("stkCallback", Map.of("CheckoutRequestID", id, "ResultCode", 0, "CallbackMetadata", Map.of("Item", java.util.List.of(
                    Map.of("Name", "Amount", "Value", amountKes), Map.of("Name", "MpesaReceiptNumber", "Value", receipt())))))));
        }
        return new GatewayResult.Accepted(id);
    }

    @Override
    public PaymentCheck checkPayment(String checkoutId) {
        Prompt prompt = prompts.get(checkoutId);
        if (prompt == null || prompt.phone().endsWith("94") || clock.instant().isBefore(prompt.at().plus(typingThePin))) return new PaymentCheck.NotClear();
        return prompt.phone().endsWith("91") ? new PaymentCheck.Failed("1") : prompt.phone().endsWith("92") ? new PaymentCheck.Failed("1032") : new PaymentCheck.Paid();
    }

    @Override
    public GatewayResult payOut(String phoneNumber, int amountKes, String ourId, String token) {
        log.info("Pretend M-Pesa: KES {} goes to {}", amountKes, phoneNumber);
        send("transfer", token, Map.of("Result", Map.of("ResultCode", 0, "OriginatorConversationID", ourId, "TransactionID", receipt())));
        return new GatewayResult.Accepted("AG_pretend_" + ourId);
    }

    @Override
    public GatewayResult reverse(String receipt, int amountKes, String token) {
        String id = "AG_pretend_" + UUID.randomUUID();
        log.info("Pretend M-Pesa: payment {} of KES {} goes back", receipt, amountKes);
        send("transfer", token, Map.of("Result", Map.of("ResultCode", 0, "ConversationID", id, "TransactionID", receipt())));
        return new GatewayResult.Accepted(id);
    }

    @Override
    public GatewayResult askAboutTransfer(String id, String token) {
        return new GatewayResult.Accepted("AG_pretend_" + UUID.randomUUID());
    }

    /** Through the same door as the real messages. */
    private void send(String kind, String token, Map<String, Object> message) {
        CompletableFuture.runAsync(() -> http.postForLocation("http://localhost:" + port + "/api/v1/hooks/mpesa/" + kind + "/" + token,
                        asJson(message)),
                CompletableFuture.delayedExecutor(typingThePin.toSeconds() + 1, TimeUnit.SECONDS));
    }

    private HttpEntity<String> asJson(Map<String, Object> message) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(json.writeValueAsString(message), headers);
    }

    private static String receipt() {
        return "TEST" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(java.util.Locale.ROOT);
    }
}
