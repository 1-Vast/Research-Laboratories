package com.labflow.research.infrastructure.persistence;

import com.labflow.research.domain.BookingStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ResourceBookingJpaRepository extends JpaRepository<ResourceBookingJpaEntity, Long> {

    @Query("select b.resourceId from ResourceBookingJpaEntity b where b.id = :id")
    Optional<Long> findResourceId(@Param("id") Long id);

    /**
     * 作用域过滤：本人预约，或本人担任 PI 的实验室下的预约。
     * 时间参数按「区间相交」过滤（{@code b.end > from AND b.start < to}），与半开区间语义一致。
     */
    @Query("""
            select b from ResourceBookingJpaEntity b
            where (b.applicantId = :actorId or b.labId in :piLabIds)
              and (:resourceId is null or b.resourceId = :resourceId)
              and (:labId is null or b.labId = :labId)
              and (:status is null or b.status = :status)
              and (cast(:from as Instant) is null or b.endAt > :from)
              and (cast(:to as Instant) is null or b.startAt < :to)
            """)
    Page<ResourceBookingJpaEntity> searchScoped(@Param("actorId") Long actorId,
                                                @Param("piLabIds") List<Long> piLabIds,
                                                @Param("resourceId") Long resourceId,
                                                @Param("labId") Long labId,
                                                @Param("status") BookingStatus status,
                                                @Param("from") Instant from,
                                                @Param("to") Instant to,
                                                Pageable pageable);

    /**
     * 已批准区间重叠计数。半开区间：{@code existing.start < new.end AND new.start < existing.end}，
     * 因此「前一段结束 = 后一段开始」不会命中。
     */
    @Query("""
            select count(b) from ResourceBookingJpaEntity b
            where b.resourceId = :resourceId
              and b.status in :statuses
              and b.startAt < :endAt
              and :startAt < b.endAt
              and (:excludeId is null or b.id <> :excludeId)
            """)
    long countOverlapping(@Param("resourceId") Long resourceId,
                          @Param("statuses") Collection<BookingStatus> statuses,
                          @Param("startAt") Instant startAt,
                          @Param("endAt") Instant endAt,
                          @Param("excludeId") Long excludeId);

    long countByResourceIdAndStatusIn(Long resourceId, Collection<BookingStatus> statuses);
}
