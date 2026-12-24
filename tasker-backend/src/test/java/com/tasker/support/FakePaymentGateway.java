package com.tasker.support;

import com.tasker.payment.GatewayResult;
import com.tasker.payment.PaymentCheck;
import com.tasker.payment.PaymentGateway;

import java.util.*;

/** M-Pesa for tests. Accepts every request and confirms nothing, unless the test says so. */
public class FakePaymentGateway implements PaymentGateway {

    /** @param to the phone, the receipt or the ID the request is about
     *  @param id our ID for money we send, M-Pesa's own ID for the rest */
    public record Request(String kind, String to, Integer amount, String id, String token) {}

    private final List<Request> requests = new ArrayList<>();
    private final Deque<GatewayResult> nextAnswers = new ArrayDeque<>();
    private final Map<String, PaymentCheck> checks = new HashMap<>();
    private int counter;

    public synchronized void nextAnswer(GatewayResult answer) { nextAnswers.add(answer); }

    /** What M-Pesa says when we ask about this payment request. */
    public synchronized void truth(String checkoutId, PaymentCheck check) { checks.put(checkoutId, check); }

    public synchronized List<Request> requests() { return List.copyOf(requests); }

    public synchronized List<Request> requests(String kind) {
        return requests.stream().filter(request -> request.kind().equals(kind)).toList();
    }

    public synchronized void reset() {
        requests.clear();
        nextAnswers.clear();
        checks.clear();
    }

    @Override
    public synchronized GatewayResult requestPayment(String phoneNumber, int amountKes, String reference, String token) {
        if (reference.length() > 12) throw new AssertionError("M-Pesa allows 12 characters");
        String checkoutId = "ws_CO_test_" + ++counter;
        return answer(new Request("PAYMENT", phoneNumber, amountKes, checkoutId, token), checkoutId);
    }

    @Override
    public synchronized PaymentCheck checkPayment(String checkoutId) {
        return checks.getOrDefault(checkoutId, new PaymentCheck.NotClear());
    }

    @Override
    public synchronized GatewayResult payOut(String phoneNumber, int amountKes, String ourId, String token) {
        return answer(new Request("PAYOUT", phoneNumber, amountKes, ourId, token), "AG_test_" + ++counter);
    }

    @Override
    public synchronized GatewayResult reverse(String receipt, int amountKes, String token) {
        String id = "AG_test_" + ++counter;
        return answer(new Request("REVERSAL", receipt, amountKes, id, token), id);
    }

    @Override
    public synchronized GatewayResult askAboutTransfer(String id, String token) {
        return answer(new Request("QUESTION", id, null, null, token), "AG_test_" + ++counter);
    }

    private GatewayResult answer(Request request, String reference) {
        requests.add(request);
        GatewayResult planned = nextAnswers.poll();
        return planned != null ? planned : new GatewayResult.Accepted(reference);
    }
}
