package com.example.rental.reservation.infrastructure.messaging.producer;

import com.example.rental.reservation.application.dto.messaging.PaymentRequested;
import com.example.rental.reservation.application.dto.payment.PaymentCommand;
import com.example.rental.reservation.application.port.PaymentRequestPublisher;
import com.example.rental.reservation.infrastructure.messaging.support.PaymentEventIds;
import com.example.rental.reservation.infrastructure.repository.jpa.JpaOutboxRepository;
import com.example.rental.reservation.infrastructure.tracing.TraceCarrier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 예약 변경과 동일 DB에 결제 요청 이벤트를 보관한다. */
@Component
public class OutboxPaymentRequestPublisher implements PaymentRequestPublisher {
    private final JpaOutboxRepository outbox;
    private final JsonMapper json;
    private final TraceCarrier traces;

    /**
     * 메시지 저장소와 JSON·추적 변환기를 받는다.
     * @param outbox 예약 DB 아웃박스
     * @param json Boot가 설정한 Jackson 3 JSON 매퍼
     * @param traces 현재 추적 정보
     */
    public OutboxPaymentRequestPublisher(JpaOutboxRepository outbox, JsonMapper json, TraceCarrier traces) {
        this.outbox = outbox;
        this.json = json;
        this.traces = traces;
    }

    /**
     * 예약의 결제 조건과 추적 컨텍스트를 현재 예약 트랜잭션의 아웃박스에 저장한다.
     * 같은 예약의 요청 이벤트 ID가 이미 있으면 메시지를 중복 생성하지 않는다.
     *
     * @param command 예약에 저장한 ID·금액·승인 기한
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(PaymentCommand command) {
        var event = new PaymentRequested(
                PaymentEventIds.requested(command.reservationId()),
                command.reservationId(),
                command.amount(),
                command.expiresAt()
        );
        var headers = traces.capture();
        outbox.append(
                event.eventId(),
                "payment.requested.v1",
                command.reservationId().toString(),
                json.writeValueAsString(event),
                headers.get("traceparent"),
                headers.get("tracestate")
        );
    }
}