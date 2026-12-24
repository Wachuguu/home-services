package com.tasker.exception;

/** The request breaks a rule that the person can fix. The message is shown to them. */
public class InvalidInputException extends RuntimeException {
    public InvalidInputException(String message) {
        super(message);
    }
}
