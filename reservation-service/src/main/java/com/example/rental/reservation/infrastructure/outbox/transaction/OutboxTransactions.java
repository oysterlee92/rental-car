package com.example.rental.reservation.infrastructure.outbox.transaction;

import com.example.rental.reservation.application.dto.messaging.OutboxBatch;
import com.example.rental.reservation.application.dto.messaging.OutboxDelivery;
import com.example.rental.reservation.infrastructure.repository.jpa.JpaOutboxRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 아웃박스의 짧은 DB 작업을 제공한다. */
@Component
public class OutboxTransactions {
    private final JpaOutboxRepository outbox;
    private final Clock clock;

    /**
     * 아웃박스 저장소와 시계를 받는다.
     * @param outbox 전송 메시지 저장소
     * @param clock 임대 시각 계산
     */
    public OutboxTransactions(JpaOutboxRepository outbox, Clock clock) {
        this.outbox = outbox;
        this.clock = clock;
    }

    /** @return 전송 대상 최대 10건과 미전송 통계 */
    @Transactional
    public OutboxBatch claim() {
        var now = LocalDateTime.now(clock);
        var messages = outbox.ready(10).stream().map(row -> row.lease(now)).toList();
        return new OutboxBatch(messages, outbox.countByPublishedAtIsNull(), Math.max(0, outbox.oldestSeconds()));
    }

    /**
     * Kafka가 승인한 메시지를 전송 완료로 표시한다.
     * @param delivery 이번 임대 정보
     * @return 이번 임대로 완료 표시했는지 여부
     */
    @Transactional
    public boolean sent(OutboxDelivery delivery) {
        return outbox.markSent(delivery.eventId(), delivery.leaseToken()) == 1;
    }

    /**
     * 실패한 전송을 재시도 대상으로 남긴다.
     * @param delivery 이번 임대 정보
     */
    @Transactional
    public void failed(OutboxDelivery delivery) {
        outbox.retryLater(delivery.eventId(), delivery.leaseToken());
    }
}