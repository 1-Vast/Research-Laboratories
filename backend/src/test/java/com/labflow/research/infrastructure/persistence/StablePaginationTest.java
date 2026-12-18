package com.labflow.research.infrastructure.persistence;

import com.labflow.research.domain.LabResource;
import com.labflow.research.domain.Priority;
import com.labflow.research.domain.Project;
import com.labflow.research.domain.ResourceCategory;
import com.labflow.research.domain.Task;
import com.labflow.research.domain.repository.ProjectRepository;
import com.labflow.research.domain.repository.ResourceRepository;
import com.labflow.research.domain.repository.TaskRepository;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.api.SortSpec;
import com.labflow.support.ApiTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

@Transactional
class StablePaginationTest extends ApiTestSupport {

    private static final int PAGE_SIZE = 10;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ProjectRepository projects;
    @Autowired private TaskRepository tasks;
    @Autowired private ResourceRepository resources;

    @Test
    @DisplayName("相同或空排序值跨页时，四个列表保持主排序并按同向 ID 排序，不重复也不遗漏")
    void stablePagesWithTiedSortValues() throws Exception {
        String prefix = uniqueUsername("paging");
        long userId = registerUser(prefix);
        Long labId = jdbc.queryForObject("select min(id) from labs", Long.class);
        List<Long> scope = List.of(labId);
        Instant now = Instant.now();
        List<Long> projectIds = new ArrayList<>();
        List<Long> taskIds = new ArrayList<>();
        List<LabResource> equipment = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            String name = prefix + i;
            projectIds.add(projects.save(Project.create(labId, userId, name, null, null, null, now)).id());
            taskIds.add(tasks.save(Task.create(projectIds.get(0), userId, name, null, Priority.HIGH, null, now)).id());
            ResourceCategory category = i % 2 == 0 ? ResourceCategory.SERVER : ResourceCategory.GPU;
            equipment.add(resources.save(LabResource.create(labId, userId, name, category, null, now)));
        }

        List<Long> resourceIds = equipment.stream()
                .sorted(Comparator.comparing((LabResource r) -> r.category().name()).thenComparing(LabResource::id))
                .map(LabResource::id).toList();
        assertAll(
                () -> assertPages(taskIds, page -> tasks.searchMine(userId, scope, null,
                        page, PAGE_SIZE, new SortSpec("dueAt", true)).map(Task::id)),
                () -> assertPages(taskIds, page -> tasks.search(projectIds.get(0), null, null, null,
                        page, PAGE_SIZE, new SortSpec("priority", true)).map(Task::id)),
                () -> assertPages(projectIds.stream().sorted(Comparator.reverseOrder()).toList(),
                        page -> projects.search(scope, userId, labId, null, prefix,
                                page, PAGE_SIZE, new SortSpec("status", false)).map(Project::id)),
                () -> assertPages(resourceIds, page -> resources.search(scope, labId, null, prefix,
                        page, PAGE_SIZE, new SortSpec("category", true)).map(LabResource::id)),
                () -> assertPages(projectIds, page -> projects.search(scope, userId, labId, null, prefix,
                        page, PAGE_SIZE, new SortSpec("id", true)).map(Project::id))
        );
    }

    private void assertPages(List<Long> expected, IntFunction<PageResult<Long>> fetch) {
        List<Long> ids = new ArrayList<>();
        for (int offset = 0; offset < expected.size(); offset += PAGE_SIZE) {
            PageResult<Long> result = fetch.apply(offset / PAGE_SIZE + 1);
            assertThat(result.total()).isEqualTo(expected.size());
            ids.addAll(result.items());
        }
        assertThat(ids).doesNotHaveDuplicates().containsExactlyElementsOf(expected);
    }
}
