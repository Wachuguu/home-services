package com.tasker.account;

import com.tasker.exception.ApiException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** At least 10 characters and not a common one. No rules about symbols, and no regular changes. */
@Component
public class Passwords {

    private static final int SHORTEST = 10;
    private static final int LONGEST_BYTES = 72; // bcrypt ignores or refuses anything longer

    private final BCryptPasswordEncoder encoder;
    private final Set<String> common;
    private final String nobodysHash;

    public Passwords(BCryptPasswordEncoder encoder) throws IOException {
        this.encoder = encoder;
        this.common = new ClassPathResource("common-passwords.txt").getContentAsString(StandardCharsets.UTF_8)
                .lines().collect(Collectors.toUnmodifiableSet());
        this.nobodysHash = encoder.encode("no account has this password");
    }

    public String check(String field, String password, String phone) {
        if (password == null || password.codePointCount(0, password.length()) < SHORTEST) {
            throw ApiException.invalid(field, "Use at least 10 characters. A few words together work well.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > LONGEST_BYTES) {
            throw ApiException.invalid(field, "This password is too long. Use up to 72 characters.");
        }
        if (common.contains(password.toLowerCase(Locale.ROOT))
                || PhoneNumbers.find(password).filter(phone::equals).isPresent()) {
            throw ApiException.invalid(field, "This password is easy to guess. A few words together work well.");
        }
        return encoder.encode(password);
    }

    /** Takes the same time when the account does not exist, so the time gives nothing away. */
    public boolean matches(String password, String hashOrNull) {
        String typed = password.getBytes(StandardCharsets.UTF_8).length > LONGEST_BYTES ? "" : password;
        boolean same = encoder.matches(typed, hashOrNull != null ? hashOrNull : nobodysHash);
        return same && hashOrNull != null;
    }
}
