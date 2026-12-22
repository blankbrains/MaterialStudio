package com.materialstudio.common;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

public record ErrorResponse(String code, String message, String traceId,
                            @JsonInclude(JsonInclude.Include.NON_NULL) List<FieldError> errors) {
    public record FieldError(String field, String message) {}
    public static ErrorResponse of(String code, String message, String traceId) {
        return new ErrorResponse(code, message, traceId, null);
    }
}
