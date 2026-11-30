package com.example.rental.reservation.presentation.controller;

import com.example.rental.reservation.application.dto.reservation.ReservationResponse;
import com.example.rental.reservation.application.service.CheckoutService;
import com.example.rental.reservation.domain.enums.ReservationStatus;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** 예약 결제 API를 제공한다. */
@RestController
public class CheckoutController {
    private final CheckoutService checkout;

    /** @param checkout 결제 흐름을 담당하는 서비스 */
    public CheckoutController(CheckoutService checkout) {
        this.checkout = checkout;
    }

    /**
     * 예약 ID로 결제를 요청하거나 기존 결과를 반환한다.
     * @param id 예약 ID
     * @return 접수는 202, 이미 확정한 결과는 200
     */
    @PostMapping("/api/reservations/{id}/payment")
    public ResponseEntity<ReservationResponse> pay(@PathVariable UUID id) {
        var reservation = checkout.pay(id);
        if (reservation.status() == ReservationStatus.PAYMENT_PENDING) {
            return ResponseEntity.accepted().location(URI.create("/api/reservations/" + id)).body(reservation);
        }
        return ResponseEntity.ok(reservation);
    }
}