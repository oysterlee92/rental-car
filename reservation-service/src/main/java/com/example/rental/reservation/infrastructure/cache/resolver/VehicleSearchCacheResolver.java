package com.example.rental.reservation.infrastructure.cache.resolver;

import com.example.rental.reservation.application.event.VehicleSearchChanged;
import com.example.rental.reservation.application.transaction.VehicleSearchTransactions;
import com.example.rental.reservation.domain.vo.BranchId;
import java.util.Collection;
import java.util.List;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheOperationInvocationContext;
import org.springframework.cache.interceptor.CacheResolver;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.stereotype.Component;

/** 검색과 커밋 후 삭제에 같은 지점별 캐시 영역을 선택한다. */
@Component("vehicleSearchCacheResolver")
public class VehicleSearchCacheResolver implements CacheResolver {
    private final RedisCacheManager manager;
    private final VehicleSearchTransactions transactions;

    /**
     * 지점별 캐시 관리자와 최초 지점 확인용 트랜잭션을 받는다.
     *
     * @param manager 검색 캐시 관리자
     * @param transactions 지점 존재 확인
     */
    public VehicleSearchCacheResolver(RedisCacheManager manager, VehicleSearchTransactions transactions) {
        this.manager = manager;
        this.transactions = transactions;
    }

    /**
     * 검색의 지점 값 객체 또는 커밋된 예약 이벤트에서 지점을 선택한다.
     *
     * @param context 캐시 어노테이션을 붙인 메서드와 인자
     * @return 해당 지점의 캐시 한 개
     * @throws IllegalArgumentException 지원하지 않는 인자를 전달한 경우
     * @throws com.example.rental.reservation.application.exception.BranchNotFoundException 검색 지점이 없는 경우
     */
    @Override
    public Collection<? extends Cache> resolveCaches(CacheOperationInvocationContext<?> context) {
        var argument = context.getArgs()[0];
        long branchId;
        if (argument instanceof BranchId id) {
            branchId = id.value();
            // 없는 지점 ID마다 앱 메모리에 새 캐시 객체가 쌓이지 않도록 생성 전에 확인한다.
            if (!manager.getCacheNames().contains("vehicle-search:" + branchId)) {
                transactions.requireBranch(id);
            }
        } else if (argument instanceof VehicleSearchChanged event) {
            // 이 ID는 입력값이 아니라 상태를 변경한 예약 엔티티에서 가져온 값이다.
            branchId = event.branchId();
        } else {
            throw new IllegalArgumentException("검색 캐시를 선택할 지점 정보를 확인해 주세요.");
        }
        // getCache는 같은 이름의 객체를 재사용하고, 처음이면 기본 설정으로 생성한다.
        return List.of(manager.getCache("vehicle-search:" + branchId));
    }
}