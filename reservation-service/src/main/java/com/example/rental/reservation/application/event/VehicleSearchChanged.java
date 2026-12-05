package com.example.rental.reservation.application.event;

/**
 * 예약 상태 변경 후 검색 캐시를 무효화할 지점이다.
 *
 * @param branchId 상태를 변경한 예약의 지점 ID
 */
public record VehicleSearchChanged(long branchId) { }