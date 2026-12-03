package com.example.rental.payment.application.service;

import com.example.rental.payment.application.dto.messaging.RefundRequested;
import com.example.rental.payment.application.dto.refund.RefundResponse;
import com.example.rental.payment.application.transaction.RefundTransactions;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

/** 모의 환불의 처리 순서와 관측을 담당한다. */
@Slf4j
@Service
public class RefundService {
    private final RefundTransactions transactions;
    private final ObservationRegistry observations;

    /**
     * 필요한 의존성을 받아 RefundService를 생성한다.
     *
     * @param transactions 환불 트랜잭션
     * @param observations 환불 처리 관측
     */
    public RefundService(RefundTransactions transactions, ObservationRegistry observations) {
        this.transactions = transactions;
        this.observations = observations;
    }

    /**
     * 모의 환불을 처리하고 저장된 결과를 반환한다.
     *
     * @param request 검증한 요청
     * @return 커밋된 환불 결과
     */
    public RefundResponse refund(RefundRequested request) {
        try (var ignored = MDC.putCloseable("reservationId", request.reservationId().toString())) {
            return Observation.createNotStarted("payment.refund", observations)
                    .highCardinalityKeyValue("reservation.id", request.reservationId().toString())
                    .observe(() -> {
                        var result = transactions.refund(request);
                        log.info("모의 환불 결과를 저장했습니다. 상태={}", result.status());
                        return result;
                    });
        }
    }
}