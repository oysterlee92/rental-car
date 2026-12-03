package com.example.rental.reservation.infrastructure.messaging.consumer;

import com.example.rental.reservation.application.dto.messaging.RefundCompleted;
import com.example.rental.reservation.application.transaction.CancellationTransactions;
import com.example.rental.reservation.infrastructure.messaging.support.RefundEventIds;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** 환불 결과를 검증하고 DB 반영 후 정상 반환한다. */
@Slf4j
@Component
public class RefundResultListener {
    private final CancellationTransactions target;
    private final JsonMapper json;

    /**
     * 필요한 의존성을 받아 RefundResultListener를 생성한다.
     *
     * @param target 환불 처리
     * @param json 이벤트 JSON 변환
     */
    public RefundResultListener(CancellationTransactions target, JsonMapper json) {
        this.target = target;
        this.json = json;
    }

    /**
     * 형식 오류는 IllegalArgumentException으로 전달해 DLT로 보관한다.
     * @param record 예약 ID 키와 이벤트 JSON
     * @throws IllegalArgumentException 이벤트 조건이 잘못된 경우
     */
    @KafkaListener(topics = "refund.completed.v1", groupId = "reservation-refunds")
    public void consume(ConsumerRecord<String, String> record) {
        var event = json.readValue(record.value(), RefundCompleted.class);
        if (event == null || event.reservationId() == null || event.expiresAt() == null
                || event.amount() < 0
                || !event.reservationId().toString().equals(record.key())
                || !RefundEventIds.completed(event.reservationId()).equals(event.eventId())
                || !("COMPLETED".equals(event.status()) || "NOT_REQUIRED".equals(event.status()))) {
            throw new IllegalArgumentException("환불 이벤트 ID와 키, 금액, 상태를 확인해 주세요.");
        }
        try (var ignored = MDC.putCloseable("reservationId", event.reservationId().toString())) {
            var result = target.complete(event);
            log.info("환불 결과를 반영했습니다. 상태={}", result.refundStatus());
        }
    }
}