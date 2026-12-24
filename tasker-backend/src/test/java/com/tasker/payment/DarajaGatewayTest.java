package com.tasker.payment;

import com.tasker.config.MpesaConfig;
import com.tasker.support.TestClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** What we send to M-Pesa and how each answer is understood. Nothing here goes over the internet. */
class DarajaGatewayTest {

    private final RestTemplate http = new RestTemplate();
    private final MockRestServiceServer mpesa = MockRestServiceServer.createServer(http);
    private final MpesaConfig config = new MpesaConfig();
    private final DarajaGateway gateway = new DarajaGateway(config, http, new TestClock());

    @BeforeEach
    void settings() {
        config.setBaseUrl("https://mpesa.invalid");
        config.setCallbackBaseUrl("https://us.invalid");
        config.setConsumerKey("k");
        config.setConsumerSecret("s");
        config.setPasskey("p");
        config.setShortcode("174379");
        config.setInitiatorName("in");
        config.setSecurityCredential("sc");
    }

    private void login() {
        mpesa.expect(requestTo("https://mpesa.invalid/oauth/v1/generate?grant_type=client_credentials"))
                .andRespond(withSuccess("{\"access_token\":\"t\"}", MediaType.APPLICATION_JSON));
    }

    private GatewayResult ask() {
        return gateway.requestPayment("+254711000001", 2500, "ZD0123456789", "secret");
    }

    @Test
    void thePromptHasTheShapeSafaricomAsksFor() {
        login();
        mpesa.expect(requestTo("https://mpesa.invalid/mpesa/stkpush/v1/processrequest"))
                .andExpect(header("Authorization", "Bearer t"))
                .andExpect(jsonPath("$.Amount").value(2500))
                .andExpect(jsonPath("$.PhoneNumber").value("254711000001"))
                .andExpect(jsonPath("$.Timestamp").value("20270104090000"))
                .andExpect(jsonPath("$.AccountReference").value("ZD0123456789"))
                .andExpect(jsonPath("$.TransactionDesc").value(org.hamcrest.Matchers.hasLength(13)))
                .andExpect(jsonPath("$.CallBackURL").value("https://us.invalid/api/v1/hooks/mpesa/stk/secret"))
                .andRespond(withSuccess("{\"ResponseCode\":\"0\",\"CheckoutRequestID\":\"ws_1\"}", MediaType.APPLICATION_JSON));
        assertThat(ask()).isEqualTo(new GatewayResult.Accepted("ws_1"));
    }

    @Test
    void refusedIsRejectedButUnclearIsUnknown() {
        login();
        mpesa.expect(anything()).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        login();
        mpesa.expect(anything()).andRespond(withServerError());
        login();
        mpesa.expect(anything()).andRespond(withException(new IOException("cut off")));
        login();
        mpesa.expect(anything()).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThat(ask()).isInstanceOf(GatewayResult.Rejected.class);
        assertThat(ask()).isInstanceOf(GatewayResult.Unknown.class);
        assertThat(ask()).isInstanceOf(GatewayResult.Unknown.class);
        assertThat(ask()).isInstanceOf(GatewayResult.Unknown.class);
    }

    @Test
    void withoutALoginNothingWasSent() {
        mpesa.expect(anything()).andRespond(withServerError());
        assertThat(ask()).isInstanceOf(GatewayResult.Rejected.class);
        mpesa.verify();
    }

    @ParameterizedTest(name = "{0} means {1}")
    @CsvSource(delimiter = ';', value = {
            "{\"ResponseCode\":\"0\",\"CheckoutRequestID\":\"ws_1\",\"ResultCode\":\"0\"}; Paid",
            "{\"ResponseCode\":\"0\",\"CheckoutRequestID\":\"ws_1\",\"ResultCode\":0}; Paid",
            "{\"ResponseCode\":\"0\",\"CheckoutRequestID\":\"ws_1\",\"ResultCode\":\"1032\"}; Failed",
            "{\"ResponseCode\":\"0\",\"CheckoutRequestID\":\"ws_1\",\"ResultCode\":\"12345\"}; NotClear",
            "{\"ResponseCode\":\"0\",\"CheckoutRequestID\":\"ws_2\",\"ResultCode\":\"0\"}; NotClear",
            "{\"ResponseCode\":\"1\",\"CheckoutRequestID\":\"ws_1\",\"ResultCode\":\"0\"}; NotClear",
            "{\"ResponseCode\":\"0\"}; NotClear",
            "[]; NotClear"})
    void onlyAnExactYesIsPaid(String answer, String expected) {
        login();
        mpesa.expect(requestTo("https://mpesa.invalid/mpesa/stkpushquery/v1/query"))
                .andExpect(jsonPath("$.CheckoutRequestID").value("ws_1"))
                .andRespond(withSuccess(answer, MediaType.APPLICATION_JSON));
        assertThat(gateway.checkPayment("ws_1").getClass().getSimpleName()).isEqualTo(expected);
    }

    @Test
    void anErrorIsNotAnAnswerToACheck() {
        login();
        mpesa.expect(anything()).andRespond(withServerError().body("{\"errorCode\":\"500.001.1001\"}").contentType(MediaType.APPLICATION_JSON));
        assertThat(gateway.checkPayment("ws_1")).isInstanceOf(PaymentCheck.NotClear.class);
    }

    @Test
    void refundsAndQuestionsHaveTheirOwnAddresses() {
        String yes = "{\"ResponseCode\":\"0\",\"ConversationID\":\"AG_1\"}";
        login();
        mpesa.expect(requestTo("https://mpesa.invalid/mpesa/b2c/v3/paymentrequest"))
                .andExpect(jsonPath("$.OriginatorConversationID").value("ours"))
                .andExpect(jsonPath("$.PartyB").value("254711000001"))
                .andExpect(jsonPath("$.ResultURL").value("https://us.invalid/api/v1/hooks/mpesa/transfer/a"))
                .andExpect(jsonPath("$.QueueTimeOutURL").value("https://us.invalid/api/v1/hooks/mpesa/transfer-timeout/a"))
                .andRespond(withSuccess(yes, MediaType.APPLICATION_JSON));
        login();
        mpesa.expect(requestTo("https://mpesa.invalid/mpesa/reversal/v1/request"))
                .andExpect(jsonPath("$.TransactionID").value("RCPT1")).andExpect(jsonPath("$.Amount").value(2500))
                .andRespond(withSuccess(yes, MediaType.APPLICATION_JSON));
        login();
        mpesa.expect(requestTo("https://mpesa.invalid/mpesa/transactionstatus/v1/query"))
                .andExpect(jsonPath("$.OriginalConversationID").value("ours"))
                .andExpect(jsonPath("$.ResultURL").value("https://us.invalid/api/v1/hooks/mpesa/transfer-check/c"))
                .andRespond(withSuccess(yes, MediaType.APPLICATION_JSON));
        GatewayResult accepted = new GatewayResult.Accepted("AG_1");
        assertThat(gateway.payOut("+254711000001", 1000, "ours", "a")).isEqualTo(accepted);
        assertThat(gateway.reverse("RCPT1", 2500, "b")).isEqualTo(accepted);
        assertThat(gateway.askAboutTransfer("ours", "c")).isEqualTo(accepted);
        mpesa.verify();
    }

    @Test
    void withoutAnInitiatorNoMoneyLeaves() {
        config.setSecurityCredential("");
        assertThat(gateway.payOut("+254711000001", 1000, "ours", "a")).isInstanceOf(GatewayResult.Rejected.class);
    }
}
