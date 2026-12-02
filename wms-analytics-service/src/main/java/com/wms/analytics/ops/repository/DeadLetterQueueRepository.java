package com.wms.analytics.ops.repository;

import com.wms.analytics.ops.model.DeadLetterQueueRecord;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface DeadLetterQueueRepository extends MongoRepository<DeadLetterQueueRecord, String> {

    List<DeadLetterQueueRecord> findAllByOrderByFailedAtDesc();

    List<DeadLetterQueueRecord> findByStatusOrderByFailedAtDesc(String status);

    Optional<DeadLetterQueueRecord> findByDlqRecordNumber(String dlqRecordNumber);

    long countByStatus(String status);
}