package com.labflow.research.domain.repository;

import com.labflow.research.domain.LabResource;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.api.SortSpec;

import java.util.List;
import java.util.Optional;

/** 实验室资源仓储端口。 */
public interface ResourceRepository {

    LabResource save(LabResource resource);

    Optional<LabResource> findById(Long id);

    Optional<Long> findLabId(Long id);

    /**
     * 取资源并加行锁（{@code SELECT ... FOR UPDATE}）。
     *
     * <p>审批预约时先锁资源行，再查该资源已批准的区间，把「查重 → 写入」串行化：
     * 否则两个并发审批会各自查到「无冲突」，然后双双通过，造成同一时段两条批准记录。</p>
     */
    Optional<LabResource> findByIdForUpdate(Long id);

    /** 按当前用户所属实验室过滤；labIds 为空表示无任何可见范围，返回空页。 */
    PageResult<LabResource> search(List<Long> labIds, Long labId, Boolean enabled, String keyword,
                                   int page, int size, SortSpec sort);

    /** 同实验室资源名唯一性预检（数据库唯一约束兜底）。 */
    boolean existsNameInLab(Long labId, String name, Long excludeId);
}
