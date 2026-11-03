package com.familyguard.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

import java.net.URI;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    public record ProblemDetails(
        URI type,
        String title,
        int status,
        String detail,
        String instance,
        Instant timestamp,
        Map<String, String> invalidFields
    ) {}

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetails> handleValidationErrors(MethodArgumentNotValidException ex, WebRequest request) {
        Map<String, String> errors = new HashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            errors.put(fieldError.getField(), fieldError.getDefaultMessage());
        }

        ProblemDetails problem = new ProblemDetails(
            URI.create("https://api.familyguard.internal/errors/VALIDATION_FAILED"),
            "Invalid Request Parameters",
            HttpStatus.BAD_REQUEST.value(),
            "One or more fields failed validation checks",
            request.getDescription(false).replace("uri=", ""),
            Instant.now(),
            errors
        );

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(problem);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetails> handleIllegalArgument(IllegalArgumentException ex, WebRequest request) {
        ProblemDetails problem = new ProblemDetails(
            URI.create("https://api.familyguard.internal/errors/ILLEGAL_ARGUMENT"),
            "Bad Request",
            HttpStatus.BAD_REQUEST.value(),
            ex.getMessage(),
            request.getDescription(false).replace("uri=", ""),
            Instant.now(),
            Map.of()
        );

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(problem);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetails> handleGenericException(Exception ex, WebRequest request) {
        ProblemDetails problem = new ProblemDetails(
            URI.create("https://api.familyguard.internal/errors/INTERNAL_SERVER_ERROR"),
            "Internal Server Error",
            HttpStatus.INTERNAL_SERVER_ERROR.value(),
            "An unexpected error occurred processing your request",
            request.getDescription(false).replace("uri=", ""),
            Instant.now(),
            Map.of()
        );

        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problem);
    }
}
