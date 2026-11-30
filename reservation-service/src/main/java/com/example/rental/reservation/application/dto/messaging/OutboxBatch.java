package com.example.rental.reservation.application.dto.messaging;

import java.util.List;

/**
 * 아웃박스 임대 결과다.
 * @param deliveries 이번 배치에서 전송할 메시지
 * @param pending 아직 전송 완료되지 않은 전체 건수
 * @param oldestSeconds 미전송 메시지 중 가장 먼저 저장된 메시지의 저장 후 경과 시간(초)
 */
public record OutboxBatch(List<OutboxDelivery> deliveries, long pending, double oldestSeconds) { }