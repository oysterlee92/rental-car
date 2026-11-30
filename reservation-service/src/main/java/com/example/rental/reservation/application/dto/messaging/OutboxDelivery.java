package com.example.rental.reservation.application.dto.messaging;

import java.util.UUID;

/**
 * 한 번 임대한 메시지의 전송 정보다.
 * @param eventId 이벤트 ID
 * @param leaseToken 이번 임대를 식별하는 토큰
 * @param topic Kafka 토픽
 * @param messageKey 예약 ID 문자열
 * @param payload 이벤트 JSON
 * @param traceparent 원래 요청의 W3C 추적 정보
 * @param tracestate 추가 추적 정보
 */
public record OutboxDelivery(
        UUID eventId,
        UUID leaseToken,
        String topic,
        String messageKey,
        String payload,
        String traceparent,
        String tracestate
) { }