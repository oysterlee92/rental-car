package com.example.rental.reservation.infrastructure.scheduler;

import com.example.rental.reservation.domain.enums.ReservationStatus;
import com.example.rental.reservation.infrastructure.dto.rental.RentalCounts;
import com.example.rental.reservation.infrastructure.repository.jpa.JpaReservationRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 최근 집계한 대여 현황을 게이지로 노출한다. */
@Slf4j
@Component
public class RentalMetricsScheduler {
    private final JpaReservationRepository reservations;
    private final Clock clock;
    private final AtomicReference<RentalCounts> counts = new AtomicReference<>();

    /**
     * 집계 저장소와 메트릭을 연결한다.
     *
     * @param reservations 대여 상태 집계
     * @param clock 지연 반납 판단 시각
     * @param meters 게이지 등록
     */
    public RentalMetricsScheduler(JpaReservationRepository reservations, Clock clock, MeterRegistry meters) {
        this.reservations = reservations;
        this.clock = clock;
        Gauge.builder("rental.active", counts, ref -> {
                    var snapshot = ref.get();
                    return snapshot == null ? Double.NaN : snapshot.active();
                })
                .description("최근 DB 집계의 대여 중 예약 건수").register(meters);
        Gauge.builder("rental.overdue", counts, ref -> {
                    var snapshot = ref.get();
                    return snapshot == null ? Double.NaN : snapshot.overdue();
                })
                .description("최근 DB 집계의 예정 시각 도달 미반납 예약 건수").register(meters);
    }

    /** 최근 DB 현황을 갱신하고 실패 시 관측값을 알 수 없는 상태로 표시한다. */
    @Scheduled(fixedDelayString = "${reservation.rental-metrics-delay:5000}")
    public void refresh() {
        try {
            counts.set(reservations.rentalCounts(ReservationStatus.RENTED, LocalDateTime.now(clock)));
        } catch (RuntimeException exception) {
            counts.set(null);
            log.warn("대여 현황을 조회하지 못했습니다. DB 연결 상태를 확인해 주세요.", exception);
        }
    }
}