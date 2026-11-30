package com.example.rental.payment.infrastructure.messaging.consumer;

import com.example.rental.payment.application.dto.PaymentRequest;
import com.example.rental.payment.application.dto.messaging.PaymentRequested;
import com.example.rental.payment.application.service.PaymentService;
import com.example.rental.payment.infrastructure.messaging.support.PaymentEventIds;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** 결제 요청 토픽을 읽어 모의 승인을 처리한다. */
@Component
@ConditionalOnProperty(name = "payment.mode", havingValue = "async", matchIfMissing = true)
public class PaymentRequestListener {
    private final PaymentService payments;
    private final JsonMapper json;

    /**
     * 비즈니스 서비스와 JSON 매퍼를 받는다.
     * @param payments DB 트랜잭션 밖에서 승인 대기를 처리하는 서비스
     * @param json 메시지 JSON 변환
     */
    public PaymentRequestListener(PaymentService payments, JsonMapper json) {
        this.payments = payments;
        this.json = json;
    }

    /**
     * 예약 ID를 중복 방지 키로 사용해 결제한다.
     * @param record 메시지 키와 JSON
     */
    @KafkaListener(topics = "payment.requested.v1", groupId = "payment-workers")
    public void consume(ConsumerRecord<String, String> record) {
        var event = json.readValue(record.value(), PaymentRequested.class);
        if (event == null || event.reservationId() == null
                || !event.reservationId().toString().equals(record.key())
                || !PaymentEventIds.requested(event.reservationId()).equals(event.eventId())) {
            throw new IllegalArgumentException("결제 요청 이벤트 ID와 메시지 키를 확인해 주세요.");
        }
        // 중복 수신이면 저장된 결과를 재사용한다. sleep을 DB 트랜잭션 안에 넣지 않는다.
        payments.pay(new PaymentRequest(event.reservationId(), event.amount(), event.expiresAt()));
    }
}