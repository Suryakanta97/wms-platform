package com.wms.common.messaging;

import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

import java.nio.charset.StandardCharsets;

@Slf4j
@Configuration
@ConditionalOnClass({KafkaTemplate.class, DefaultErrorHandler.class})
public class WmsKafkaResilienceConfig {

    public static final String GLOBAL_DLQ_TOPIC = "wms.dlq.errors";

    @Bean
    @ConditionalOnMissingBean(CommonErrorHandler.class)
    public CommonErrorHandler wmsKafkaErrorHandler(KafkaTemplate<Object, Object> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (ConsumerRecord<?, ?> record, Exception ex) -> {
                    log.error("Routing exhausted Kafka message from topic={} partition={} offset={} to {}: {}",
                            record.topic(), record.partition(), record.offset(), GLOBAL_DLQ_TOPIC, ex.getMessage());
                    return new TopicPartition(GLOBAL_DLQ_TOPIC, 0);
                }
        );

        recoverer.setHeadersFunction((ConsumerRecord<?, ?> record, Exception ex) -> {
            RecordHeaders headers = new RecordHeaders();
            headers.add("x-original-topic", record.topic().getBytes(StandardCharsets.UTF_8));
            headers.add("x-original-partition", String.valueOf(record.partition()).getBytes(StandardCharsets.UTF_8));
            headers.add("x-original-offset", String.valueOf(record.offset()).getBytes(StandardCharsets.UTF_8));
            headers.add("x-exception-class", ex.getClass().getName().getBytes(StandardCharsets.UTF_8));
            String msg = ex.getMessage() != null ? ex.getMessage() : "Unknown consumer error";
            headers.add("x-exception-message", msg.getBytes(StandardCharsets.UTF_8));
            return headers;
        });

        // 1,000ms initial interval, 2.0x multiplier, max 10,000ms elapsed (~3 retry attempts)
        ExponentialBackOff backOff = new ExponentialBackOff(1000L, 2.0);
        backOff.setMaxElapsedTime(10000L);

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);
        // Do not retry non-recoverable serialization or validation exceptions
        errorHandler.addNotRetryableExceptions(IllegalArgumentException.class);
        return errorHandler;
    }
}