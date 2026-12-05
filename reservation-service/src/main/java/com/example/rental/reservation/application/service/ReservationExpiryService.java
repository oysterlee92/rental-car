package com.example.rental.reservation.application.service;

import com.example.rental.reservation.application.event.VehicleSearchChanged;
import org.springframework.context.ApplicationEventPublisher;
import com.example.rental.reservation.domain.repository.ReservationRepository;
import com.example.rental.reservation.domain.entity.Reservation;
import java.util.HashSet;
import java.util.List;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 만료된 선점을 예약 객체의 상태 변경을 통해 해제한다. */
@Service
public class ReservationExpiryService {
    private final ApplicationEventPublisher events;
    private final ReservationRepository reservations;
    private final Clock clock;

    /**
     * 예약 저장소와 설정한 시간대의 시계를 받는다.
     *
     * @param reservations 예약 저장소
     * @param clock 만료 판단에 사용할 시계
     * @param events 커밋 후 검색 무효화 알림
     */
    public ReservationExpiryService(ReservationRepository reservations, Clock clock, ApplicationEventPublisher events) {
        this.events = events;
        this.reservations = reservations;
        this.clock = clock;
    }

    /** 만료 대상을 한 번에 최대 100건 처리한다. */
    @Transactional
    public void expireBatch() {
        var now = LocalDateTime.now(clock);
        expire(reservations.findDueForUpdate(now, 100), now);
    }

    /**
     * 새 선점을 시도할 차량의 만료된 선점을 해제한다.
     *
     * @param vehicleId 새로 선점할 차량 ID
     */
    @Transactional
    public void expireVehicle(long vehicleId) {
        var now = LocalDateTime.now(clock);
        expire(reservations.findDueForVehicleForUpdate(vehicleId, now), now);
    }

    /**
     * 만료된 선점의 상태를 바꾸고 지점별 검색 결과 변경을 한 번씩 알린다.
     *
     * @param due 잠금 조회한 만료 대상
     * @param now 만료 판단 시각
     */
    private void expire(List<Reservation> due, LocalDateTime now) {
        var changed = new HashSet<Long>();
        for (var reservation : due) {
            var previous = reservation.getStatus();
            reservation.expireIfDue(now);
            if (previous != reservation.getStatus()) changed.add(reservation.getBranchId());
        }
        changed.forEach(branchId -> events.publishEvent(new VehicleSearchChanged(branchId)));
    }
}