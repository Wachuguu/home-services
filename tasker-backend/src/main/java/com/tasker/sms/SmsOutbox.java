package com.tasker.sms;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Sends in the background. Nobody waits for the SMS company, and the waiting time tells nobody if an account exists. */
@Component
public class SmsOutbox implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(SmsOutbox.class);

    private final SmsSender sender;
    private final ExecutorService worker = Executors.newVirtualThreadPerTaskExecutor();

    public SmsOutbox(SmsSender sender) {
        this.sender = sender;
    }

    public void send(String phone, String text) {
        worker.submit(() -> deliver(phone, text));
    }

    protected void deliver(String phone, String text) {
        try {
            if (!sender.send(phone, text)) {
                log.warn("The SMS company did not accept a message");
            }
        } catch (RuntimeException e) {
            log.warn("An SMS could not be sent: {}", e.getClass().getSimpleName());
        }
    }

    @Override
    public void close() {
        worker.close();
    }
}
