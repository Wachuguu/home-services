package com.tasker.sms;

/** The only way an SMS leaves the server. The real sender arrives with phone verification in task 2.1. */
public interface SmsSender {

    /** @return true when the SMS company accepted the message. This does not prove that it arrived. */
    boolean send(String phoneNumber, String message);
}
