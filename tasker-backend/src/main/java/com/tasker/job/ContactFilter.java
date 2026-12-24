package com.tasker.job;

import com.tasker.exception.ApiException;

import java.util.regex.Pattern;

/** Keeps phone numbers out of texts until the client has paid (A-21). It stops honest slips, not every trick. */
public final class ContactFilter {

    /** 07.., 01.., 254.. or the same number without its zero. */
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(?:\\d{0,3}254|0)[17]\\d{8}|(?<!\\d)[17]\\d{8}(?!\\d)");

    private ContactFilter() {}

    static boolean hasPhone(String text) {
        StringBuilder plain = new StringBuilder();
        for (char c : text.toCharArray()) {
            plain.append(Character.isDigit(c) ? (char) ('0' + Character.digit(c, 10)) : c);
        }
        String digits = plain.toString().replaceAll("(?i)(?<![a-z])o(?=[\\s.\\-]*\\d)|(?i)(?<=\\d)o(?![a-z])", "0")
                .replaceAll("(?<=\\d)[\\s.\\-_/()]+(?=\\d)", "");
        return PHONE.matcher(digits).find();
    }

    /** The text without outer spaces, or a refusal. */
    static String clean(String field, String text) {
        if (text == null) {
            return null;
        }
        if (hasPhone(text)) {
            throw ApiException.invalid(field, "Leave out phone numbers. You both see each other's number after payment.");
        }
        return text.trim();
    }
}
