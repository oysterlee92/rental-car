package com.example.rental.reservation.infrastructure.repository.jpa;

import com.example.rental.reservation.domain.entity.Vehicle;
import java.time.LocalDateTime;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;

/** PostgreSQL의 기간 비교로 검색 가능한 차량을 조회한다. */
public interface JpaVehicleRepository extends JpaRepository<Vehicle, Long> {
    /**
     * 같은 기간의 유효한 선점이 없는 차량을 조회한다.
     *
     * @param branchId 지점 ID
     * @param pickupAt 인수 시각
     * @param returnAt 반납 시각
     * @param now 만료 판단 시각
     * @return 운영 가능하고 기간이 비어 있는 차량
     */
    @Query(value = """
            SELECT v.*
            FROM vehicle v
            WHERE v.branch_id = :branchId
              AND v.status = 'AVAILABLE'
              AND NOT EXISTS (
                  SELECT 1
                  FROM reservation r
                  WHERE r.vehicle_id = v.id
                    AND ((r.status = 'HELD' AND r.expires_at > :now)
                         OR r.status IN ('PAYMENT_PENDING', 'CONFIRMED', 'RENTED'))
                    AND r.during && tsrange(CAST(:pickupAt AS timestamp without time zone), CAST(:returnAt AS timestamp without time zone), '[)')
              )
              -- 예정 반납 시각에 도달한 미반납 차량은 새 검색에서 제외한다.
              AND NOT EXISTS (
                  SELECT 1 FROM reservation overdue
                  WHERE overdue.vehicle_id = v.id
                    AND overdue.status = 'RENTED' AND overdue.return_at <= :now
              )
            ORDER BY v.id
            """, nativeQuery = true)
    List<Vehicle> findAvailable(
            @Param("branchId") long branchId,
            @Param("pickupAt") LocalDateTime pickupAt,
            @Param("returnAt") LocalDateTime returnAt,
            @Param("now") LocalDateTime now
    );

    /**
     * 같은 차량의 인수·반납 요청이 순서대로 처리되도록 행을 잠근다.
     *
     * @param id 차량 ID
     * @return 차량 정보
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Vehicle> findOneById(long id);

}