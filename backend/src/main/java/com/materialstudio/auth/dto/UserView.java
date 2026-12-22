package com.materialstudio.auth.dto;

import java.time.OffsetDateTime;

public record UserView(long id, String username, String displayName, OffsetDateTime createdAt) {}
