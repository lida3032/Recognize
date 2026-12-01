package com.wozai.shibie.common;

import java.util.List;

/**
 * 统一分页结构。V1 每张表只有一行，分页仍按契约保留，接库后直接换实现。
 */
public record PageResult<T>(List<T> list, long total, int page, int size, int pages) {

    public static <T> PageResult<T> of(List<T> list, long total, int page, int size) {
        int pages = size <= 0 ? 0 : (int) ((total + size - 1) / size);
        return new PageResult<>(list, total, page, size, pages);
    }
}
