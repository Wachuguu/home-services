package com.tasker.payment;

import com.tasker.account.ServerKey;

import java.security.SecureRandom;
import java.util.Base64;

/** The secret in the address where M-Pesa sends one answer. The database keeps only the hash. */
final class Tokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Tokens() {}

    static String create() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        return ServerKey.sha256(token);
    }
}
