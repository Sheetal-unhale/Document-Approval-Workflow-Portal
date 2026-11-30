package com.approval.dto.common;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

@Schema(description = "Standard paginated response wrapper")
public record PagedResponse<T>(
    @Schema(description = "Page items")
    List<T> content,

    @Schema(description = "Zero-based current page number", example = "0")
    int page,

    @Schema(description = "Page size", example = "20")
    int size,

    @Schema(description = "Total number of elements across all pages", example = "2")
    long totalElements,

    @Schema(description = "Total number of pages", example = "1")
    int totalPages,

    @Schema(description = "Whether this is the first page", example = "true")
    boolean first,

    @Schema(description = "Whether this is the last page", example = "true")
    boolean last
) {
    public static <T> PagedResponse<T> from(Page<T> pageData) {
        return new PagedResponse<>(
            pageData.getContent(),
            pageData.getNumber(),
            pageData.getSize(),
            pageData.getTotalElements(),
            pageData.getTotalPages(),
            pageData.isFirst(),
            pageData.isLast()
        );
    }

    public static <S, T> PagedResponse<T> from(Page<S> pageData, Function<S, T> mapper) {
        List<T> mappedContent = pageData.getContent().stream().map(mapper).toList();
        return new PagedResponse<>(
            mappedContent,
            pageData.getNumber(),
            pageData.getSize(),
            pageData.getTotalElements(),
            pageData.getTotalPages(),
            pageData.isFirst(),
            pageData.isLast()
        );
    }
}
