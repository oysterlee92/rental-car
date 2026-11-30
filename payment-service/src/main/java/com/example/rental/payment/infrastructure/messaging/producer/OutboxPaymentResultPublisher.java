package com.example.rental.payment.infrastructure.messaging.producer;

import com.example.rental.payment.application.dto.PaymentResponse;
import com.example.rental.payment.application.dto.messaging.PaymentCompleted;
import com.example.rental.payment.application.port.PaymentResultPublisher;
import com.example.rental.payment.domain.enums.PaymentStatus;
import com.example.rental.payment.infrastructure.messaging.support.PaymentEventIds;
import com.example.rental.payment.infrastructure.repository.jpa.JpaOutboxRepository;
import com.example.rental.payment.infrastructure.tracing.TraceCarrier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 결제 결과와 동일 DB에 결과 이벤트를 보관한다. */
@Component
public class OutboxPaymentResultPublisher implements PaymentResultPublisher {
    private final JpaOutboxRepository outbox;
    private final JsonMapper json;
    private final TraceCarrier traces;

    /**
     * 결제 DB 아웃박스와 메시지 변환기를 받는다.
     * @param outbox 결제 DB 아웃박스
     * @param json Boot JSON 매퍼
     * @param traces 현재 추적 정보
     */
    public OutboxPaymentResultPublisher(JpaOutboxRepository outbox, JsonMapper json, TraceCarrier traces) {
        this.outbox = outbox;
        this.json = json;
        this.traces = traces;
    }

    /**
     * 최종 결제 결과를 JSON으로 변환해 현재 결제 트랜잭션의 아웃박스에 저장한다.
     * 같은 이벤트 ID가 이미 있으면 기존 메시지를 유지한다.
     *
     * @param response DB에서 확정한 결제 조건과 결과
     * @throws IllegalArgumentException 결제 상태가 아직 PENDING인 경우
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(PaymentResponse response) {
        if (response.status() == PaymentStatus.PENDING) {
            throw new IllegalArgumentException("완료되지 않은 결제 결과는 전송할 수 없습니다.");
        }
        var event = new PaymentCompleted(
                PaymentEventIds.completed(response.reservationId()),
                response.reservationId(),
                response.amount(),
                response.expiresAt(),
                response.status().name()
        );
        var headers = traces.capture();
        outbox.append(
                event.eventId(),
                "payment.completed.v1",
                response.reservationId().toString(),
                json.writeValueAsString(event),
                headers.get("traceparent"),
                headers.get("tracestate")
        );
    }
}