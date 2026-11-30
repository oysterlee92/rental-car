package com.example.rental.reservation.infrastructure.messaging.support;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** 결제 이벤트의 안정적인 ID를 생성한다. */
public final class PaymentEventIds {
    /** 정적 유틸리티 인스턴스 생성을 막는다. */
    private PaymentEventIds() { }

    /**
     * 요청 메시지의 ID를 만든다.
     * @param id 예약 ID
     * @return 예약별 요청 이벤트 ID
     */
    public static UUID requested(UUID id) {
        return UUID.nameUUIDFromBytes(("payment.requested.v1:" + id).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 결과 메시지의 ID를 만든다.
     * @param id 예약 ID
     * @return 예약별 결과 이벤트 ID
     */
    public static UUID completed(UUID id) {
        return UUID.nameUUIDFromBytes(("payment.completed.v1:" + id).getBytes(StandardCharsets.UTF_8));
    }
}