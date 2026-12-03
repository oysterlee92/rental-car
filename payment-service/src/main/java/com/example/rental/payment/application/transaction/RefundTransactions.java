package com.example.rental.payment.application.transaction;

import com.example.rental.payment.application.dto.messaging.RefundRequested;
import com.example.rental.payment.application.dto.refund.RefundResponse;
import com.example.rental.payment.application.port.RefundResultPublisher;
import com.example.rental.payment.domain.entity.Refund;
import com.example.rental.payment.domain.repository.PaymentRepository;
import com.example.rental.payment.domain.repository.RefundRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 승인과 모의 환불의 경합을 결제 행 잠금으로 직렬화한다. */
@Service
public class RefundTransactions {
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final RefundResultPublisher publisher;
    private final Clock clock;

    /**
     * *
     * @param payments 결제 생성·잠금 조회
     * @param refunds 환불 저장소
     * @param publisher 환불 결과 저장
     * @param clock 현재 시각
     */
    public RefundTransactions(
            PaymentRepository payments,
            RefundRepository refunds,
            RefundResultPublisher publisher,
            Clock clock
    ) {
        this.payments = payments;
        this.refunds = refunds;
        this.publisher = publisher;
        this.clock = clock;
    }

    /**
     * 승인 여부를 확정하고 환불 결과와 아웃박스를 함께 저장한다.
     * @param request 원래 결제 조건을 포함한 환불 요청
     * @return 커밋할 환불 결과
     */
    @Transactional
    public RefundResponse refund(RefundRequested request) {
        // 환불 요청이 결제 요청보다 먼저 도착해도 같은 예약 ID의 행을 먼저 확보한다.
        var payment = payments.open(request.reservationId(), request.amount(), request.expiresAt());
        payment.requireSameRequest(request.amount(), request.expiresAt());
        var now = LocalDateTime.now(clock);
        // 최종 승인 결과는 바꾸지 않고, 아직 PENDING인 결제만 FAILED로 확정한다.
        payment.preventApproval(now);
        var refund = refunds.findById(request.reservationId())
                .orElseGet(() -> refunds.save(Refund.complete(payment, now)));
        var response = RefundResponse.from(refund, payment);
        publisher.enqueue(response);
        return response;
    }
}