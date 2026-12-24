package com.tasker.payment;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * What M-Pesa's result codes mean for money that we send, in plain words. The codes come from Safaricom's pages
 * "Business To Customer" and "Reversal" (developer.safaricom.co.ke/apis), read on 25 December 2026.
 */
final class MpesaCodes {

    /** When sending the same money again can work. */
    enum Again {
        NOW,
        /** Our own M-Pesa account must be repaired first. An admin says that it was done. */
        AFTER_FIX,
        /** Only to another number. */
        NEW_NUMBER, TOMORROW, NEVER }

    /** @param canSendNow the app shows "Send again" only then. With AFTER_FIX, after the admin ticked that it is repaired */
    public record Advice(String meaning, String whatToDo, Again again, boolean canSendNow) {}

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final String PORTAL = "Correct it in the M-Pesa business portal and in our server settings. Until then every payment out fails.";

    private MpesaCodes() {}

    /**
     * @param code     empty when M-Pesa gave none
     * @param triedTo  the number of the last try, and {@code nowTo} where the next one would go. Both empty for a reversal
     */
    static Advice advice(String code, Instant sentAt, String triedTo, String nowTo, Clock clock) {
        boolean otherNumber = triedTo != null && nowTo != null && !triedTo.equals(nowTo);
        boolean otherDay = sentAt != null && LocalDate.ofInstant(sentAt, NAIROBI).isBefore(LocalDate.ofInstant(clock.instant(), NAIROBI));
        return switch (code == null ? "" : code) {
            case "" -> of("M-Pesa did not accept it, and gave no code.", "You can send it again.", Again.NOW, true);
            case "1" -> of("Our M-Pesa account does not have enough money.", "Add money to the utility account first, then send it again.", Again.AFTER_FIX, false);
            case "2" -> of("The amount is smaller than M-Pesa allows.", "It cannot be sent with M-Pesa. Talk to the owner.", Again.NEVER, false);
            case "3" -> of("The amount is larger than M-Pesa allows at once.", "It cannot be sent with M-Pesa. Talk to the owner.", Again.NEVER, false);
            case "4" -> of("The person has reached M-Pesa's limit for one day.", "Send it again tomorrow.", Again.TOMORROW, otherDay);
            case "8" -> of("The person's M-Pesa is full.", "Ask them to take some money out or spend it. Then send it again.", Again.NOW, true);
            case "11", "2006" -> of("Our own M-Pesa account is not active.", "Ask Safaricom to make it active. Until then every payment out fails.", Again.AFTER_FIX, false);
            case "21" -> of("Our M-Pesa user may not send money.", PORTAL, Again.AFTER_FIX, false);
            case "2001" -> of("M-Pesa did not accept our own user name or password. Nothing is wrong with the person's number.", PORTAL, Again.AFTER_FIX, false);
            case "8006" -> of("The password of our M-Pesa user is locked.", "Our business administrator can unlock it in the M-Pesa portal.", Again.AFTER_FIX, false);
            case "2028" -> of("Our M-Pesa number has no permission to send money.", "Ask Safaricom for this permission.", Again.AFTER_FIX, false);
            case "2040" -> of("This number is not registered for M-Pesa.", "The person must choose another number first.", Again.NEW_NUMBER, otherNumber);
            case "SFC_IC0003" -> of("This number is wrong, or does not exist on M-Pesa.", "The person must choose another number first.", Again.NEW_NUMBER, otherNumber);
            case "R000002" -> of("M-Pesa does not know the payment that we want to give back.", "It cannot be sent back this way. Check the M-Pesa statement and talk to the owner.", Again.NEVER, false);
            default -> of("Safaricom's list does not explain code " + code + ".", "Ask Safaricom what it means, and repair it first.", Again.AFTER_FIX, false);
        };
    }

    private static Advice of(String meaning, String whatToDo, Again again, boolean now) {
        return new Advice(meaning, whatToDo, again, now);
    }
}
