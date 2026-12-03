package com.example.rental.payment.application.dto.refund;

import com.example.rental.payment.domain.entity.Payment;
import com.example.rental.payment.domain.entity.Refund;
import com.example.rental.payment.domain.enums.RefundStatus;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 원래 결제 조건과 최종 환불 상태를 전달한다.
 * @param reservationId 예약 ID
 * @param amount 원래 예약 금액
 * @param expiresAt 최초 승인 기한
 * @param status 환불 결과
 */
public record RefundResponse(
        UUID reservationId,
        long amount,
        LocalDateTime expiresAt,
        RefundStatus status
) {
    /**
     * 저장한 결제·환불 값을 응답으로 변환한다.
     *
     * @param refund 저장한 환불
     * @param payment 원래 결제
     * @return 결과 이벤트용 값
     */
    public static RefundResponse from(Refund refund, Payment payment) {
        return new RefundResponse(
                payment.getReservationId(),
                payment.getAmount(),
                payment.getExpiresAt(),
                refund.getStatus()
        );
    }
}