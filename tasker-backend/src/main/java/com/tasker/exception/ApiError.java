package com.tasker.exception;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/**
 * The one shape of every error answer.
 *
 * @param code      for the app, for example NOT_FOUND
 * @param message   for people: what to do next
 * @param fields    which inputs are wrong, only for invalid input
 * @param reference a number people can give to support, only when something broke on our side
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(String code, String message, Map<String, String> fields, String reference) {

    public static ApiError of(String code, String message) {
        return new ApiError(code, message, null, null);
    }
}
