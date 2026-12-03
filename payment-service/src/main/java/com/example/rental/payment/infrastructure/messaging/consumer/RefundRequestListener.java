package com.example.rental.payment.infrastructure.messaging.consumer;

import com.example.rental.payment.application.dto.messaging.RefundRequested;
import com.example.rental.payment.application.service.RefundService;
import com.example.rental.payment.infrastructure.messaging.support.RefundEventIds;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** 환불 요청를 검증하고 DB 반영 후 정상 반환한다. */
@Slf4j
@Component
public class RefundRequestListener {
    private final RefundService target;
    private final JsonMapper json;

    /**
     * 필요한 의존성을 받아 RefundRequestListener를 생성한다.
     *
     * @param target 환불 처리
     * @param json 이벤트 JSON 변환
     */
    public RefundRequestListener(RefundService target, JsonMapper json) {
        this.target = target;
        this.json = json;
    }

    /**
     * 형식 오류는 IllegalArgumentException으로 전달해 DLT로 보관한다.
     * @param record 예약 ID 키와 이벤트 JSON
     * @throws IllegalArgumentException 이벤트 조건이 잘못된 경우
     */
    @KafkaListener(topics = "refund.requested.v1", groupId = "refund-workers")
    public void consume(ConsumerRecord<String, String> record) {
        var event = json.readValue(record.value(), RefundRequested.class);
        if (event == null || event.reservationId() == null || event.expiresAt() == null
                || event.amount() < 0
                || !event.reservationId().toString().equals(record.key())
                || !RefundEventIds.requested(event.reservationId()).equals(event.eventId())) {
            throw new IllegalArgumentException("환불 이벤트 ID와 키, 금액, 상태를 확인해 주세요.");
        }
        try (var ignored = MDC.putCloseable("reservationId", event.reservationId().toString())) {
            var result = target.refund(event);
            log.info("환불 요청을 처리했습니다. 상태={}", result.status());
        }
    }
}