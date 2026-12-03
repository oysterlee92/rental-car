package com.example.rental.reservation.application.port;

import com.example.rental.reservation.application.dto.refund.RefundCommand;

/** 예약 취소와 함께 환불 요청을 저장한다. */
public interface RefundRequestPublisher {
    /**
     * 현재 트랜잭션에 환불 이벤트를 저장한다.
     *
     * @param command 예약에 저장한 환불 조건
     */
    void enqueue(RefundCommand command);
}