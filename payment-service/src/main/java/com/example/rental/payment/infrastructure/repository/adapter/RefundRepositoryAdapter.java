package com.example.rental.payment.infrastructure.repository.adapter;

import com.example.rental.payment.domain.entity.Refund;
import com.example.rental.payment.domain.repository.RefundRepository;
import com.example.rental.payment.infrastructure.repository.jpa.JpaRefundRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/** 환불 저장소의 실제 JPA 호출을 담당한다. */
@Repository
public class RefundRepositoryAdapter implements RefundRepository {
    private final JpaRefundRepository jpa;
    /**
     * 필요한 의존성을 받아 RefundRepositoryAdapter를 생성한다.
     *
     * @param jpa 환불 JPA 저장소
     */
    public RefundRepositoryAdapter(JpaRefundRepository jpa) { this.jpa = jpa; }

    /**
     * 예약 ID로 환불 결과를 조회한다.
     *
     * @param id 예약 ID
     * @return 저장된 환불 결과
     */
    @Override
    public Optional<Refund> findById(UUID id) { return jpa.findById(id); }

    /**
     * 확정한 환불 결과를 저장한다.
     *
     * @param refund 확정한 환불
     * @return 저장한 환불
     */
    @Override
    public Refund save(Refund refund) { return jpa.save(refund); }
}