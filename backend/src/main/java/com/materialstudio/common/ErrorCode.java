package com.materialstudio.common;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "请求参数不正确"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "请先登录"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "用户名或密码错误"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "无权访问"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "资源不存在"),
    TEMPLATE_NOT_FOUND(HttpStatus.NOT_FOUND, "模板不存在或已下架"),
    TASK_NOT_FOUND(HttpStatus.NOT_FOUND, "任务不存在"),
    ASSET_NOT_FOUND(HttpStatus.NOT_FOUND, "素材不存在"),
    USERNAME_TAKEN(HttpStatus.CONFLICT, "用户名已被占用"),
    ASSET_IN_USE(HttpStatus.CONFLICT, "素材已用于任务，无法移除"),
    ASSET_TEMPLATE_MISMATCH(HttpStatus.CONFLICT, "素材不属于该模板"),
    FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "文件过大"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "不支持的图片格式"),
    TASK_NOT_SUBMITTABLE(HttpStatus.UNPROCESSABLE_ENTITY, "当前素材状态无法提交任务"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "操作过于频繁，请稍后再试"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus status() {
        return status;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
