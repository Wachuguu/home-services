package com.tasker.exception;

/** The right person, but not the right moment. Becomes 409 NOT_POSSIBLE_NOW. */
public class InvalidJobStateException extends RuntimeException {
    public InvalidJobStateException(String message) {
        super(message);
    }
}
