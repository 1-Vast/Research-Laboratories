package com.labflow.research.infrastructure.persistence;

import com.labflow.research.domain.LabResource;
import com.labflow.research.domain.repository.ResourceRepository;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.api.SortSpec;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Repository
@Transactional(readOnly = true)
public class ResourceRepositoryAdapter implements ResourceRepository {

    /** JPQL 不支持 in () 空集合，用不可能命中的占位值代替。 */
    private static final List<Long> EMPTY_SCOPE = List.of(-1L);

    private final LabResourceJpaRepository resources;

    public ResourceRepositoryAdapter(LabResourceJpaRepository resources) {
        this.resources = resources;
    }

    @Override
    @Transactional
    public LabResource save(LabResource resource) {
        LabResourceJpaEntity entity = resource.id() == null
                ? new LabResourceJpaEntity()
                : resources.findById(resource.id())
                        .orElseThrow(() -> new IllegalStateException("资源不存在: " + resource.id()));
        ResourceMapper.copyToEntity(resource, entity);
        return ResourceMapper.toDomain(resources.save(entity));
    }

    @Override
    public Optional<LabResource> findById(Long id) {
        return resources.findById(id).map(ResourceMapper::toDomain);
    }

    @Override
    public Optional<Long> findLabId(Long id) {
        return resources.findLabId(id);
    }

    @Override
    @Transactional
    public Optional<LabResource> findByIdForUpdate(Long id) {
        return resources.findByIdForUpdate(id).map(ResourceMapper::toDomain);
    }

    @Override
    public PageResult<LabResource> search(List<Long> labIds, Long labId, Boolean enabled, String keyword,
                                          int page, int size, SortSpec sort) {
        List<Long> scope = labIds == null || labIds.isEmpty() ? EMPTY_SCOPE : labIds;
        String pattern = keyword == null || keyword.isBlank()
                ? null
                : "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
        Sort.Direction direction = sort.ascending() ? Sort.Direction.ASC : Sort.Direction.DESC;
        PageRequest pageRequest = PageRequest.of(page - 1, size, Sort.by(direction, sort.field()));
        Page<LabResourceJpaEntity> result = resources.searchScoped(scope, labId, enabled, pattern, pageRequest);
        return PageResult.of(result.getContent().stream().map(ResourceMapper::toDomain).toList(),
                result.getTotalElements(), page, size);
    }

    @Override
    public boolean existsNameInLab(Long labId, String name, Long excludeId) {
        if (name == null || name.isBlank()) {
            return false;
        }
        return excludeId == null
                ? resources.existsByLabIdAndNameIgnoreCase(labId, name.trim())
                : resources.existsByLabIdAndNameIgnoreCaseAndIdNot(labId, name.trim(), excludeId);
    }
}
