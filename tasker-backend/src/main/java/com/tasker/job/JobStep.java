package com.tasker.job;

/** Everything that can happen to a job. Who, when and what follows is in {@link JobRules}. */
public enum JobStep {
    CHOOSE_PROVIDER, WITHDRAW_REQUEST, ASK_QUESTION, ANSWER_QUESTION, ACCEPT, DECLINE,
    PAY, PAYMENT_CONFIRMED, WITHDRAW, CANCEL,
    SET_OFF, ARRIVE, NO_SHOW, CLIENT_NOT_AVAILABLE,
    SEND_QUOTE, DECLINE_QUOTE, LEAVE_WITHOUT_QUOTE,
    SEND_CHANGE, ANSWER_CHANGE, REPORT_REQUEST,
    PROPOSE_RETURN, AGREE_RETURN, NO_PARTS,
    FINISH, MORE_WORK, CONFIRM, REPORT_PROBLEM, REVIEW,
    /** An admin decides a case. */
    DECIDE,
    /** A deadline passed. */
    TIME_IS_UP
}
