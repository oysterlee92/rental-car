package com.example.rental.reservation.domain.entity;

import com.example.rental.reservation.domain.enums.ReservationStatus;
import com.example.rental.reservation.domain.enums.PaymentOutcome;
import com.example.rental.reservation.domain.enums.RefundStatus;
import com.example.rental.reservation.domain.exception.ReservationConflictException;
import com.example.rental.reservation.domain.vo.BranchId;
import com.example.rental.reservation.domain.vo.RentalPeriod;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * 예약의 기간·차량 배정·결제 결과와 실제 인수·반납 상태를 관리한다.
 * 선점·결제 중·확정·대여 중 상태의 기간 중복은 PostgreSQL 배제 제약이 검사한다.
 */
@Entity
public class Reservation {
    @Id
    private UUID id;
    private UUID requestKey;
    private Long branchId;
    private Long vehicleId;
    private String vehicleName;
    private LocalDateTime pickupAt;
    private LocalDateTime returnAt;
    private long amount;
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;
    @Enumerated(EnumType.STRING)
    private ReservationStatus status;
    @Enumerated(EnumType.STRING)
    private PaymentOutcome paymentOutcome;
    @Enumerated(EnumType.STRING)
    private RefundStatus refundStatus;
    private LocalDateTime cancelledAt;
    private LocalDateTime pickedUpAt;
    private LocalDateTime returnedAt;
    // 다른 트랜잭션이 먼저 상태를 바꿨다면 덮어쓰지 않도록 버전을 확인한다.
    @Version
    private Long version;

    /** JPA가 DB 조회 결과로 예약 객체를 만들 때 사용하는 생성자다. */
    protected Reservation() {
    }

    /**
     * 검증한 차량과 기간으로 예약을 생성한다.
     *
     * @param requestKey 같은 요청의 재전송을 구분할 키
     * @param branchId 선택한 지점
     * @param vehicle 선점할 차량
     * @param period 대여 기간
     * @param now 생성 시각
     * @param holdDuration 선점을 유지할 시간
     * @return HELD 상태의 새 예약
     * @throws IllegalArgumentException 입력이나 선점 시간이 잘못된 경우
     */
    public static Reservation hold(
            UUID requestKey,
            BranchId branchId,
            Vehicle vehicle,
            RentalPeriod period,
            LocalDateTime now,
            Duration holdDuration
    ) {
        if (requestKey == null || holdDuration.isZero() || holdDuration.isNegative()) {
            throw new IllegalArgumentException("요청 키와 선점 유효 시간을 확인해 주세요.");
        }
        now = now.truncatedTo(ChronoUnit.MICROS);
        if (!period.pickupAt().isAfter(now)) {
            throw new IllegalArgumentException("인수 시각은 현재 시각보다 늦어야 합니다.");
        }
        vehicle.requireAtBranch(branchId);
        var reservation = new Reservation();
        reservation.id = UUID.randomUUID();
        reservation.requestKey = requestKey;
        reservation.branchId = branchId.value();
        reservation.vehicleId = vehicle.getId();
        reservation.vehicleName = vehicle.getName();
        reservation.pickupAt = period.pickupAt();
        reservation.returnAt = period.returnAt();
        reservation.amount = vehicle.quote(period);
        reservation.createdAt = now;
        reservation.expiresAt = now.plus(holdDuration).truncatedTo(ChronoUnit.MICROS);
        reservation.status = ReservationStatus.HELD;
        reservation.paymentOutcome = PaymentOutcome.NOT_REQUESTED;
        reservation.refundStatus = RefundStatus.NONE;
        return reservation;
    }

    /**
     * 요청 키를 처음 사용했을 때와 같은 조건인지 확인한다.
     *
     * @param branchId 재전송한 지점
     * @param vehicleId 재전송한 차량 ID
     * @param period 재전송한 기간
     * @throws ReservationConflictException 같은 키로 다른 조건을 보낸 경우
     */
    public void requireSameRequest(BranchId branchId, long vehicleId, RentalPeriod period) {
        if (this.branchId != branchId.value() || this.vehicleId != vehicleId
                || !pickupAt.equals(period.pickupAt()) || !returnAt.equals(period.returnAt())) {
            throw new ReservationConflictException("같은 요청 키로 다른 예약 조건을 보낼 수 없습니다.");
        }
    }

