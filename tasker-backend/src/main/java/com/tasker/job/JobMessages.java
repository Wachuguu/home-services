package com.tasker.job;

import com.tasker.model.User;
import com.tasker.service.NotificationService;
import com.tasker.sms.SmsOutbox;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;
import java.util.UUID;

/** Messages about a job. They leave only after the change is saved, and a failed message never undoes the change. */
@Component
public class JobMessages {

    private final SmsOutbox sms;
    private final NotificationService notifications;

    JobMessages(SmsOutbox sms, NotificationService notifications) {
        this.sms = sms;
        this.notifications = notifications;
    }

    public void sms(User to, String text) {
        sms(to.getPhoneNumber(), text);
    }

    public void sms(String phone, String text) {
        afterSaving(() -> sms.send(phone, text));
    }

    public void push(User to, UUID jobId, String title, String text) {
        UUID person = to.getId();
        afterSaving(() -> notifications.sendNotification(person, title, text, Map.of("jobId", jobId.toString())));
    }

    /** "Mary Wanjiku" is "Mary" until both have a job together. */
    public static String firstName(User user) {
        return user.getFullName().trim().split("\\s+")[0];
    }

    private static void afterSaving(Runnable send) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { send.run(); }
        });
    }
}
