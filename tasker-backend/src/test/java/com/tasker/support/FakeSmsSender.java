package com.tasker.support;

import com.tasker.sms.SmsSender;

import java.util.List;

/** Keeps messages instead of sending them. */
public class FakeSmsSender implements SmsSender {

    public record Message(String phoneNumber, String text) {}

    private final List<Message> messages = new java.util.concurrent.CopyOnWriteArrayList<>();
    private boolean failing;

    public void failFromNowOn() {
        failing = true;
    }

    public List<Message> messages() {
        return List.copyOf(messages);
    }

    public void reset() {
        messages.clear();
        failing = false;
    }

    @Override
    public boolean send(String phoneNumber, String message) {
        if (failing) {
            return false;
        }
        messages.add(new Message(phoneNumber, message));
        return true;
    }
}
