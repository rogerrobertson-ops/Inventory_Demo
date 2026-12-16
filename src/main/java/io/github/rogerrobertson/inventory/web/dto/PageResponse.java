package io.github.rogerrobertson.inventory.web.dto;

import org.springframework.data.domain.Page;

import java.util.List;

/** A stable JSON shape for paged results, independent of Spring Data's internal Page class. */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(
                page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
