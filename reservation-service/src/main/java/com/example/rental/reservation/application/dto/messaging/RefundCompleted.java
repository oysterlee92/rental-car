package com.example.rental.reservation.application.dto.messaging;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 환불 결과를 전달한다.
 * @param eventId 이벤트 ID
 * @param reservationId 예약 ID
 * @param amount 예약 금액
 * @param expiresAt 최초 승인 기한
 * @param status 환불 최종 상태
 */
public record RefundCompleted(
        UUID eventId,
        UUID reservationId,
        long amount,
        LocalDateTime expiresAt,
        String status
) { }