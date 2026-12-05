package com.example.rental.reservation.application.transaction;

import com.example.rental.reservation.application.event.VehicleSearchChanged;
import org.springframework.context.ApplicationEventPublisher;
import com.example.rental.reservation.application.dto.payment.CheckoutCompletion;
import com.example.rental.reservation.application.dto.payment.PaymentCommand;
import com.example.rental.reservation.application.dto.payment.PaymentResult;
import com.example.rental.reservation.application.dto.reservation.ReservationResponse;
import com.example.rental.reservation.application.exception.ReservationNotFoundException;
import com.example.rental.reservation.application.port.PaymentRequestPublisher;
import com.example.rental.reservation.domain.enums.ReservationStatus;
import com.example.rental.reservation.domain.repository.ReservationRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 결제 시작과 완료의 DB 트랜잭션을 제공한다. */
@Service
public class CheckoutTransactions {
    private final ApplicationEventPublisher events;
    private final ReservationRepository reservations;
    private final Clock clock;
    private final PaymentRequestPublisher publisher;
    private final boolean async;

    /**
     * 예약 저장소와 시계를 받는다.
     * @param reservations 예약 저장소
     * @param clock 현재 시각을 제공하는 시계
     * @param publisher 결제 요청 아웃박스 저장
     * @param mode sync 또는 async
     * @param events 커밋 후 검색 무효화 알림
     */
    public CheckoutTransactions(
            ReservationRepository reservations,
            Clock clock,
            PaymentRequestPublisher publisher,
            @Value("${payment.mode:async}") String mode,
            ApplicationEventPublisher events
    ) {
        this.events = events;
        this.reservations = reservations;
        this.clock = clock;
        if (!("sync".equals(mode) || "async".equals(mode))) {
            throw new IllegalArgumentException("결제 모드는 sync 또는 async로 설정해 주세요.");
        }
        this.publisher = publisher;
        this.async = "async".equals(mode);
    }

    /**
     * 예약을 잠깐 잠그고 결제 중 상태를 커밋한다.
     * @param id 예약 ID
     * @return 변경한 예약의 고정된 결제 조건
     */
    @Transactional
    public ReservationResponse begin(UUID id) {
        var reservation = reservations.findByIdForUpdate(id)
                .orElseThrow(() -> new ReservationNotFoundException(id));
        // 만료된 선점은 EXPIRED로 커밋하고 호출한 서비스에서 결제를 거부한다.
        var previous = reservation.getStatus();
        reservation.startPayment(LocalDateTime.now(clock));
        if (async && reservation.getStatus() == ReservationStatus.PAYMENT_PENDING) {
            // 상태 변경과 전송할 메시지가 함께 커밋되거나 함께 롤백된다.
            publisher.enqueue(new PaymentCommand(id, reservation.getAmount(), reservation.getExpiresAt()));
        }
        if (previous != reservation.getStatus()) {
            events.publishEvent(new VehicleSearchChanged(reservation.getBranchId()));
        }
        return ReservationResponse.from(reservation);
    }

    /**
     * 저장된 최종 결제 결과를 예약에 한 번만 반영한다.
     * @param result 결제 결과
     * @return 예약 상태와 새 확정 여부
     */
    @Transactional
    public CheckoutCompletion complete(PaymentResult result) {
        var reservation = reservations.findByIdForUpdate(result.reservationId())
                .orElseThrow(() -> new ReservationNotFoundException(result.reservationId()));
        if (reservation.getAmount() != result.amount() || !reservation.getExpiresAt().equals(result.expiresAt())
                || !("SUCCEEDED".equals(result.status()) || "FAILED".equals(result.status()))) {
            throw new IllegalArgumentException("결제 결과의 금액과 승인 기한, 상태를 확인해 주세요.");
        }
        boolean approved = "SUCCEEDED".equals(result.status());
        var previous = reservation.getStatus();
        boolean confirmed = reservation.completePayment(approved);
        if (previous != reservation.getStatus()) {
            events.publishEvent(new VehicleSearchChanged(reservation.getBranchId()));
        }
        var elapsed = Duration.between(reservation.getCreatedAt(), LocalDateTime.now(clock));
        return new CheckoutCompletion(ReservationResponse.from(reservation), confirmed, elapsed);
    }

    /**
     * HTTP 호출 전에 재확인 대상 ID만 읽고 연결을 반환한다.
     * @return 결제 중인 예약 최대 10건
     */
    @Transactional(readOnly = true)
    public List<UUID> pendingIds() {
        return reservations.findPendingIds(10);
    }
}