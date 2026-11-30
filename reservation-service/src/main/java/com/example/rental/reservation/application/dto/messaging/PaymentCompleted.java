package com.example.rental.reservation.application.dto.messaging;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * payment.completed.v1 메시지 계약이다.
 * @param eventId 예약별로 고정한 결과 이벤트 ID
 * @param reservationId 결제한 예약 ID
 * @param amount 결제 금액
 * @param expiresAt 원래 승인 기한
 * @param status SUCCEEDED 또는 FAILED
 */
public record PaymentCompleted(
        UUID eventId,
        UUID reservationId,
        long amount,
        LocalDateTime expiresAt,
        String status
) { }