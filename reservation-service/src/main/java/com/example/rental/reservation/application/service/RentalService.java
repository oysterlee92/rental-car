package com.example.rental.reservation.application.service;

import com.example.rental.reservation.application.dto.reservation.ReservationResponse;
import com.example.rental.reservation.application.transaction.RentalTransactions;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 실제 인수·반납의 처리 순서와 관측을 담당한다. */
@Slf4j
@Service
public class RentalService {
    private final RentalTransactions transactions;
    private final ObservationRegistry observations;

    /**
     * 트랜잭션과 관측 도구를 받는다.
     *
     * @param transactions 인수·반납 트랜잭션
     * @param observations 처리 시간과 추적
     */
    public RentalService(RentalTransactions transactions, ObservationRegistry observations) {
        this.transactions = transactions;
        this.observations = observations;
    }

    /**
     * 인수 요청을 관측하고 실제 차량 인도를 기록한다.
     *
     * @param id 예약 ID
     * @return 커밋된 예약 상태
     */
    @Transactional(propagation = Propagation.NEVER)
    public ReservationResponse pickUp(UUID id) {
        return execute(id, true);
    }

    /**
     * 반납 요청을 관측하고 실제 반납을 기록한다.
     *
     * @param id 예약 ID
     * @return 커밋된 예약 상태
     */
    @Transactional(propagation = Propagation.NEVER)
    public ReservationResponse returnVehicle(UUID id) {
        return execute(id, false);
    }

    /**
     * 예약 ID를 로그·추적에 연결하고 커밋까지 처리 시간을 측정한다.
     *
     * @param id 예약 ID
     * @param pickup 인수이면 true, 반납이면 false
     * @return 커밋된 예약 상세
     */
    private ReservationResponse execute(UUID id, boolean pickup) {
        try (var ignored = MDC.putCloseable("reservationId", id.toString())) {
            var name = pickup ? "reservation.pickup" : "reservation.return";
            return Observation.createNotStarted(name, observations)
                    .highCardinalityKeyValue("reservation.id", id.toString())
                    .observe(() -> {
                        var result = pickup ? transactions.pickUp(id) : transactions.returnVehicle(id);
                        log.info("차량 인수·반납 요청을 처리했습니다. 처리={}, 상태={}", name, result.status());
                        return result;
                    });
        }
    }
}