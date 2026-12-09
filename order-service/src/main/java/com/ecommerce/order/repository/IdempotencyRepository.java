package com.ecommerce.order.repository;

import com.ecommerce.order.model.IdempotencyRecord;
import com.ecommerce.order.model.IdempotencyStatus;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface IdempotencyRepository
        extends JpaRepository<IdempotencyRecord, Long> {

    Optional<IdempotencyRecord> findByIdempotencyKey(String idempotencyKey);

    List<IdempotencyRecord> findTop100ByStatusInAndUpdatedAtBeforeOrderByUpdatedAtAsc(
            List<IdempotencyStatus> statuses,
            LocalDateTime cutoff);
}