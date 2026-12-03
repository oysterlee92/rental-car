package com.example.rental.web.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 상세 화면의 시간 조건 계산에 필요한 설정이다. */
@Configuration
public class WebConfiguration {
    /**
     * 화면 안내에 사용할 시계를 제공한다.
     *
     * @return Asia/Seoul 기준 시계
     */
    @Bean
    public Clock webClock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }
}