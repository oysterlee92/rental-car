package com.example.rental.reservation.infrastructure.dto.rental;

/**
 * DB가 집계한 실제 대여 현황이다.
 *
 * @param active 대여 중인 예약 건수
 * @param overdue 그중 반납 예정 시각에 도달했지만 미반납인 예약 건수
 */
public record RentalCounts(long active, long overdue) { }