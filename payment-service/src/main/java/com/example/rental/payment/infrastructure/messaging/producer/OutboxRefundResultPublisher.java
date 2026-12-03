package com.example.rental.payment.infrastructure.messaging.producer;

import com.example.rental.payment.application.dto.refund.RefundResponse;
import com.example.rental.payment.application.dto.messaging.RefundCompleted;
import com.example.rental.payment.application.port.RefundResultPublisher;
import com.example.rental.payment.infrastructure.messaging.support.RefundEventIds;
import com.example.rental.payment.infrastructure.repository.jpa.JpaOutboxRepository;
import com.example.rental.payment.infrastructure.tracing.TraceCarrier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 환불 결과와 동일 DB에 결과 이벤트를 보관한다. */
@Component
public class OutboxRefundResultPublisher implements RefundResultPublisher {
    private final JpaOutboxRepository outbox;
    private final JsonMapper json;
    private final TraceCarrier traces;

    /**
     * 결제 DB 아웃박스와 메시지 변환기를 받는다.
     * @param outbox 결제 DB 아웃박스
     * @param json Boot JSON 매퍼
     * @param traces 현재 추적 정보
     */
    public OutboxRefundResultPublisher(JpaOutboxRepository outbox, JsonMapper json, TraceCarrier traces) {
        this.outbox = outbox;
        this.json = json;
        this.traces = traces;
    }

    /**
     * 최종 환불 결과를 JSON으로 변환해 현재 결제 트랜잭션의 아웃박스에 저장한다.
     * 같은 이벤트 ID가 이미 있으면 기존 메시지를 유지한다.
     *
     * @param response DB에서 확정한 결제 조건과 결과
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(RefundResponse response) {
        var event = new RefundCompleted(
                RefundEventIds.completed(response.reservationId()),
                response.reservationId(),
                response.amount(),
                response.expiresAt(),
                response.status().name()
        );
        var headers = traces.capture();
        outbox.append(
                event.eventId(),
                "refund.completed.v1",
                response.reservationId().toString(),
                json.writeValueAsString(event),
                headers.get("traceparent"),
                headers.get("tracestate")
        );
    }
}