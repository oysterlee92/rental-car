package com.example.rental.reservation.infrastructure.config;

import com.example.rental.reservation.application.dto.vehicle.SearchResponse;
import com.example.rental.reservation.infrastructure.cache.handler.VehicleSearchCacheErrorHandler;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Duration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCache;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.json.JsonMapper;

/** Redis를 Spring Cache 저장소로 연결하고 검색 응답의 저장 형식을 정한다. */
@Configuration
@EnableCaching
public class VehicleSearchCacheConfiguration implements CachingConfigurer {
    private final ObjectProvider<VehicleSearchCacheErrorHandler> errors;

    /**
     * 캐시 기반 설정의 초기화 중 오류 처리기를 너무 일찍 생성하지 않도록 공급자를 받는다.
     *
     * @param errors 캐시 오류 처리기 공급자
     */
    public VehicleSearchCacheConfiguration(ObjectProvider<VehicleSearchCacheErrorHandler> errors) {
        this.errors = errors;
    }

    /**
     * 캐시 오류가 검색·예약 API의 실패로 전파되지 않도록 처리기를 연결한다.
     *
     * @return 로그와 오류 횟수를 기록하는 처리기
     */
    @Override
    public CacheErrorHandler errorHandler() {
        return errors.getObject();
    }

    /**
     * 동적으로 생성할 지점별 검색 캐시의 JSON·TTL·SCAN 삭제 방식을 정한다.
     *
     * @param connections Redis 연결 팩터리
     * @param mapper 날짜와 응답 DTO를 JSON으로 변환할 매퍼
     * @param ttlValue 저장 후 캐시 수명 문자열
     * @return 검색 전용 캐시 관리자
     * @throws IllegalArgumentException TTL이 1~30초 범위를 벗어난 경우
     */
    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connections, JsonMapper mapper, @Value("${search.cache.ttl:5s}") String ttlValue) {
        var ttl = DurationStyle.detectAndParse(ttlValue);
        if (ttl.compareTo(Duration.ofSeconds(1)) < 0 || ttl.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalArgumentException("검색 캐시 TTL을 1~30초로 설정해 주세요.");
        }
        // 타입을 SearchResponse로 고정해 역직렬화 때도 같은 DTO를 복원한다.
        var serializer = new JacksonJsonRedisSerializer<>(mapper, SearchResponse.class);
        var defaults = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(ttl)
                .disableCachingNullValues()
                .computePrefixWith(name -> "rental:" + name + ":v1::")
                .serializeValuesWith(SerializationPair.fromSerializer(serializer));
        var writer = RedisCacheWriter.nonLockingRedisCacheWriter(connections, BatchStrategies.scan(1000));
        return RedisCacheManager.builder(writer)
                .cacheDefaults(defaults)
                .enableStatistics()
                .build();
    }

    /**
     * 모든 지점의 RedisCache 적중·미스를 합산해 누적 카운터로 노출한다.
     *
     * @param manager 검색 캐시 관리자
     * @return 메트릭 등록기
     */
    @Bean
    public MeterBinder vehicleSearchCacheMetrics(RedisCacheManager manager) {
        return meters -> {
            FunctionCounter.builder("search.cache.lookup", manager, value -> lookups(value, true))
                    .tag("result", "hit").description("앱 인스턴스의 검색 캐시 적중 횟수").register(meters);
            FunctionCounter.builder("search.cache.lookup", manager, value -> lookups(value, false))
                    .tag("result", "miss").description("앱 인스턴스의 검색 캐시 미스 횟수").register(meters);
        };
    }

    /**
     * 앱이 생성한 지점별 캐시 통계를 합산한다. 지점 ID를 메트릭 태그로 만들지 않는다.
     *
     * @param manager 검색 캐시 관리자
     * @param hits true면 적중, false면 미스 합계
     * @return 앱 인스턴스 전체의 누적 횟수
     */
    private long lookups(RedisCacheManager manager, boolean hits) {
        return manager.getCacheNames().stream()
                .map(manager::getCache)
                .map(RedisCache.class::cast)
                .mapToLong(cache -> hits ? cache.getStatistics().getHits() : cache.getStatistics().getMisses())
                .sum();
    }
}