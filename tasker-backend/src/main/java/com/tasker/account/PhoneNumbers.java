package com.tasker.account;

import com.tasker.exception.ApiException;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Every way of writing a Kenyan mobile number becomes +254712345678. */
public final class PhoneNumbers {

    private static final Pattern KENYAN_MOBILE = Pattern.compile("(?:\\+?254|0)?([17]\\d{8})");

    private PhoneNumbers() {}

    public static Optional<String> find(String typed) {
        Matcher number = KENYAN_MOBILE.matcher(typed == null ? "" : typed.replaceAll("[\\s()-]", ""));
        return number.matches() ? Optional.of("+254" + number.group(1)) : Optional.empty();
    }

    public static String require(String typed) {
        return find(typed).orElseThrow(() -> ApiException.invalid("phoneNumber",
                "Enter a Kenyan mobile number, for example 0712 345 678."));
    }

    /** 0712 ••• 678: enough to recognise your own number. */
    public static String masked(String phone) {
        String local = "0" + phone.substring(phone.length() - 9);
        return local.substring(0, 4) + " ••• " + local.substring(7);
    }
}
