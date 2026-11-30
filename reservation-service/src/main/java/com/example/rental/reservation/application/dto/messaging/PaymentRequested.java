package com.example.rental.reservation.application.dto.messaging;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * payment.requested.v1 메시지 계약이다.
 * @param eventId 예약별로 고정한 이벤트 ID
 * @param reservationId 결제할 예약 ID
 * @param amount 예약 금액
 * @param expiresAt 승인 기한
 */
public record PaymentRequested(
        UUID eventId,
        UUID reservationId,
        long amount,
        LocalDateTime expiresAt
) { }