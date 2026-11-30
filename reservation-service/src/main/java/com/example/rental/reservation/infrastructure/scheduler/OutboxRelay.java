package com.example.rental.reservation.infrastructure.scheduler;

import lombok.extern.slf4j.Slf4j;
import com.example.rental.reservation.application.dto.messaging.OutboxDelivery;
import com.example.rental.reservation.infrastructure.outbox.transaction.OutboxTransactions;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 임대한 아웃박스 메시지를 Kafka에 전송한다. */
@Slf4j
@Component
@ConditionalOnProperty(name = "payment.mode", havingValue = "async", matchIfMissing = true)
public class OutboxRelay {
    private final OutboxTransactions transactions;
    private final KafkaTemplate<String, String> kafka;
    private final Tracer tracer;
    private final Propagator propagator;
    private final MeterRegistry meters;
    private final AtomicLong pending = new AtomicLong();
    private final AtomicReference<Double> oldest = new AtomicReference<>(0.0);

    /**
     * 전송 도구와 관측 도구를 받는다.
     * @param transactions DB 임대·완료 처리
     * @param kafka 문자열 Kafka 전송
     * @param tracer 전송 span 생성
     * @param propagator 저장한 추적 컨텍스트 복원
     * @param meters 미전송·재시도 메트릭
     */
    public OutboxRelay(
            OutboxTransactions transactions,
            KafkaTemplate<String, String> kafka,
            Tracer tracer,
            Propagator propagator,
            MeterRegistry meters
    ) {
        this.transactions = transactions;
        this.kafka = kafka;
        this.tracer = tracer;
        this.propagator = propagator;
        this.meters = meters;
        Gauge.builder("outbox.pending", pending, AtomicLong::doubleValue).register(meters);
        Gauge.builder("outbox.oldest", oldest, value -> value.get()).baseUnit("seconds").register(meters);
    }

    /** 배치 전송을 마친 뒤 1초 후 다음 메시지를 임대한다. */
    @Scheduled(fixedDelayString = "${outbox.poll-delay:1000}")
    public void publish() {
        var batch = transactions.claim();
        pending.set(batch.pending());
        oldest.set(batch.oldestSeconds());
        for (var delivery : batch.deliveries()) {
            send(delivery);
        }
    }

    /**
     * DB 연결 없이 Kafka 승인을 기다리고 별도 트랜잭션으로 결과를 기록한다.
     * @param delivery 임대한 메시지
     */
    private void send(OutboxDelivery delivery) {
        Map<String, String> headers = new HashMap<>();
        if (delivery.traceparent() != null) {
            headers.put("traceparent", delivery.traceparent());
        }
        if (delivery.tracestate() != null) {
            headers.put("tracestate", delivery.tracestate());
        }
        var span = propagator.extract(headers, Map::get).name("outbox.publish").start();
        span.tag("reservation.id", delivery.messageKey());
        try (var scope = tracer.withSpan(span); var ignored = MDC.putCloseable("reservationId", delivery.messageKey())) {
            try {
                // 승인 후 DB 완료 표시 전에 종료되면 같은 이벤트가 다시 전송될 수 있다.
                kafka.send(delivery.topic(), delivery.messageKey(), delivery.payload()).get(12, TimeUnit.SECONDS);
                if (transactions.sent(delivery)) {
                    meters.counter("outbox.publish", "outcome", "sent").increment();
                }
            } catch (Exception exception) {
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                span.error(exception);
                transactions.failed(delivery);
                meters.counter("outbox.publish", "outcome", "failed").increment();
                log.warn("메시지를 전송하지 못했습니다. 다시 시도합니다.", exception);
            }
        } finally {
            span.end();
        }
    }
}