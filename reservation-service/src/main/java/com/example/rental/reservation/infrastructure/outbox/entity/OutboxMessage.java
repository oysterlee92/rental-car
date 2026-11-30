package com.example.rental.reservation.infrastructure.outbox.entity;

import com.example.rental.reservation.application.dto.messaging.OutboxDelivery;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;

/** 전송 대기 메시지와 임대 상태를 저장한다. */
@Entity
@Table(name = "outbox_message")
public class OutboxMessage {
    @Id
    private UUID eventId;
    private String topic;
    private String messageKey;
    private String payload;
    private String traceparent;
    private String tracestate;
    private LocalDateTime createdAt;
    private LocalDateTime availableAt;
    private LocalDateTime publishedAt;
    private UUID leaseToken;

    /** JPA 조회 결과를 생성한다. */
    protected OutboxMessage() { }

    /**
     * 잠금 조회한 행을 60초 동안 임대하고 전송용 값으로 바꾼다.
     * @param now 임대 시작 시각
     * @return 이번 전송에 사용할 스냅샷
     */
    public OutboxDelivery lease(LocalDateTime now) {
        leaseToken = UUID.randomUUID();
        availableAt = now.plusSeconds(60);
        return new OutboxDelivery(
                eventId,
                leaseToken,
                topic,
                messageKey,
                payload,
                traceparent,
                tracestate
        );
    }
}