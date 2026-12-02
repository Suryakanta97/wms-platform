package com.wms.analytics.ops.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "platform_dlq_records")
@CompoundIndex(name = "idx_dlq_record_no", def = "{'dlqRecordNumber': 1}", unique = true)
@CompoundIndex(name = "idx_dlq_status_time", def = "{'status': 1, 'failedAt': -1}")
public class DeadLetterQueueRecord extends TenantAwareDocument {

    private String dlqRecordNumber;            // e.g., DLQ-2026-8F12A09B
    private String originalTopic;
    private Integer originalPartition;
    private Long originalOffset;

    private String originalEventId;
    private String eventType;
    private String messageKey;
    private String rawPayload;

    private String exceptionClass;
    private String failureReason;

    private Instant failedAt;
    private Integer replayCount = 0;
    private Instant lastReplayedAt;
    private String replayedByOperatorId;

    // PENDING_REVIEW -> REPLAYED | DISCARDED
    private String status = "PENDING_REVIEW";

    private Map<String, Object> headersSnapshot;
}