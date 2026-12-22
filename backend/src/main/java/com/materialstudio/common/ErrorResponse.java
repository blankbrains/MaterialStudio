package com.materialstudio.common;

import java.util.List;

public record ErrorResponse(String code, String message, String traceId, List<FieldError> errors) {
    public record FieldError(String field, String message) {}
    public static ErrorResponse of(String code, String message, String traceId) {
        return new ErrorResponse(code, message, traceId, null);
    }
}
