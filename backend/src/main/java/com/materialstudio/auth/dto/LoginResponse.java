package com.materialstudio.auth.dto;

public record LoginResponse(UserView user, String token) {}
