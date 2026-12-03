package com.example.rental.reservation.domain.enums;

/** 예약이 확인한 결제 요청과 최종 결과다. */
public enum PaymentOutcome {
    /** 결제를 요청하지 않았다. */
    NOT_REQUESTED,
    /** 결제 결과를 기다린다. */
    PENDING,
    /** 승인이 저장됐다. */
    SUCCEEDED,
    /** 승인되지 않았음이 확인됐다. */
    FAILED
}