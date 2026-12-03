-- 결제 확인 정보는 예약 취소 후에도 보관한다.
ALTER TABLE reservation ADD COLUMN payment_outcome VARCHAR(20);
ALTER TABLE reservation ADD COLUMN refund_status VARCHAR(20) NOT NULL DEFAULT 'NONE';
ALTER TABLE reservation ADD COLUMN cancelled_at TIMESTAMP WITHOUT TIME ZONE;
UPDATE reservation SET payment_outcome = CASE status
    WHEN 'CONFIRMED' THEN 'SUCCEEDED'
    WHEN 'PAYMENT_FAILED' THEN 'FAILED'
    WHEN 'PAYMENT_PENDING' THEN 'PENDING'
    ELSE 'NOT_REQUESTED' END;
ALTER TABLE reservation ALTER COLUMN payment_outcome SET NOT NULL;
ALTER TABLE reservation ADD CONSTRAINT ck_reservation_payment_outcome
    CHECK (payment_outcome IN ('NOT_REQUESTED', 'PENDING', 'SUCCEEDED', 'FAILED'));
ALTER TABLE reservation ADD CONSTRAINT ck_reservation_refund_status
    CHECK (refund_status IN ('NONE', 'PENDING', 'COMPLETED', 'NOT_REQUIRED'));
ALTER TABLE reservation DROP CONSTRAINT reservation_status_check;
ALTER TABLE reservation ADD CONSTRAINT reservation_status_check
    CHECK (status IN ('HELD', 'EXPIRED', 'PAYMENT_PENDING', 'CONFIRMED', 'PAYMENT_FAILED', 'CANCELLED'));
ALTER TABLE reservation ADD CONSTRAINT ck_reservation_cancelled_at
    CHECK ((status = 'CANCELLED' AND cancelled_at IS NOT NULL)
        OR (status <> 'CANCELLED' AND cancelled_at IS NULL));
-- 취소 후 결과 확인이 필요한 예약을 운영 조회할 때 사용한다.
CREATE INDEX idx_reservation_refund_pending ON reservation (cancelled_at, id)
    WHERE refund_status = 'PENDING';