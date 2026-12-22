package com.materialstudio.common;

import java.util.List;

public record PageResult<T>(List<T> items, int page, int size, long total, boolean hasNext) {
    public static <T> PageResult<T> of(List<T> items, int page, int size, long total) {
        return new PageResult<>(items, page, size, total, (long) (page + 1) * size < total);
    }
}
