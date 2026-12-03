-- 예약의 예정 시각과 구분해 실제 차량 인수·반납을 기록한다.
ALTER TABLE reservation ADD COLUMN picked_up_at TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE reservation ADD COLUMN returned_at TIMESTAMP WITHOUT TIME ZONE;

ALTER TABLE reservation DROP CONSTRAINT reservation_status_check;
ALTER TABLE reservation ADD CONSTRAINT reservation_status_check
    CHECK (status IN ('HELD', 'EXPIRED', 'PAYMENT_PENDING', 'CONFIRMED',
                      'PAYMENT_FAILED', 'CANCELLED', 'RENTED', 'RETURNED'));

-- 대여·반납 상태와 실제 시각, 승인 결과가 서로 맞아야 한다.
ALTER TABLE reservation ADD CONSTRAINT ck_reservation_rental_state CHECK (
    (status = 'RENTED' AND picked_up_at IS NOT NULL AND returned_at IS NULL
        AND payment_outcome = 'SUCCEEDED' AND refund_status = 'NONE')
        OR (status = 'RETURNED' AND picked_up_at IS NOT NULL AND returned_at IS NOT NULL
        AND payment_outcome = 'SUCCEEDED' AND refund_status = 'NONE')
        OR (status NOT IN ('RENTED', 'RETURNED') AND picked_up_at IS NULL AND returned_at IS NULL)
    );
ALTER TABLE reservation ADD CONSTRAINT ck_reservation_pickup_time CHECK (
    picked_up_at IS NULL OR (picked_up_at >= pickup_at AND picked_up_at < return_at)
    );
ALTER TABLE reservation ADD CONSTRAINT ck_reservation_return_time CHECK (
    returned_at IS NULL OR returned_at >= picked_up_at
    );

-- 예정 기간의 배정과 실제 대여 중복은 서로 다른 제약으로 검사한다.
ALTER TABLE reservation DROP CONSTRAINT ex_reservation_vehicle_period;
ALTER TABLE reservation ADD CONSTRAINT ex_reservation_vehicle_period
    EXCLUDE USING GIST (vehicle_id WITH =, during WITH &&)
    WHERE (status IN ('HELD', 'PAYMENT_PENDING', 'CONFIRMED', 'RENTED'));
CREATE UNIQUE INDEX uk_reservation_one_rented_vehicle ON reservation(vehicle_id)
    WHERE status = 'RENTED';