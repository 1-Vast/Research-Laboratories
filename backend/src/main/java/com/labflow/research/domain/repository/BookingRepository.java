package com.labflow.research.domain.repository;

import com.labflow.research.domain.BookingStatus;
import com.labflow.research.domain.ResourceBooking;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.api.SortSpec;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** 资源预约仓储端口。 */
public interface BookingRepository {

    ResourceBooking save(ResourceBooking booking);

    Optional<ResourceBooking> findById(Long id);

    Optional<Long> findResourceId(Long id);

    /**
     * 作用域内的预约列表：本人的预约，或本人担任 PI 的实验室下的预约。
     * 普通科研人员看不到同事的预约内容，避免「谁在什么时候用什么机器」成为可枚举信息。
     */
    PageResult<ResourceBooking> search(Long actorId, List<Long> piLabIds, Long resourceId, Long labId,
                                       BookingStatus status, Instant from, Instant to,
                                       int page, int size, SortSpec sort);

    /**
     * 是否存在与该区间重叠的已批准预约（半开区间，端点相接不算重叠）。
     *
     * <p>调用方必须已持有资源行锁，否则判定结果在并发下不可信。</p>
     */
    boolean existsApprovedOverlap(Long resourceId, Instant startAt, Instant endAt, Long excludeBookingId);

    /** 该资源是否仍被未结束的预约引用（待审批 / 已批准），用于停用提示。 */
    long countActiveByResource(Long resourceId);
}
