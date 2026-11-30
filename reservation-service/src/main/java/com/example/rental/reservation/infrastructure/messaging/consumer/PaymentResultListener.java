package com.example.rental.reservation.infrastructure.messaging.consumer;

import lombok.extern.slf4j.Slf4j;
import com.example.rental.reservation.application.dto.messaging.PaymentCompleted;
import com.example.rental.reservation.application.dto.payment.PaymentResult;
import com.example.rental.reservation.application.transaction.CheckoutTransactions;
import com.example.rental.reservation.infrastructure.messaging.support.PaymentEventIds;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** 결제 결과 토픽을 읽어 예약을 확정하거나 배정을 해제한다. */
@Slf4j
@Component
@ConditionalOnProperty(name = "payment.mode", havingValue = "async", matchIfMissing = true)
public class PaymentResultListener {
    private final CheckoutTransactions transactions;
    private final JsonMapper json;
    private final MeterRegistry meters;
    private final ObservationRegistry observations;

    /**
     * 예약 결과 반영과 관측 도구를 받는다.
     * @param transactions 예약 트랜잭션
     * @param json 이벤트 JSON 변환
     * @param meters 신규 확정 지연 기록
     * @param observations 결과 처리 추적
     */
    public PaymentResultListener(
            CheckoutTransactions transactions,
            JsonMapper json,
            MeterRegistry meters,
            ObservationRegistry observations
    ) {
        this.transactions = transactions;
        this.json = json;
        this.meters = meters;
        this.observations = observations;
    }

    /**
     * 결제 결과를 DB에 커밋한 다음 정상 반환한다.
     * @param record 결과 이벤트와 예약 ID 키
     */
    @KafkaListener(topics = "payment.completed.v1", groupId = "reservation-results")
    public void consume(ConsumerRecord<String, String> record) {
        var event = json.readValue(record.value(), PaymentCompleted.class);
        if (event == null || event.reservationId() == null || event.expiresAt() == null
                || !event.reservationId().toString().equals(record.key())
                || !PaymentEventIds.completed(event.reservationId()).equals(event.eventId())
                || !("SUCCEEDED".equals(event.status()) || "FAILED".equals(event.status()))) {
            throw new IllegalArgumentException("결제 결과 이벤트 ID와 키, 상태를 확인해 주세요.");
        }
        try (var ignored = MDC.putCloseable("reservationId", event.reservationId().toString())) {
            Observation.createNotStarted("reservation.payment.result", observations)
                    .highCardinalityKeyValue("reservation.id", event.reservationId().toString())
                    .observe(() -> apply(event));
        }
    }

    /**
     * 커밋된 신규 확정에 대해서만 지연을 기록한다.
     * @param event 검증한 결과 메시지
     */
    private void apply(PaymentCompleted event) {
        var result = new PaymentResult(
                event.reservationId(),
                event.amount(),
                event.expiresAt(),
                event.status()
        );
        var completion = transactions.complete(result);
        if (completion.confirmedNow()) {
            Timer.builder("reservation.confirmation").register(meters).record(completion.elapsed());
        }
        log.info("비동기 결제 결과를 반영했습니다. 상태={}", completion.reservation().status());
    }
}