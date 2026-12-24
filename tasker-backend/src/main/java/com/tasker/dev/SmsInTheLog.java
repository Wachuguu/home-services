package com.tasker.dev;

import com.tasker.sms.SmsSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** On your own computer, messages appear in the server's window. This folder is not in the finished server. */
@Component
@Profile("dev")
public class SmsInTheLog implements SmsSender {

    private static final Logger log = LoggerFactory.getLogger(SmsInTheLog.class);

    @Override
    public boolean send(String phoneNumber, String message) {
        log.info("SMS to {}: {}", phoneNumber, message);
        return true;
    }
}
