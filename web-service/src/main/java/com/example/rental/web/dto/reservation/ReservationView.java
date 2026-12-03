package com.example.rental.web.dto.reservation;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 예약 상세와 화면 표시에 사용할 응답이다.
 *
 * @param id 예약 ID
 * @param branchId 지점 ID
 * @param vehicleId 차량 ID
 * @param vehicleName 차량 이름
 * @param pickupAt 인수 시각
 * @param returnAt 반납 시각
 * @param amount 원 단위 예약 요금
 * @param expiresAt 선점 만료 시각
 * @param status 예약 상태
 * @param paymentOutcome 결제 승인 결과
 * @param refundStatus 환불 처리 상태
 * @param cancelledAt 취소 시각
 * @param pickedUpAt 실제 인수 시각
 * @param returnedAt 실제 반납 시각
 */
public record ReservationView(
        UUID id,
        Long branchId,
        Long vehicleId,
        String vehicleName,
        LocalDateTime pickupAt,
        LocalDateTime returnAt,
        long amount,
        LocalDateTime expiresAt,
        String status,
        String paymentOutcome,
        String refundStatus,
        LocalDateTime cancelledAt,
        LocalDateTime pickedUpAt,
        LocalDateTime returnedAt
) {
    /**
     * 인수 시각을 지정한 형식으로 표시한다.
     *
     * @return 날짜와 시간
     */
    public String pickupAtText() {
        return displayTime(pickupAt);
    }

    /**
     * 반납 시각을 지정한 형식으로 표시한다.
     *
     * @return 날짜와 시간
     */
    public String returnAtText() {
        return displayTime(returnAt);
    }

    /**
     * 선점 만료 시각을 지정한 형식으로 표시한다.
     *
     * @return 날짜와 시간
     */
    public String expiresAtText() {
        return displayTime(expiresAt);
    }

    /** @return 취소 시각, 아직 취소하지 않았으면 빈 문자열 */
    public String cancelledAtText() {
        return cancelledAt == null ? "" : displayTime(cancelledAt);
    }

    /**
     * API에서 받은 시각을 화면에 표시할 문자열로 만든다.
     *
     * @param value API 응답에서 받은 시각
     * @return 화면 표시용 문자열
     */
    private static String displayTime(LocalDateTime value) {
        return value.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    /** @return 실제 인수 시각, 인수 전이면 빈 문자열 */
    public String pickedUpAtText() {
        return pickedUpAt == null ? "" : displayTime(pickedUpAt);
    }

    /** @return 실제 반납 시각, 반납 전이면 빈 문자열 */
    public String returnedAtText() {
        return returnedAt == null ? "" : displayTime(returnedAt);
    }

    /**
     * 화면에서 인수 버튼을 표시할 수 있는지 판단한다.
     *
     * @param now 화면을 조회한 시각
     * @return 확정 상태이며 인수 가능 시간 안인지 여부
     */
    public boolean canPickUp(LocalDateTime now) {
        return "CONFIRMED".equals(status) && !now.isBefore(pickupAt) && now.isBefore(returnAt);
    }

    /**
     * 화면에서 취소 버튼을 표시할 수 있는지 판단한다.
     *
     * @param now 화면을 조회한 시각
     * @return 아직 인수하지 않았고 예정 인수 시각 전인지 여부
     */
    public boolean canCancel(LocalDateTime now) {
        return !"CANCELLED".equals(status) && !"RENTED".equals(status)
                && !"RETURNED".equals(status) && pickupAt.isAfter(now);
    }

    /**
     * 반납 예정 시각에 도달한 미반납 상태를 판단한다.
     *
     * @param now 화면을 조회한 시각
     * @return 대여 중이며 예정 반납 시각에 도달했는지 여부
     */
    public boolean isOverdue(LocalDateTime now) {
        return "RENTED".equals(status) && !returnAt.isAfter(now);
    }

}