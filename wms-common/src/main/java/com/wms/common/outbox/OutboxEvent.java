package com.wms.common.outbox;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "outbox_events")
public class OutboxEvent {
    @Id
    private String id;

    @Indexed(unique = true)
    private String eventId;

    private String tenantId;
    private String aggregateType;
    private String aggregateId;
    private String eventType;
    private String topic;
    private Map<String, Object> payload;

    @Indexed(expireAfter = "7d")
    private Instant createdAt;
}
