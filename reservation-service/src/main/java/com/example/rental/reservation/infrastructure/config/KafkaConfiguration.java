package com.example.rental.reservation.infrastructure.config;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin.NewTopics;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.core.JacksonException;

/** 결제·환불 토픽과 실패 메시지 처리를 설정한다. */
@Configuration
public class KafkaConfiguration {
    /** @return 결제·환불 요청·결과와 각 실패 보관 토픽 */
    @Bean
    public NewTopics paymentTopics() {
        return new NewTopics(
                topic("payment.requested.v1"),
                topic("payment.completed.v1"),
                topic("payment.requested.v1.DLT"),
                topic("payment.completed.v1.DLT"),
                topic("refund.requested.v1"),
                topic("refund.completed.v1"),
                topic("refund.requested.v1.DLT"),
                topic("refund.completed.v1.DLT")
        );
    }

    /**
     * 단일 브로커 실습용 토픽을 만든다.
     * @param name 토픽 이름
     * @return 파티션 3개·복제본 1개인 토픽 정의
     */
    private NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(3).replicas(1)
                .config("retention.ms", "604800000").build();
    }

    /**
     * 반복 실패를 DLT로 보관하고 실패 건수를 기록한다.
     * @param kafka DLT 전송에 사용할 템플릿
     * @param meters 실패 보관 건수 기록
     * @return Boot가 리스너 컨테이너에 적용할 오류 처리기
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafka, MeterRegistry meters) {
        var recoverer = new DeadLetterPublishingRecoverer(kafka);
        // DLT 전송 실패를 숨기면 원본 오프셋만 진행돼 메시지를 잃을 수 있다.
        recoverer.setFailIfSendResultIsError(true);
        recoverer.setWaitForSendResultTimeout(Duration.ofSeconds(12));
        var handler = new DefaultErrorHandler((record, exception) -> {
            recoverer.accept(record, exception);
            meters.counter("messaging.dlt", "topic", record.topic()).increment();
        }, new FixedBackOff(1000L, 2L));
        // 형식 자체가 잘못된 메시지는 반복 대기 없이 DLT로 보낸다.
        handler.addNotRetryableExceptions(IllegalArgumentException.class, JacksonException.class);
        return handler;
    }
}