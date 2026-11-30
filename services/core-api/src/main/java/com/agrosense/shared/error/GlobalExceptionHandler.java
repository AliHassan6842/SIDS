package com.agrosense.shared.error;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.HandlerMapping;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> api(ApiException e, HttpServletRequest request, HttpServletResponse response) {
        return jsonError(e.status(), e.code(), e.getMessage(), e.retryable(), request, response);
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> validation(MethodArgumentNotValidException e, HttpServletRequest request, HttpServletResponse response) {
        return jsonError(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Request validation failed.", false, request, response);
    }
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiError> invalidPathValue(MethodArgumentTypeMismatchException e, HttpServletRequest request, HttpServletResponse response) {
        return jsonError(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Request validation failed.", false, request, response);
    }
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ApiError> uploadTooLarge(MaxUploadSizeExceededException e, HttpServletRequest request, HttpServletResponse response) {
        return jsonError(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "Image exceeds the byte limit.", true, request, response);
    }
    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception e, HttpServletRequest request, HttpServletResponse response) {
        if (response != null && response.isCommitted()) {
            return null;
        }
        return jsonError(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "The request could not be completed.", true, request, response);
    }
    private ResponseEntity<ApiError> jsonError(HttpStatus status, String code, String message, boolean retryable,
                                               HttpServletRequest request, HttpServletResponse response) {
        request.removeAttribute(HandlerMapping.PRODUCIBLE_MEDIA_TYPES_ATTRIBUTE);
        if (response != null && !response.isCommitted()) {
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        }
        return ResponseEntity.status(status)
            .contentType(MediaType.APPLICATION_JSON)
            .body(error(code, message, retryable, request));
    }
    private ApiError error(String code, String message, boolean retryable, HttpServletRequest request) {
        Object existing = request.getAttribute("requestId");
        return new ApiError(code, message, retryable, existing == null ? UUID.randomUUID().toString() : existing.toString(), Map.of());
    }
}
