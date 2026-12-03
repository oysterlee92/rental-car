package com.example.rental.reservation.infrastructure.messaging.support;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** 환불 이벤트 종류와 예약 ID로 중복 방지 ID를 만든다. */
public final class RefundEventIds {
    /** 정적 함수만 제공한다. */
    private RefundEventIds() { }

    /**
     * 예약 ID로 환불 요청 이벤트 ID를 만든다.
     *
     * @param id 예약 ID
     * @return 환불 요청 이벤트 ID
     */
    public static UUID requested(UUID id) {
        return UUID.nameUUIDFromBytes(("refund.requested.v1:" + id).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 예약 ID로 환불 결과 이벤트 ID를 만든다.
     *
     * @param id 예약 ID
     * @return 환불 결과 이벤트 ID
     */
    public static UUID completed(UUID id) {
        return UUID.nameUUIDFromBytes(("refund.completed.v1:" + id).getBytes(StandardCharsets.UTF_8));
    }
}