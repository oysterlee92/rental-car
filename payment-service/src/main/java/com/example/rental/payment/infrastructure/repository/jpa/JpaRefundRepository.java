package com.example.rental.payment.infrastructure.repository.jpa;

import com.example.rental.payment.domain.entity.Refund;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** 환불 행의 JPA 조회·저장을 제공한다. */
public interface JpaRefundRepository extends JpaRepository<Refund, UUID> { }