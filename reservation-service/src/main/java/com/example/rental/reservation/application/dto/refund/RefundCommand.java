package com.example.rental.reservation.application.dto.refund;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 예약에 저장한 환불 요청 조건이다.
 * @param reservationId 예약 ID
 * @param amount 예약 금액
 * @param expiresAt 최초 승인 기한
 */
public record RefundCommand(UUID reservationId, long amount, LocalDateTime expiresAt) { }