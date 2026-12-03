package com.example.rental.payment.application.port;

import com.example.rental.payment.application.dto.refund.RefundResponse;

/** 환불 결과를 결제 DB 아웃박스에 저장한다. */
public interface RefundResultPublisher {
    /**
     * 현재 트랜잭션에 환불 이벤트를 저장한다.
     *
     * @param response 원래 결제 조건과 최종 환불 결과
     */
    void enqueue(RefundResponse response);
}