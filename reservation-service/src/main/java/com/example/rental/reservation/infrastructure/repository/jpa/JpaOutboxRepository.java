package com.example.rental.reservation.infrastructure.repository.jpa;

import com.example.rental.reservation.infrastructure.outbox.entity.OutboxMessage;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 메시지 보관과 재전송 상태를 PostgreSQL에 저장한다. */
public interface JpaOutboxRepository extends JpaRepository<OutboxMessage, UUID> {
    /**
     * 같은 이벤트 ID의 행이 없을 때만 메시지를 저장한다.
     * @param id 이벤트 ID
     * @param topic 전송 토픽
     * @param messageKey 예약 ID
     * @param payload 이벤트 JSON
     * @param traceparent 요청의 traceId·부모 spanId·샘플링 정보
     * @param tracestate 추적 도구별 추가 정보
     */
    @Modifying
    @Query(value = """
            INSERT INTO outbox_message
                (event_id, topic, message_key, payload, traceparent, tracestate)
            VALUES (:id, :topic, :messageKey, :payload, :traceparent, :tracestate)
            ON CONFLICT (event_id) DO NOTHING
            """, nativeQuery = true)
    void append(
            @Param("id") UUID id,
            @Param("topic") String topic,
            @Param("messageKey") String messageKey,
            @Param("payload") String payload,
            @Param("traceparent") String traceparent,
            @Param("tracestate") String tracestate
    );

    /**
     * 다른 작업자가 잡은 행을 건너뛰고 전송 대상을 잠근다.
     * @param limit 최대 임대 수
     * @return 전송 가능한 메시지
     */
    @Query(value = """
            SELECT * FROM outbox_message
            WHERE published_at IS NULL AND available_at <= LOCALTIMESTAMP
            ORDER BY created_at, event_id
            LIMIT :limit FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxMessage> ready(@Param("limit") int limit);

    /**
     * 현재 임대가 아직 유효한 행의 전송 완료를 기록한다.
     * @param id 이벤트 ID
     * @param token 이번 임대 토큰
     * @return 변경한 행 수
     */
    @Modifying
    @Query(value = """
            UPDATE outbox_message SET published_at = LOCALTIMESTAMP
            WHERE event_id = :id AND lease_token = :token AND published_at IS NULL
            """, nativeQuery = true)
    int markSent(@Param("id") UUID id, @Param("token") UUID token);

    /**
     * 실패한 전송을 5초 뒤 다시 시도할 수 있게 한다.
     * @param id 이벤트 ID
     * @param token 이번 임대 토큰
     */
    @Modifying
    @Query(value = """
            UPDATE outbox_message SET available_at = LOCALTIMESTAMP + INTERVAL '5 seconds'
            WHERE event_id = :id AND lease_token = :token AND published_at IS NULL
            """, nativeQuery = true)
    void retryLater(@Param("id") UUID id, @Param("token") UUID token);

    /** @return 아직 전송 완료되지 않은 메시지 수 */
    long countByPublishedAtIsNull();

    /** @return 미전송 메시지 중 가장 먼저 저장된 메시지의 저장 후 경과 시간(초), 없으면 0 */
    @Query(value = """
            SELECT COALESCE(EXTRACT(EPOCH FROM (LOCALTIMESTAMP - MIN(created_at))), 0)
            FROM outbox_message WHERE published_at IS NULL
            """, nativeQuery = true)
    double oldestSeconds();
}