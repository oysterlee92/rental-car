package com.example.rental.reservation.domain.enums;

/** 취소한 예약의 환불 확인 상태다. */
public enum RefundStatus {
    /** 결제 요청이 없어 환불 요청도 없다. */
    NONE,
    /** 승인 여부 확인 또는 환불 결과를 기다린다. */
    PENDING,
    /** 승인 금액의 전액 모의 환불이 완료됐다. */
    COMPLETED,
    /** 결제 승인이 없어 환불할 금액이 없다. */
    NOT_REQUIRED
}