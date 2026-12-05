package com.example.rental.reservation.application.service;

import com.example.rental.reservation.application.dto.vehicle.BranchResponse;
import com.example.rental.reservation.application.dto.vehicle.SearchResponse;
import com.example.rental.reservation.application.transaction.VehicleSearchTransactions;
import com.example.rental.reservation.domain.vo.BranchId;
import com.example.rental.reservation.domain.vo.RentalPeriod;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.util.List;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 차량 검색 결과를 캐시하고 DB 조회는 별도 트랜잭션 클래스에 요청한다. */
@Service
@Transactional(propagation = Propagation.NEVER)
public class VehicleSearchService {
    private final VehicleSearchTransactions transactions;
    private final ObservationRegistry observations;

    /**
     * DB 조회와 DB 경로 관측 도구를 받는다.
     *
     * @param transactions 읽기 전용 DB 조회
     * @param observations DB 조회 경로 관측
     */
    public VehicleSearchService(VehicleSearchTransactions transactions, ObservationRegistry observations) {
        this.transactions = transactions;
        this.observations = observations;
    }

    /** @return ID 오름차순 지점 목록 */
    public List<BranchResponse> branches() {
        return transactions.branches();
    }

    /**
     * 캐시가 없거나 비활성·조회 오류일 때 DB에서 검색한다.
     *
     * @param branchId 검색 지점
     * @param period 정확한 대여 기간
     * @return 검색 조건과 차량 목록
     */
    @Cacheable(
            cacheResolver = "vehicleSearchCacheResolver",
            key = "#p1.pickupAt() + ':' + #p1.returnAt()",
            condition = "@environment.getProperty('search.cache.enabled', 'true') == 'true'"
    )
    public SearchResponse search(BranchId branchId, RentalPeriod period) {
        return Observation.createNotStarted("vehicle.search.db", observations)
                .observe(() -> transactions.search(branchId, period));
    }
}