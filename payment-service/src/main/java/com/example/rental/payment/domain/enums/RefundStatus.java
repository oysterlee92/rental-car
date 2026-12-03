package com.example.rental.payment.domain.enums;

/** 모의 환불의 최종 결과다. */
public enum RefundStatus {
    /** 승인 금액을 전액 환불했다. */
    COMPLETED,
    /** 승인된 금액이 없어 환불하지 않았다. */
    NOT_REQUIRED
}