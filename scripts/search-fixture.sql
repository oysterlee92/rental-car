-- 로컬 개발 DB의 검색 부하 전용 데이터다. 기존 운영 데이터에 적용하지 않는다.
BEGIN;
DO $$
    BEGIN
        IF EXISTS (SELECT 1 FROM branch WHERE id IN (900, 901)
                                          AND name NOT IN ('캐시 부하 테스트 지점', '캐시 정합성 테스트 지점'))
            OR EXISTS (SELECT 1 FROM vehicle WHERE id BETWEEN 9000001 AND 9000500 AND branch_id <> 900)
            OR EXISTS (SELECT 1 FROM vehicle WHERE id = 9010001 AND branch_id <> 901) THEN
            RAISE EXCEPTION '테스트 전용 지점·차량 ID가 이미 사용 중입니다. ID 범위를 확인해 주세요.';
        END IF;
    END;
$$;
INSERT INTO branch(id, name) VALUES
                                 (900, '캐시 부하 테스트 지점'), (901, '캐시 정합성 테스트 지점')
ON CONFLICT (id) DO NOTHING;

INSERT INTO vehicle(id, branch_id, name, seats, daily_price, status)
SELECT 9000000 + n, 900, '검색 테스트 차량 ' || n, 5, 50000 + n * 100, 'AVAILABLE'
FROM generate_series(1, 500) AS n
ON CONFLICT (id) DO NOTHING;
INSERT INTO vehicle(id, branch_id, name, seats, daily_price, status)
VALUES (9010001, 901, '캐시 정합성 테스트 차량', 5, 70000, 'AVAILABLE')
ON CONFLICT (id) DO NOTHING;

-- 20개의 격일 슬롯마다 차량의 절반을 배정한다. 차량별 기간끼리는 겹치지 않는다.
-- 같은 데이터 재실행은 ID로 구분하며 이미 존재하는 예약을 수정하지 않는다.
INSERT INTO reservation(
    id, request_key, branch_id, vehicle_id, vehicle_name,
    pickup_at, return_at, amount, created_at, expires_at, status, version,
    payment_outcome, refund_status
)
SELECT md5('cache-bench-res-' || v.id || '-' || s)::uuid,
       md5('cache-bench-key-' || v.id || '-' || s)::uuid,
       900, v.id, v.name,
       TIMESTAMP '2035-01-01 08:00:00' + s * INTERVAL '2 days',
       TIMESTAMP '2035-01-01 18:00:00' + s * INTERVAL '2 days',
       v.daily_price, LOCALTIMESTAMP, LOCALTIMESTAMP + INTERVAL '5 minutes',
       'CONFIRMED', 0, 'SUCCEEDED', 'NONE'
FROM vehicle v CROSS JOIN generate_series(0, 19) AS s
WHERE v.branch_id = 900 AND v.id BETWEEN 9000001 AND 9000500 AND v.id % 2 = s % 2
ON CONFLICT (id) DO NOTHING;
COMMIT;

-- 추가한 행 수를 쿼리 계획에 반영한다.
ANALYZE vehicle;
ANALYZE reservation;
SELECT branch_id, COUNT(*) AS vehicles FROM vehicle WHERE branch_id IN (900, 901) GROUP BY branch_id;
SELECT COUNT(*) AS benchmark_reservations FROM reservation WHERE branch_id = 900;