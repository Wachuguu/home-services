package com.tasker.sms;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;

/** Africa's Talking. The address in application.yml is their test system until the owner decides to pay for SMS. */
@Component
@Profile("!dev & !demo")
public class AfricasTalkingSender implements SmsSender {

    record Answer(@JsonProperty("SMSMessageData") Data data) {}
    record Data(@JsonProperty("Recipients") List<Recipient> recipients) {}
    record Recipient(int statusCode) {}

    private final RestClient http;
    private final String username;
    private final String senderId;

    public AfricasTalkingSender(@Value("${sms.base-url}") String baseUrl, @Value("${sms.username}") String username,
                                @Value("${sms.api-key}") String apiKey, @Value("${sms.sender-id:}") String senderId) {
        SimpleClientHttpRequestFactory timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(5));
        timeouts.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder().baseUrl(baseUrl).requestFactory(timeouts).defaultHeader("apiKey", apiKey).build();
        this.username = username;
        this.senderId = senderId;
    }

    @Override
    public boolean send(String phoneNumber, String message) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("username", username);
        form.add("to", phoneNumber);
        form.add("message", message);
        if (!senderId.isBlank()) {
            form.add("from", senderId);
        }
        Answer answer = http.post().uri("/version1/messaging").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON).body(form).retrieve().body(Answer.class);
        // 100 processed, 101 sent, 102 queued
        return answer != null && answer.data() != null && answer.data().recipients() != null
                && answer.data().recipients().stream().anyMatch(r -> r.statusCode() >= 100 && r.statusCode() <= 102);
    }
}
