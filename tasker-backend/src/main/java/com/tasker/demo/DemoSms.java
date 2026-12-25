package com.tasker.demo;

import com.tasker.sms.SmsSender;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** No SMS leaves the demo. The app shows them to the visitor who owns the made-up number, and to nobody else. */
@Component
@Profile("demo")
public class DemoSms implements SmsSender {

    public record Message(long id, String text) {}

    private static final int KEEP = 5;

    private final AtomicLong next = new AtomicLong();
    private final Map<String, Deque<Message>> messages = new ConcurrentHashMap<>();

    @Override
    public boolean send(String phoneNumber, String text) {
        messages.compute(phoneNumber, (phone, old) -> {
            Deque<Message> list = old == null ? new ArrayDeque<>() : new ArrayDeque<>(old);
            list.addFirst(new Message(next.incrementAndGet(), text));
            if (list.size() > KEEP) list.removeLast();
            return list;
        });
        return true;
    }

    /** Newest first. */
    List<Message> to(String phoneNumber) {
        return List.copyOf(messages.getOrDefault(phoneNumber, new ArrayDeque<>()));
    }
}
