package com.example.rental.reservation.application.transaction;

import com.example.rental.reservation.application.event.VehicleSearchChanged;
import org.springframework.context.ApplicationEventPublisher;
import com.example.rental.reservation.application.dto.reservation.ReservationResponse;
import com.example.rental.reservation.application.exception.ReservationNotFoundException;
import com.example.rental.reservation.application.exception.VehicleNotFoundException;
import com.example.rental.reservation.domain.enums.ReservationStatus;
import com.example.rental.reservation.domain.exception.ReservationConflictException;
import com.example.rental.reservation.domain.repository.ReservationRepository;
import com.example.rental.reservation.domain.repository.VehicleRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 실제 차량 인수·반납의 잠금 순서와 DB 커밋 경계를 담당한다. */
@Service
public class RentalTransactions {
    private final ApplicationEventPublisher events;
    private final ReservationRepository reservations;
    private final VehicleRepository vehicles;
    private final Clock clock;

    /**
     * 예약·차량 저장소와 시계를 받는다.
     *
     * @param reservations 예약 잠금 조회
     * @param vehicles 차량 잠금 조회
     * @param clock 인수·반납 시각 계산
     * @param events 커밋 후 검색 무효화 알림
     */
    public RentalTransactions(
            ReservationRepository reservations,
            VehicleRepository vehicles,
            Clock clock,
            ApplicationEventPublisher events
    ) {
        this.events = events;
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.clock = clock;
    }

    /**
     * 같은 차량의 다른 대여가 없는지 확인하고 차량 인도를 기록한다.
     *
     * @param id 예약 ID
     * @return 현재 예약 상태와 실제 인수 시각
     * @throws ReservationConflictException 차량 미반납 또는 인수 조건이 맞지 않는 경우
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse pickUp(UUID id) {
        var reservation = reservations.findByIdForUpdate(id)
                .orElseThrow(() -> new ReservationNotFoundException(id));
        // 재요청은 이미 완료한 인도를 다시 실행하거나 시각을 바꾸지 않는다.
        if (reservation.getPickedUpAt() != null) {
            return ReservationResponse.from(reservation);
        }
        var vehicle = vehicles.findByIdForUpdate(reservation.getVehicleId())
                .orElseThrow(() -> new VehicleNotFoundException(reservation.getVehicleId()));
        vehicle.requireOperational();
        // 차량 잠금을 기다린 뒤 실행하는 SELECT는 앞 요청이 커밋한 대여 상태를 읽는다.
        if (reservations.existsRentedVehicle(vehicle.getId())) {
            throw new ReservationConflictException("앞 예약의 차량이 아직 반납되지 않았습니다.");
        }
        reservation.pickUp(LocalDateTime.now(clock));
        events.publishEvent(new VehicleSearchChanged(reservation.getBranchId()));
        return ReservationResponse.from(reservation);
    }

    /**
     * 차량을 반납 완료로 바꿔 실제 대여를 종료한다.
     *
     * @param id 예약 ID
     * @return 현재 예약 상태와 실제 반납 시각
     * @throws ReservationConflictException 대여 중이 아니거나 반납 시각이 잘못된 경우
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse returnVehicle(UUID id) {
        var reservation = reservations.findByIdForUpdate(id)
                .orElseThrow(() -> new ReservationNotFoundException(id));
        if (reservation.getStatus() == ReservationStatus.RETURNED) {
            return ReservationResponse.from(reservation);
        }
        // 인수와 같은 예약 → 차량 순서로 잠금을 획득한다.
        vehicles.findByIdForUpdate(reservation.getVehicleId())
                .orElseThrow(() -> new VehicleNotFoundException(reservation.getVehicleId()));
        reservation.returnVehicle(LocalDateTime.now(clock));
        events.publishEvent(new VehicleSearchChanged(reservation.getBranchId()));
        return ReservationResponse.from(reservation);
    }
}