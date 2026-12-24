package com.tasker.exception;

import org.springframework.http.HttpStatus;

import java.util.Map;

/** Any refusal with its own code. The message is shown to people, so it says what to do next. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Map<String, String> fields;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    private ApiException(HttpStatus status, String code, String message, Map<String, String> fields) {
        super(message);
        this.status = status;
        this.code = code;
        this.fields = fields;
    }

    public static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INPUT", message, Map.of(field, message));
    }

    public HttpStatus status() { return status; }

    public ApiError body() { return new ApiError(code, getMessage(), fields, null); }
}
