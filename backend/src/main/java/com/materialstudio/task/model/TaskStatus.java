package com.materialstudio.task.model;

import java.util.Set;

public enum TaskStatus {
    PENDING, PROCESSING, SUCCEEDED, FAILED, CANCELLED, EXPIRED;

    private static final Set<TaskStatus> TERMINAL = Set.of(SUCCEEDED, FAILED, CANCELLED, EXPIRED);

    public boolean terminal() {
        return TERMINAL.contains(this);
    }
}
