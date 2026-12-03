package com.example.rental.payment.domain.entity;

import com.example.rental.payment.domain.enums.PaymentStatus;
import com.example.rental.payment.domain.enums.RefundStatus;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import java.time.LocalDateTime;
import java.util.UUID;

/** 전액 모의 환불 결과를 한 번만 기록한다. */
@Entity
public class Refund {
    @Id
    private UUID reservationId;
    private long amount;
    private LocalDateTime completedAt;
    @Enumerated(EnumType.STRING)
    private RefundStatus status;

    /** JPA 조회용 생성자다. */
    protected Refund() { }

    /**
     * 확정된 결제를 기준으로 모의 환불 결과를 생성한다.
     * @param payment 잠금 조회한 최종 결제
     * @param now 환불 판정 시각
     * @return 전액 환불 또는 환불 불필요 결과
     * @throws IllegalArgumentException 결제가 아직 처리 중인 경우
     */
    public static Refund complete(Payment payment, LocalDateTime now) {
        if (payment.getStatus() == PaymentStatus.PENDING) {
            throw new IllegalArgumentException("결제 승인 여부를 먼저 확인해 주세요.");
        }
        var refund = new Refund();
        refund.reservationId = payment.getReservationId();
        refund.amount = payment.getStatus() == PaymentStatus.SUCCEEDED ? payment.getAmount() : 0;
        refund.status = payment.getStatus() == PaymentStatus.SUCCEEDED
                ? RefundStatus.COMPLETED : RefundStatus.NOT_REQUIRED;
        refund.completedAt = now;
        return refund;
    }

    public UUID getReservationId() { return reservationId; }
    public long getAmount() { return amount; }
    public RefundStatus getStatus() { return status; }
}