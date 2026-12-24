package com.tasker.support;

import com.tasker.payment.GatewayResult;
import com.tasker.payment.PaymentGateway;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** M-Pesa for tests. Accepts everything, unless the test says what the next answers are. */
public class FakePaymentGateway implements PaymentGateway {

    public record Request(String kind, String phoneNumber, BigDecimal amount) {}

    private final List<Request> requests = new ArrayList<>();
    private final Deque<GatewayResult> nextAnswers = new ArrayDeque<>();
    private int counter;

    public void nextAnswer(GatewayResult answer) {
        nextAnswers.add(answer);
    }

    public List<Request> requests() {
        return List.copyOf(requests);
    }

    public void reset() {
        requests.clear();
        nextAnswers.clear();
    }

    @Override
    public GatewayResult requestPayment(String phoneNumber, BigDecimal amount, String accountReference) {
        return answer(new Request("PAYMENT", phoneNumber, amount));
    }

    @Override
    public GatewayResult payOut(String phoneNumber, BigDecimal amount, String remarks) {
        return answer(new Request("PAYOUT", phoneNumber, amount));
    }

    private GatewayResult answer(Request request) {
        requests.add(request);
        GatewayResult planned = nextAnswers.poll();
        return planned != null ? planned : new GatewayResult.Accepted("ws_CO_test_" + ++counter);
    }
}
