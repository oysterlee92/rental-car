package com.example.rental.reservation.presentation.controller;

import com.example.rental.reservation.application.dto.reservation.ReservationResponse;
import com.example.rental.reservation.application.service.RentalService;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** 실제 차량 인수·반납의 HTTP 요청을 받는다. */
@RestController
public class RentalController {
    private final RentalService rentals;

    /**
     * 인수·반납 서비스를 받는다.
     *
     * @param rentals 차량 인수·반납 처리
     */
    public RentalController(RentalService rentals) { this.rentals = rentals; }

    /**
     * 확정된 예약의 차량 인도를 요청한다.
     *
     * @param id 예약 ID
     * @return 실제 인수 시각과 현재 예약 상태
     */
    @PostMapping("/api/reservations/{id}/pickup")
    public ReservationResponse pickUp(@PathVariable UUID id) {
        return rentals.pickUp(id);
    }

    /**
     * 대여 중인 차량의 반납을 요청한다.
     *
     * @param id 예약 ID
     * @return 실제 반납 시각과 현재 예약 상태
     */
    @PostMapping("/api/reservations/{id}/return")
    public ReservationResponse returnVehicle(@PathVariable UUID id) {
        return rentals.returnVehicle(id);
    }
}