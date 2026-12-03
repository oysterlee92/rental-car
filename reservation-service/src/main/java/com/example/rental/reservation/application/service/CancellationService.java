package com.example.rental.reservation.application.service;

import com.example.rental.reservation.application.dto.reservation.ReservationResponse;
import com.example.rental.reservation.application.transaction.CancellationTransactions;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

/** 취소 요청의 순서와 관측을 담당한다. */
@Slf4j
@Service
public class CancellationService {
    private final CancellationTransactions transactions;
    private final ObservationRegistry observations;

    /**
     * 필요한 의존성을 받아 CancellationService를 생성한다.
     *
     * @param transactions 취소 트랜잭션
     * @param observations 취소 처리 관측
     */
    public CancellationService(CancellationTransactions transactions, ObservationRegistry observations) {
        this.transactions = transactions;
        this.observations = observations;
    }

    /**
     * 예약 취소를 요청하고 저장된 결과를 반환한다.
     *
     * @param id 예약 ID
     * @return 커밋된 취소 상태
     */
    public ReservationResponse cancel(UUID id) {
        try (var ignored = MDC.putCloseable("reservationId", id.toString())) {
            return Observation.createNotStarted("reservation.cancellation", observations)
                    .highCardinalityKeyValue("reservation.id", id.toString())
                    .observe(() -> {
                        var result = transactions.cancel(id);
                        log.info("예약 취소를 접수했습니다. 환불 상태={}", result.refundStatus());
                        return result;
                    });
        }
    }
}