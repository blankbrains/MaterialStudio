package com.materialstudio.auth.dto;

public record MeResponse(boolean authenticated, UserView user) {}
