-- 비즈니스 변경과 전송할 이벤트를 같은 DB 트랜잭션에 기록한다.
CREATE TABLE outbox_message (
    event_id UUID PRIMARY KEY,
    topic VARCHAR(100) NOT NULL,
    message_key VARCHAR(100) NOT NULL,
    payload TEXT NOT NULL,
    traceparent VARCHAR(255),
    tracestate TEXT,
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT LOCALTIMESTAMP,
    available_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT LOCALTIMESTAMP,
    published_at TIMESTAMP WITHOUT TIME ZONE,
    lease_token UUID
);
-- 미전송 행만 임대 후보를 찾는다. 완료한 행은 삭제하지 않고 보관한다.
CREATE INDEX idx_outbox_ready ON outbox_message (available_at, created_at)
    WHERE published_at IS NULL;