package com.tasker.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Turns every failure into an {@link ApiError}. Nothing technical ever reaches the person. */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ResourceNotFoundException.class)
    ResponseEntity<Object> notFound(ResourceNotFoundException e) {
        return answer(HttpStatus.NOT_FOUND, "NOT_FOUND", e.getMessage());
    }

    @ExceptionHandler(WrongLoginException.class)
    ResponseEntity<Object> wrongLogin(WrongLoginException e) {
        return answer(HttpStatus.UNAUTHORIZED, "WRONG_LOGIN", "That email and password do not match. Please try again.");
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<Object> notLoggedIn(AuthenticationException e) {
        return answer(HttpStatus.UNAUTHORIZED, "NOT_LOGGED_IN", "Please log in to continue.");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> notAllowed(AccessDeniedException e) {
        return answer(HttpStatus.FORBIDDEN, "NOT_ALLOWED", "Your account cannot do this.");
    }

    @ExceptionHandler(InvalidInputException.class)
    ResponseEntity<Object> invalidInput(InvalidInputException e) {
        return answer(HttpStatus.BAD_REQUEST, "INVALID_INPUT", e.getMessage());
    }

    @ExceptionHandler(InvalidJobStateException.class)
    ResponseEntity<Object> notPossibleNow(InvalidJobStateException e) {
        return answer(HttpStatus.CONFLICT, "NOT_POSSIBLE_NOW", e.getMessage());
    }

    @ExceptionHandler(DuplicateResourceException.class)
    ResponseEntity<Object> alreadyExists(DuplicateResourceException e) {
        return answer(HttpStatus.CONFLICT, "ALREADY_EXISTS", e.getMessage());
    }

    @ExceptionHandler(PaymentException.class)
    ResponseEntity<Object> payment(PaymentException e) {
        return answer(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_NOT_STARTED", e.getMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Object> databaseRule(DataIntegrityViolationException e) {
        log.warn("The database refused a change", e);
        return answer(HttpStatus.CONFLICT, "NOT_POSSIBLE_NOW", "This could not be saved. Refresh and try again.");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> broken(Exception e) {
        String reference = UUID.randomUUID().toString().substring(0, 8);
        log.error("Unexpected error, reference {}", reference, e);
        return ResponseEntity.internalServerError().body(new ApiError("BROKEN",
                "Something went wrong on our side. Try again. If it keeps happening, give support this number: " + reference,
                null, reference));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> fields = new TreeMap<>();
        for (FieldError error : e.getBindingResult().getFieldErrors()) {
            fields.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return ResponseEntity.badRequest()
                .body(new ApiError("INVALID_INPUT", "Please check the marked fields.", fields, null));
    }

    /** Everything Spring itself refuses: unreadable JSON, unknown address, wrong method and so on. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            return broken(e);
        }
        ApiError error = status.value() == 404
                ? ApiError.of("NOT_FOUND", "We cannot find this.")
                : ApiError.of("INVALID_INPUT", "The app sent something we could not read. Please update the app and try again.");
        return ResponseEntity.status(status).headers(headers).body(error);
    }

    private static ResponseEntity<Object> answer(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(ApiError.of(code, message));
    }
}
