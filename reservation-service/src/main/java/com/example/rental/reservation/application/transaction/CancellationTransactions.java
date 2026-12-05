package com.example.rental.reservation.application.transaction;

import com.example.rental.reservation.application.event.VehicleSearchChanged;
import org.springframework.context.ApplicationEventPublisher;
import com.example.rental.reservation.application.dto.messaging.RefundCompleted;
import com.example.rental.reservation.application.dto.refund.RefundCommand;
import com.example.rental.reservation.application.dto.reservation.ReservationResponse;
import com.example.rental.reservation.application.exception.ReservationNotFoundException;
import com.example.rental.reservation.application.port.RefundRequestPublisher;
import com.example.rental.reservation.domain.enums.RefundStatus;
import com.example.rental.reservation.domain.exception.ReservationConflictException;
import com.example.rental.reservation.domain.repository.ReservationRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 취소 접수와 환불 결과 반영의 DB 경계를 담당한다. */
@Service
public class CancellationTransactions {
    private final ApplicationEventPublisher events;
    private final ReservationRepository reservations;
    private final RefundRequestPublisher publisher;
    private final Clock clock;

    /**
     * *
     * @param reservations 예약 잠금 조회
     * @param publisher 환불 요청 저장
     * @param clock 현재 시각
     * @param events 커밋 후 검색 무효화 알림
     */
    public CancellationTransactions(
            ReservationRepository reservations,
            RefundRequestPublisher publisher,
            Clock clock,
            ApplicationEventPublisher events
    ) {
        this.events = events;
        this.reservations = reservations;
        this.publisher = publisher;
        this.clock = clock;
    }

    /**
     * 취소와 환불 요청을 원자적으로 저장한다.
     * @param id 예약 ID
     * @return 취소 후 예약 상태
     * @throws ReservationConflictException 인수 시각이 지난 경우
     */
    @Transactional
    public ReservationResponse cancel(UUID id) {
        var reservation = reservations.findByIdForUpdate(id)
                .orElseThrow(() -> new ReservationNotFoundException(id));
        var previous = reservation.getStatus();
        if (reservation.cancel(LocalDateTime.now(clock))) {
            publisher.enqueue(new RefundCommand(id, reservation.getAmount(), reservation.getExpiresAt()));
        }
        if (previous != reservation.getStatus()) {
            events.publishEvent(new VehicleSearchChanged(reservation.getBranchId()));
        }
        return ReservationResponse.from(reservation);
    }

    /**
     * 취소된 예약에 최종 환불 결과를 반영한다.
     * @param result 검증할 결과 이벤트
     * @return 반영 후 예약 상태
     * @throws ReservationConflictException 원래 결제 조건과 다른 경우
     */
    @Transactional
    public ReservationResponse complete(RefundCompleted result) {
        var reservation = reservations.findByIdForUpdate(result.reservationId())
                .orElseThrow(() -> new ReservationNotFoundException(result.reservationId()));
        if (reservation.getAmount() != result.amount()
                || !reservation.getExpiresAt().equals(result.expiresAt())) {
            throw new ReservationConflictException("환불 결과의 금액과 승인 기한을 확인해 주세요.");
        }
        reservation.completeRefund(RefundStatus.valueOf(result.status()));
        return ReservationResponse.from(reservation);
    }
}