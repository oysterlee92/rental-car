package com.example.rental.reservation.application.port;

import com.example.rental.reservation.application.dto.payment.PaymentCommand;

/** 예약 상태와 함께 결제 요청을 저장한다. */
public interface PaymentRequestPublisher {
    /**
     * 같은 예약의 요청 메시지를 한 번만 보관한다.
     * @param command 예약에 저장한 결제 조건
     */
    void enqueue(PaymentCommand command);
}