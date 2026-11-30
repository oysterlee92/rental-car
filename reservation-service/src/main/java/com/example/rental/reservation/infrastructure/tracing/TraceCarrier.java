package com.example.rental.reservation.infrastructure.tracing;

import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 현재 span의 전파 정보를 추출한다. */
@Component
public class TraceCarrier {
    private final Tracer tracer;
    private final Propagator propagator;

    /**
     * 추적 도구와 W3C 전파 도구를 받는다.
     * @param tracer 현재 span 조회
     * @param propagator 추적 헤더 변환
     */
    public TraceCarrier(Tracer tracer, Propagator propagator) {
        this.tracer = tracer;
        this.propagator = propagator;
    }

    /** @return 현재 요청의 추적 헤더, 추적이 없으면 빈 맵 */
    public Map<String, String> capture() {
        var headers = new HashMap<String, String>();
        var current = tracer.currentSpan();
        if (current != null) {
            propagator.inject(current.context(), headers, Map::put);
        }
        return headers;
    }
}