    /**
     * 선점 기한에 도달했으면 만료 상태로 바꾼다.
     *
     * @param now 만료 여부를 판단할 현재 시각
     */
    public void expireIfDue(LocalDateTime now) {
        // 만료된 예약을 다시 처리해도 상태가 반복해서 바뀌지 않는다.
        if (status == ReservationStatus.HELD && !expiresAt.isAfter(now)) {
            status = ReservationStatus.EXPIRED;
        }
    }

    /**
     * 유효한 선점을 결제 중으로 바꾼다. 이미 처리한 요청은 현재 상태를 유지한다.
     * @param now 결제 시작 시각
     */
    public void startPayment(LocalDateTime now) {
        expireIfDue(now);
        if (status == ReservationStatus.HELD) {
            status = ReservationStatus.PAYMENT_PENDING;
            paymentOutcome = PaymentOutcome.PENDING;
        }
    }

    /**
     * 결제의 최종 결과를 한 번만 반영한다.
     * @param approved 결제 승인 여부
     * @return 이번 호출에서 예약을 새로 확정했는지 여부
     * @throws ReservationConflictException 결제를 요청하지 않았거나 확정한 승인 결과와 다른 경우
     */
    public boolean completePayment(boolean approved) {
        var outcome = approved ? PaymentOutcome.SUCCEEDED : PaymentOutcome.FAILED;
        if (paymentOutcome == PaymentOutcome.NOT_REQUESTED) {
            throw new ReservationConflictException("결제를 요청하지 않은 예약입니다.");
        }
        if (paymentOutcome != PaymentOutcome.PENDING && paymentOutcome != outcome) {
            throw new ReservationConflictException("이미 확인한 결제 결과와 일치하지 않습니다.");
        }
        paymentOutcome = outcome;
        // 취소 후 도착한 결과는 결제 기록에만 반영한다.
        if (status == ReservationStatus.CANCELLED) {
            return false;
        }
        if (status == ReservationStatus.CONFIRMED || status == ReservationStatus.PAYMENT_FAILED
                || status == ReservationStatus.RENTED || status == ReservationStatus.RETURNED) {
            return false;
        }
        if (status != ReservationStatus.PAYMENT_PENDING) {
            throw new ReservationConflictException("결제 결과를 반영할 수 없는 예약 상태입니다.");
        }
        status = approved ? ReservationStatus.CONFIRMED : ReservationStatus.PAYMENT_FAILED;
        return approved;
    }

    /**
     * 인수 전 예약을 취소하고 필요한 환불 확인을 표시한다.
     * @param now 취소 요청을 처리하는 시각
     * @return 새 환불 요청을 아웃박스에 저장해야 하는지 여부
     * @throws ReservationConflictException 인수 시각에 도달했거나 대여를 시작한 경우
     */
    public boolean cancel(LocalDateTime now) {
        if (status == ReservationStatus.CANCELLED) {
            return false;
        }
        if (status == ReservationStatus.RENTED || status == ReservationStatus.RETURNED) {
            throw new ReservationConflictException("대여를 시작한 예약은 취소할 수 없습니다.");
        }
        if (!pickupAt.isAfter(now)) {
            throw new ReservationConflictException("인수 시각 이후에는 예약을 취소할 수 없습니다.");
        }
        boolean refundRequired = paymentOutcome == PaymentOutcome.PENDING
                || paymentOutcome == PaymentOutcome.SUCCEEDED;
        refundStatus = refundRequired ? RefundStatus.PENDING
                : paymentOutcome == PaymentOutcome.FAILED ? RefundStatus.NOT_REQUIRED : RefundStatus.NONE;
        cancelledAt = now.truncatedTo(ChronoUnit.MICROS);
        status = ReservationStatus.CANCELLED;
        return refundRequired;
    }

