-- 모의 환불 결과와 실제 환불 대상으로 판정한 금액을 기록한다.
CREATE TABLE refund (
    reservation_id UUID PRIMARY KEY REFERENCES payment(reservation_id),
    amount BIGINT NOT NULL CHECK (amount >= 0),
    status VARCHAR(20) NOT NULL CHECK (status IN ('COMPLETED', 'NOT_REQUIRED')),
    completed_at TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    CHECK (status <> 'NOT_REQUIRED' OR amount = 0)
);