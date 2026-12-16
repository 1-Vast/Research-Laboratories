package com.labflow.research.infrastructure.persistence;

import com.labflow.research.domain.BookingStatus;
import com.labflow.research.domain.ResourceBooking;
import com.labflow.research.domain.repository.BookingRepository;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.api.SortSpec;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
@Transactional(readOnly = true)
public class BookingRepositoryAdapter implements BookingRepository {

    private static final List<Long> EMPTY_SCOPE = List.of(-1L);
    private static final List<BookingStatus> BLOCKING_STATUSES =
            List.of(BookingStatus.PENDING, BookingStatus.APPROVED);
    private static final List<BookingStatus> APPROVED_ONLY = List.of(BookingStatus.APPROVED);

    private final ResourceBookingJpaRepository bookings;

    public BookingRepositoryAdapter(ResourceBookingJpaRepository bookings) {
        this.bookings = bookings;
    }

    @Override
    @Transactional
    public ResourceBooking save(ResourceBooking booking) {
        ResourceBookingJpaEntity entity = booking.id() == null
                ? new ResourceBookingJpaEntity()
                : bookings.findById(booking.id())
                        .orElseThrow(() -> new IllegalStateException("预约不存在: " + booking.id()));
        ResourceMapper.copyToEntity(booking, entity);
        return ResourceMapper.toDomain(bookings.save(entity));
    }

    @Override
    public Optional<ResourceBooking> findById(Long id) {
        return bookings.findById(id).map(ResourceMapper::toDomain);
    }

    @Override
    public Optional<Long> findResourceId(Long id) {
        return bookings.findResourceId(id);
    }

    @Override
    public PageResult<ResourceBooking> search(Long actorId, List<Long> piLabIds, Long resourceId, Long labId,
                                              BookingStatus status, Instant from, Instant to,
                                              int page, int size, SortSpec sort) {
        List<Long> scope = piLabIds == null || piLabIds.isEmpty() ? EMPTY_SCOPE : piLabIds;
        Sort.Direction direction = sort.ascending() ? Sort.Direction.ASC : Sort.Direction.DESC;
        Sort ordering = "id".equals(sort.field())
                ? Sort.by(direction, "id")
                : Sort.by(direction, sort.field(), "id");
        PageRequest pageRequest = PageRequest.of(page - 1, size, ordering);
        Page<ResourceBookingJpaEntity> result = bookings.searchScoped(actorId, scope, resourceId, labId, status,
                from, to, pageRequest);
        return PageResult.of(result.getContent().stream().map(ResourceMapper::toDomain).toList(),
                result.getTotalElements(), page, size);
    }

    @Override
    public boolean existsApprovedOverlap(Long resourceId, Instant startAt, Instant endAt, Long excludeBookingId) {
        return bookings.countOverlapping(resourceId, APPROVED_ONLY, startAt, endAt, excludeBookingId) > 0;
    }

    @Override
    public long countActiveByResource(Long resourceId) {
        return bookings.countByResourceIdAndStatusIn(resourceId, BLOCKING_STATUSES);
    }
}
