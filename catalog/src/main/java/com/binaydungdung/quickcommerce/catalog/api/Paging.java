package com.binaydungdung.quickcommerce.catalog.api;

/** Which page of a list to read, counting from 0, and how many items a page holds. */
public record Paging(int page, int size) {

    public static final int MAX_PAGE = 1000;
    public static final int MAX_SIZE = 50;

    public Paging {
        if (page < 0 || page > MAX_PAGE) {
            throw new IllegalArgumentException("page must be between 0 and " + MAX_PAGE + ", was " + page);
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_SIZE + ", was " + size);
        }
    }

    public int offset() {
        return page * size;
    }
}