    /**
     * 결제 DB가 판정한 환불 결과와 승인 여부를 함께 반영한다.
     * @param result COMPLETED 또는 NOT_REQUIRED
     * @throws ReservationConflictException 취소 상태나 이미 확인한 결과와 맞지 않는 경우
     */
    public void completeRefund(RefundStatus result) {
        if (status != ReservationStatus.CANCELLED
                || (result != RefundStatus.COMPLETED && result != RefundStatus.NOT_REQUIRED)) {
            throw new ReservationConflictException("환불 결과를 반영할 수 없는 상태입니다.");
        }
        if (refundStatus != RefundStatus.PENDING && refundStatus != result) {
            throw new ReservationConflictException("이미 확인한 환불 결과와 일치하지 않습니다.");
        }
        // 환불 결과가 결제 결과보다 먼저 도착해도 승인 여부를 확인할 수 있다.
        boolean approved = result == RefundStatus.COMPLETED;
        completePayment(approved);
        refundStatus = result;
    }

    public PaymentOutcome getPaymentOutcome() { return paymentOutcome; }
    public RefundStatus getRefundStatus() { return refundStatus; }
    public LocalDateTime getCancelledAt() { return cancelledAt; }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public UUID getId() {
        return id;
    }
    public Long getBranchId() {
        return branchId;
    }
    public Long getVehicleId() {
        return vehicleId;
    }
    public String getVehicleName() {
        return vehicleName;
    }
    public LocalDateTime getPickupAt() {
        return pickupAt;
    }
    public LocalDateTime getReturnAt() {
        return returnAt;
    }
    public long getAmount() {
        return amount;
    }
    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }
    public ReservationStatus getStatus() {
        return status;
    }

    /**
     * 확정된 예약의 차량 인도를 기록한다. 같은 예약의 재요청은 실제 인수 시각을 바꾸지 않는다.
     *
     * @param now 인도 처리 시각
     * @throws ReservationConflictException 예약 상태·결제 결과·인수 가능 시간이 맞지 않는 경우
     */
    public void pickUp(LocalDateTime now) {
        if (status == ReservationStatus.RENTED || status == ReservationStatus.RETURNED) {
            return;
        }
        now = now.truncatedTo(ChronoUnit.MICROS);
        if (status != ReservationStatus.CONFIRMED || paymentOutcome != PaymentOutcome.SUCCEEDED
                || refundStatus != RefundStatus.NONE) {
            throw new ReservationConflictException("결제가 확정된 예약만 대여할 수 있습니다.");
        }
        if (now.isBefore(pickupAt) || !now.isBefore(returnAt)) {
            throw new ReservationConflictException("예정 인수 시각부터 반납 예정 시각 전까지만 대여할 수 있습니다.");
        }
        pickedUpAt = now;
        status = ReservationStatus.RENTED;
    }

    /**
     * 대여 중인 차량의 실제 반납을 기록한다. 지연 반납도 처리하며 예정 시각은 변경하지 않는다.
     *
     * @param now 반납 처리 시각
     * @throws ReservationConflictException 대여 전이거나 실제 인수보다 반납 시각이 빠른 경우
     */
    public void returnVehicle(LocalDateTime now) {
        if (status == ReservationStatus.RETURNED) {
            return;
        }
        now = now.truncatedTo(ChronoUnit.MICROS);
        if (status != ReservationStatus.RENTED) {
            throw new ReservationConflictException("대여 중인 예약만 반납할 수 있습니다.");
        }
        if (now.isBefore(pickedUpAt)) {
            throw new ReservationConflictException("반납 시각은 실제 인수 시각보다 빠를 수 없습니다.");
        }
        returnedAt = now;
        status = ReservationStatus.RETURNED;
    }

    public LocalDateTime getPickedUpAt() { return pickedUpAt; }
    public LocalDateTime getReturnedAt() { return returnedAt; }

}