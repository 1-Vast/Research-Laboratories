package com.labflow.research.infrastructure.persistence;

import com.labflow.shared.api.SortSpec;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/** 对主排序值相同（含 NULL）的记录按同方向的唯一 ID 排序，避免跨页重复或遗漏。 */
final class StablePageRequest {

    private StablePageRequest() {
    }

    static PageRequest of(int page, int size, SortSpec sort) {
        Sort.Direction direction = sort.ascending() ? Sort.Direction.ASC : Sort.Direction.DESC;
        Sort ordering = "id".equals(sort.field())
                ? Sort.by(direction, "id")
                : Sort.by(direction, sort.field(), "id");
        return PageRequest.of(page - 1, size, ordering);
    }
}
