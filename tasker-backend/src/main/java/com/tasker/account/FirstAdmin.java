package com.tasker.account;

import com.tasker.exception.ApiException;
import com.tasker.model.User;
import com.tasker.model.UserRole;
import com.tasker.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Makes the first admin from ADMIN_PHONE and ADMIN_PASSWORD. The authenticator app is set up at the first login. */
@Component
public class FirstAdmin {

    private static final Logger log = LoggerFactory.getLogger(FirstAdmin.class);

    private final UserRepository users;
    private final Passwords passwords;
    private final String phone;
    private final String password;

    public FirstAdmin(UserRepository users, Passwords passwords,
                      @Value("${ADMIN_PHONE:}") String phone, @Value("${ADMIN_PASSWORD:}") String password) {
        this.users = users;
        this.passwords = passwords;
        this.phone = phone;
        this.password = password;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void create() {
        if (phone.isBlank() || password.isBlank()) {
            return;
        }
        try {
            String number = PhoneNumbers.require(phone);
            if (!users.existsByPhoneNumber(number)) {
                users.save(User.builder().fullName("Administrator").phoneNumber(number)
                        .passwordHash(passwords.check("ADMIN_PASSWORD", password, number)).role(UserRole.ADMIN).build());
                log.info("The first admin account was made.");
            }
        } catch (ApiException e) {
            log.error("The first admin account was not made: {}", e.getMessage());
        }
    }
}
