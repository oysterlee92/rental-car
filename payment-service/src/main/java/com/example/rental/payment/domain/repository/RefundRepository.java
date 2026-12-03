package com.example.rental.payment.domain.repository;

import com.example.rental.payment.domain.entity.Refund;
import java.util.Optional;
import java.util.UUID;

/** 예약별 환불 결과를 조회하고 저장한다. */
public interface RefundRepository {
    /**
     * 예약 ID로 환불 결과를 조회한다.
     *
     * @param id 예약 ID
     * @return 저장된 환불 결과
     */
    Optional<Refund> findById(UUID id);
    /**
     * 확정한 환불 결과를 저장한다.
     *
     * @param refund 확정한 환불
     * @return 저장한 환불
     */
    Refund save(Refund refund);
}