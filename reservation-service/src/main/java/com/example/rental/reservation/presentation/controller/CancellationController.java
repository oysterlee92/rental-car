package com.example.rental.reservation.presentation.controller;

import com.example.rental.reservation.application.dto.reservation.ReservationResponse;
import com.example.rental.reservation.application.service.CancellationService;
import com.example.rental.reservation.domain.enums.RefundStatus;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** 예약 취소 HTTP 입력과 응답을 처리한다. */
@RestController
public class CancellationController {
    private final CancellationService cancellations;

    /**
     * 필요한 의존성을 받아 CancellationController를 생성한다.
     *
     * @param cancellations 취소 처리 서비스
     */
    public CancellationController(CancellationService cancellations) {
        this.cancellations = cancellations;
    }

    /**
     * @param id 예약 ID
     * @return 환불 확인 중이면 202, 처리 완료면 200
     */
    @PostMapping("/api/reservations/{id}/cancellation")
    public ResponseEntity<ReservationResponse> cancel(@PathVariable UUID id) {
        var result = cancellations.cancel(id);
        if (result.refundStatus() == RefundStatus.PENDING) {
            return ResponseEntity.accepted().location(URI.create("/api/reservations/" + id)).body(result);
        }
        return ResponseEntity.ok(result);
    }
}