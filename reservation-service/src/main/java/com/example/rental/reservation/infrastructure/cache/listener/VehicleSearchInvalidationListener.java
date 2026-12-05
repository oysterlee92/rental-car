package com.example.rental.reservation.infrastructure.cache.listener;

import com.example.rental.reservation.application.event.VehicleSearchChanged;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 예약 DB 커밋 이후 Spring Cache에 검색 결과 삭제를 요청한다. */
@Component
public class VehicleSearchInvalidationListener {
    /**
     * 실제 상태 변경이 커밋된 경우 해당 지점의 검색 캐시를 삭제한다.
     *
     * @param event 검색 결과 변경 알림
     */
    @CacheEvict(
            cacheResolver = "vehicleSearchCacheResolver",
            allEntries = true,
            condition = "@environment.getProperty('search.cache.enabled', 'true') == 'true'"
    )
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void invalidate(VehicleSearchChanged event) {
        // 메서드가 정상 반환한 뒤 Spring Cache가 해당 지점의 검색 캐시를 삭제한다.
    }
}