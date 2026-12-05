package com.example.rental.reservation.infrastructure.cache.handler;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.stereotype.Component;

/** 선택적 캐시의 오류를 기록하고 DB 조회 결과나 커밋된 예약 결과를 반환하게 한다. */
@Slf4j
@Component
public class VehicleSearchCacheErrorHandler implements CacheErrorHandler {
    private final MeterRegistry meters;

    /**
     * 캐시 작업별 오류 횟수를 기록할 메트릭 저장소를 받는다.
     *
     * @param meters 메트릭 저장소
     */
    public VehicleSearchCacheErrorHandler(MeterRegistry meters) { this.meters = meters; }

    /**
     * 조회 실패를 기록하고 검색 메서드가 DB를 조회하도록 허용한다.
     *
     * @param exception Redis 조회·역직렬화 오류
     * @param cache 조회한 캐시
     * @param key 조회 키
     */
    @Override
    public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
        record("get", exception, cache);
    }

    /**
     * 저장 실패를 기록하고 이미 조회한 검색 결과를 반환하게 한다.
     *
     * @param exception Redis 저장·직렬화 오류
     * @param cache 저장할 캐시
     * @param key 저장 키
     * @param value 검색 결과
     */
    @Override
    public void handleCachePutError(
            RuntimeException exception,
            Cache cache,
            Object key,
            Object value
    ) {
        record("put", exception, cache);
    }

    /**
     * 개별 키 삭제 실패를 기록한다.
     *
     * @param exception Redis 삭제 오류
     * @param cache 삭제할 캐시
     * @param key 삭제 키
     */
    @Override
    public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
        record("evict", exception, cache);
    }

    /**
     * 지점 캐시 전체 삭제 실패를 기록하고 커밋된 예약 처리를 마친다.
     *
     * @param exception 해당 지점 캐시 삭제 오류
     * @param cache 삭제할 캐시
     */
    @Override
    public void handleCacheClearError(RuntimeException exception, Cache cache) {
        record("clear", exception, cache);
    }

    /**
     * 검색 조건·예약 ID 없이 작업 종류와 오류를 기록한다.
     *
     * @param operation 실패한 캐시 작업
     * @param exception 원래 캐시 오류
     * @param cache 오류가 난 캐시
     */
    private void record(String operation, RuntimeException exception, Cache cache) {
        meters.counter("search.cache.errors", "operation", operation).increment();
        log.warn(
                "검색 캐시 작업에 실패했습니다. 캐시={}, 작업={}",
                cache.getName(),
                operation,
                exception
        );
    }
}