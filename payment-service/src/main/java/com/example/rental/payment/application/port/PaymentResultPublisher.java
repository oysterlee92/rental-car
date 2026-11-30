package com.example.rental.payment.application.port;

import com.example.rental.payment.application.dto.PaymentResponse;

/** 결제 결과 메시지를 영속 보관한다. */
public interface PaymentResultPublisher {
    /**
     * 최종 결과 이벤트를 한 번만 저장한다.
     * @param response DB에서 확정한 결제 결과
     */
    void enqueue(PaymentResponse response);
}