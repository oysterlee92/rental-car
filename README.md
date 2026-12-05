# 렌트카 예약 시스템

지점과 대여 기간으로 차량을 검색·선점하고 모의 결제로 예약을 확정한 뒤, 인수 전 취소·모의 전액 환불·실제 인수와 반납까지 처리하는 MSA 프로젝트다. Kafka로 결제·환불 요청과 결과를 전달하고 차량 배정·결제·환불의 중복 반영을 막는다. 동기 HTTP 결제 모드로도 실행해 지연을 비교할 수 있다. Redis에 반복 검색 응답을 보관하고 같은 도착률에서 캐시 활성·비활성·장애 동작을 비교한다.

## 구현 기능

| 기능 | 동작 |
| --- | --- |
| 지점·차량 검색 | 지점별 운영 가능한 차량 중 요청 기간에 활성 배정이 없는 차량 조회 |
| Redis 검색 캐시 | Spring Cache 어노테이션·정확한 지점·기간 키·커밋 후 지점별 무효화·짧은 TTL·오류 시 DB 조회 |
| 차량 선점 | 미래 인수 시각과 대여 기간을 검사하고 기본 5분 선점 생성 |
| 요금 확정 | 24시간 단위로 올림한 일수에 일일 요금을 곱해 예약 생성 시 저장 |
| 동시 예약 | PostgreSQL 기간 배제 제약으로 같은 차량의 활성 배정 중복 방지 |
| 요청 재전송 | 같은 요청 키와 예약 조건이면 기존 예약 반환 |
| 비동기 결제 | 요청 아웃박스 접수 후 202 반환, Kafka 요청·결과 메시지로 처리 |
| 모의 승인 | 기본 200~5,000ms 대기와 10% 거절, 실제 과금 없음 |
| 전송 복구 | 예약·결제 DB의 아웃박스, 임대와 재전송 |
| 소비 재시도 | DB 커밋 후 오프셋 진행, 반복 실패는 DLT 보관 |
| 중복 결과 처리 | 예약 ID별 결제 최종 결과 재사용, 예약 확정 중복 변경 방지 |
| 예약 취소 | 인수 전 취소, 차량 배정 해제, 같은 예약 ID 재요청 처리 |
| 모의 환불 | 승인 금액 전액 환불 기록, 결제·취소 경합 처리, 환불 결과 비동기 반영 |
| 차량 인수·반납 | 실제 시각 기록, 중복 요청 처리, 미반납 차량의 다음 인도 차단 |
| 화면 | 검색·선점·결제·취소·인수·반납, 상태별 버튼과 실제 시각 표시 |
| 관측 | Collector 수집, CPU·JVM·HTTP·DB 운영 지표와 결제 지연 대시보드, Loki 로그 패널·Tempo 추적 연결 |
| 검증 | k6 선점·결제·취소·대여 정합성, 동일 도착률의 검색 캐시 비교와 Redis 중단·복구 |


## 기술 구성

| 항목 | 사용 기술 |
| --- | --- |
| Java / Spring Boot | 25 / 4.2.0 |
| 빌드 | Gradle, Groovy DSL |
| 화면 | Spring MVC, Thymeleaf |
| 데이터 접근 / 스키마 | Spring Data JPA / Flyway |
| DB | PostgreSQL 19.0 |
| 검색 캐시 | Redis 7.4.8 |
| 메시징 | Spring Kafka, Apache Kafka 4.1.2 |
| 로컬 실행 | Docker, Docker Compose |
| 메트릭 | Actuator, Micrometer, Prometheus |
| 로그 | SLF4J·Logback JSON 로그, Lombok @Slf4j, Loki |
| 관측 수집 | OpenTelemetry Collector Contrib 0.139.0 |
| 추적 | OpenTelemetry, Tempo |
| 대시보드 | Grafana |
| 부하 테스트 | k6 |

## 서비스 구성

각 서비스는 독립 Spring Boot 앱이고 Gradle 루트에서 공통 빌드를 관리한다. 루트 build.gradle에서 implementation과 annotationProcessor에 같은 Spring Boot BOM을 적용한다. Lombok의 compileOnly와 annotationProcessor 의존성도 루트 subprojects에서 모든 서비스에 공통 적용한다. 서비스별 build.gradle에는 BOM과 Lombok 의존성을 반복해서 적지 않는다.

| 구성 | 책임 | 연결 |
| --- | --- | --- |
| Web | 검색·선점·결제·취소·인수·반납·예약 상세 화면 | Reservation HTTP API |
| Reservation | 검색 캐시·차량 배정·요금·예약·실제 인수·반납 상태 | 예약 DB, Redis, Kafka 요청 전송·결과 소비 |
| Payment | 모의 승인·전액 환불과 최종 결과 | 결제 DB, Kafka 요청 소비·결과 전송 |
| Redis | 짧은 검색 JSON 캐시 | Reservation의 캐시 조회·무효화 |
| Kafka | 결제·환불 요청·결과와 실패 메시지 저장 | 컨슈머 그룹별 처리 위치 유지 |
| OpenTelemetry Collector | 로그·메트릭·추적 수집과 전달 | 공유 JSON 파일, Actuator 수집, OTLP HTTP 수신 |
| Prometheus / Grafana | 메트릭 저장과 대시보드 | Collector의 8889 메트릭 주소 |
| Tempo | 추적 저장과 조회 | Collector가 전달한 OTLP HTTP 추적 |
| Loki | 로그 저장과 검색 | Collector → Loki OTLP, Grafana에서 검색 |

예약 DB와 결제 DB는 컨테이너·계정·볼륨을 분리한다. 서비스는 자기 DB만 직접 조회하고 다른 서비스의 DB에 외래 키를 연결하지 않는다. 도메인 모델에는 JPA 매핑을 함께 사용한다.

## 예약·결제·취소 규칙

| 예약 상태 | 차량 배정 |
| --- | --- |
| HELD | 선점 기한 전까지 유지 |
| EXPIRED | 결제 시작 전 선점 기한이 지나 해제 |
| PAYMENT_PENDING | 결과가 확인될 때까지 유지 |
| CONFIRMED | 승인된 예약으로 유지 |
| PAYMENT_FAILED | 거절·승인 기한 초과 결과 반영 후 해제 |
| CANCELLED | 취소 커밋 후 해제, 환불 대기 중에도 새 예약 가능 |
| RENTED | 예정 기간 배정과 실제 차량 점유, 실제 반납 전까지 대여 중 |
| RETURNED | 실제 반납 완료로 배정·점유 해제 |

결제 금액과 승인 기한은 Reservation DB의 예약 값을 사용한다. Payment는 같은 예약 ID의 최초 조건과 최종 결과를 유지한다. 승인 결과를 저장할 때 기한이 지났다면 FAILED가 되고, 취소되지 않은 예약은 기한 전에 승인됐지만 결과 메시지만 늦으면 확정한다. 일반 만료 작업은 HELD만 처리한다.

비동기 접수는 예약 상태와 요청 아웃박스가 함께 커밋되면 완료된다. Payment의 최종 상태와 결과 아웃박스도 같은 트랜잭션으로 저장한다. Kafka 대기와 모의 sleep 동안 DB 연결·행 잠금을 유지하지 않는다. 전송 성공 뒤 완료 표시 전 종료되면 같은 이벤트가 다시 전송될 수 있어 소비자는 중복을 처리한다.

취소는 인수 시각 전에 가능하고 승인된 금액은 전액 모의 환불한다. 이미 취소한 예약의 재요청은 저장한 상태를 반환한다. 결제 전 취소는 Payment 요청을 만들지 않는다. 결제 확인 중 취소는 승인 여부를 확인한 뒤 환불 여부를 결정한다. 실제 PG 호출이나 송금은 수행하지 않는다.

| 응답 필드 | 값과 의미 |
| --- | --- |
| paymentOutcome | NOT_REQUESTED / PENDING / SUCCEEDED / FAILED: 결제 요청 전·확인 중·승인·미승인 |
| refundStatus | NONE / PENDING / COMPLETED / NOT_REQUIRED: 확인 불필요·확인 중·전액 모의 환불·환불할 승인 금액 없음 |
| cancelledAt | 최초 취소 시각, 취소 전에는 null |
| pickedUpAt / returnedAt | 최초 실제 인수·반납 시각, 처리 전에는 null |

Payment는 payment 행을 먼저 잠가 승인 저장과 환불 판정의 순서를 정한다. 환불 요청이 먼저 도착하면 미완료 승인을 FAILED로 확정하고, 승인 저장이 먼저 커밋됐다면 refund에 전액 환불을 기록한다. 승인 결과는 SUCCEEDED로 남고 환불 결과는 별도 행이다. 취소·대여·반납 뒤 도착한 같은 결제 결과가 CANCELLED·RENTED·RETURNED를 CONFIRMED로 바꾸지는 않는다.

실제 외부 PG를 연결하려면 승인 조회·환불 중복 방지·통신 실패 복구를 추가해야 한다. 사용자 인증과 예약 소유자 검증도 구현 범위에 포함하지 않는다.

## 메시지와 실패 처리

| 토픽 | 소비 그룹 | 용도 |
| --- | --- | --- |
| payment.requested.v1 | payment-workers | 결제 요청 |
| payment.completed.v1 | reservation-results | 결제 결과 |
| payment.requested.v1.DLT | 자동 비즈니스 소비 없음 | 요청 처리 실패 보관 |
| payment.completed.v1.DLT | 자동 비즈니스 소비 없음 | 결과 반영 실패 보관 |
| refund.requested.v1 | refund-workers | 결제 확인·환불 요청 |
| refund.completed.v1 | reservation-refunds | 모의 환불 결과 |
| refund.requested.v1.DLT | 자동 비즈니스 소비 없음 | 환불 요청 실패 보관 |
| refund.completed.v1.DLT | 자동 비즈니스 소비 없음 | 환불 결과 반영 실패 보관 |

토픽은 파티션 3개·복제본 1개이며 보관 기간은 7일이다. 같은 예약 ID를 메시지 키로 사용한다. 단일 브로커 KRaft 실습 구성이며 다중 브로커의 장애 내성을 검증하지 않는다.

메시지 형식·ID 오류는 DLT로 보내고 일반 오류는 1초 간격으로 두 번 더 처리한 뒤 보관한다. DLT 전송이 실패하면 원본 소비를 완료 처리하지 않는다. 미확인 결제는 PAYMENT_PENDING, 취소된 예약의 미확인 환불은 CANCELLED와 refundStatus=PENDING으로 남는다. DLT 이동을 결제 거절·환불 완료로 간주하지 않는다. 원인을 수정한 뒤 해당 메시지를 원본 토픽으로 재전송한다.

아웃박스는 최대 10건을 60초 임대하고 트랜잭션 밖에서 Kafka 승인을 기다린다. 실패한 메시지는 5초 뒤 재시도할 수 있고 배치 종료 후 1초 뒤 다시 조회한다. 완료한 아웃박스 행은 예제에서 삭제하지 않는다. Kafka 보관 기간이 지난 메시지의 자동 복원이나 DLT 자동 비즈니스 재처리는 제공하지 않는다.

## 날짜와 설정

화면·API·엔티티의 날짜는 LocalDateTime이고 한국 시각으로 해석한다. JVM·PostgreSQL 서버·DB·JDBC 연결은 Asia/Seoul을 사용한다. 시각 컬럼은 timestamp without time zone, 기간 비교는 tsrange이며 시작은 포함하고 끝은 제외한다.

| 설정 | 기본값 | 의미 |
| --- | --- | --- |
| PAYMENT_MODE | async | 두 서비스에 동일하게 적용, sync는 HTTP 결제, 환불은 두 모드 모두 Kafka |
| KAFKA_BOOTSTRAP_SERVERS | localhost:9092 | 호스트 앱의 Kafka 초기 접속 주소 |
| REDIS_HOST / REDIS_PORT | localhost / 6379 | 호스트 앱의 Redis 주소, Compose는 redis:6379 |
| SEARCH_CACHE_ENABLED / SEARCH_CACHE_TTL | true / 5s | 검색 캐시 활성화와 Redis 저장 후 수명 |
| Redis connect-timeout / timeout | 각각 100ms | 연결·명령 응답 대기, 전체 요청 제한과 구분 |
| reservation.hold-duration | PT5M | 결제 시작 전 선점 유지 시간 |
| reservation.rental-metrics-delay | 5000 | 대여 현황 DB 집계 종료 후 대기 밀리초 |
| PAYMENT_MIN_MILLIS / PAYMENT_MAX_MILLIS | 200 / 5000 | 모의 대기 밀리초, 최대 허용 지연 30000 |
| PAYMENT_FAILURE_RATE | 0.1 | 거절 비율 0~1 |
| outbox.poll-delay | 1000 | 배치 종료 후 대기 밀리초 |
| Payment 읽기 제한 | 8초 | sync 모드의 Reservation → Payment 대기 |
| Reservation 읽기 제한 | 15초 | Web → Reservation 대기 |
| PAYMENT_WAIT_SECONDS | 120 | 비동기 결제 k6 최종 상태 관측 제한 초 |
| REFUND_WAIT_SECONDS | 120 | 취소 k6 최종 환불 상태 관측 제한 초, k6 실행에 -e로 전달 |
| OTLP_TRACES_ENDPOINT | http://localhost:4318/v1/traces | Collector 추적 수신 주소 |
| APP_LOG_FILE | ./logs/앱이름/application.log | JSON 파일 경로, Compose는 /var/log/rental/앱이름/application.log |

Compose에서는 Kafka를 kafka:9092, 추적 주소를 otel-collector:4318로 덮어쓴다. 추적은 실습용으로 전체 요청을 수집한다. 예약 ID는 로그·추적 속성에만 넣고 메트릭 태그로 사용하지 않는다.

## 검색 캐시

Spring Cache의 @Cacheable로 차량 검색 응답 SearchResponse를 Redis에 JSON으로 저장한다. RedisCacheManager가 직렬화와 TTL을 담당한다. VehicleSearchCacheResolver가 vehicle-search:<지점 ID> 영역을 선택하고 키에는 정확한 인수·반납 시각을 넣는다. 지점 901의 Redis 접두사는 rental:vehicle-search:901:v1::다. 빈 차량 목록도 저장하며 기본 TTL은 Redis 저장 후 5초다. 읽을 때 TTL을 연장하지 않는다.

이미 등록된 지점 영역의 캐시 적중 시 검색 메서드 본문과 DB 트랜잭션을 호출하지 않는다. 미스·비활성·Redis 조회 오류에서는 VehicleSearchTransactions로 지점 확인과 차량 검색을 수행한다. 선점·만료·결제 상태 변경·취소·인수·반납의 실제 상태 변경을 알리는 Spring 이벤트를 발행하고 AFTER_COMMIT 리스너의 @CacheEvict(allEntries = true)가 이벤트에 담긴 지점 영역의 모든 기간 캐시를 삭제한다. 다른 지점의 캐시는 삭제하지 않는다. 상태가 달라지지 않은 재요청·롤백과 환불 결과만의 변경에는 추가 무효화가 없다.

지점별 캐시 객체는 앱 메모리에서 재사용하며 Redis 키의 TTL이 만료돼도 앱이 종료될 때까지 남는다. 최초 검색은 새 영역을 만들기 전 지점 존재 여부를 DB에서 확인해 없는 지점 ID로 객체가 계속 쌓이는 것을 막는다. 이미 등록한 지점은 이 확인을 반복하지 않는다. 지점 삭제 기능은 제공하지 않는다.

삭제는 해당 지점 접두사의 키를 SCAN으로 찾아 수행한다. 다른 지점의 키는 삭제하지 않지만 SCAN은 Redis 키 공간을 순회하므로 비용이 해당 지점의 키 수에만 비례하지는 않는다. 삭제 중 생성된 키나 삭제 후 늦게 저장된 이전 조회 결과가 남을 수 있고, 앱 종료·Redis 오류로 무효화 이벤트를 놓칠 수도 있다. TTL은 저장 후 수명이며 DB 조회 시작부터의 엄격한 최신성을 보장하지 않는다. 최종 배정·요금·실제 인도는 DB에서 다시 검사한다. 직접 SQL로 수정한 값에는 자동 무효화 이벤트가 없다.

Redis 연결·명령 대기는 각각 100ms다. CacheErrorHandler가 조회·저장·삭제 오류를 기록하고 DB 검색 결과나 커밋된 예약 결과를 반환하게 한다. DB 검색 자체의 오류는 호출자에게 전달한다. 서킷 브레이커·동시 채우기 잠금은 구현하지 않으므로 장애 중에도 Redis 호출을 시도하고 동시 미스에는 DB 조회가 중복될 수 있다. 별도의 DB 검색 동시 실행 제한도 없다.

Redis는 infra/redis/redis.conf로 실행한다. 비밀번호 없는 로컬 Compose에서 앱 컨테이너가 접속하도록 bind 0.0.0.0·protected-mode no를 설정하고, 호스트 포트는 127.0.0.1:6379:6379로 제한한다. 이 연결 설정은 로컬 개발용이다. UID·GID 10001:10001, maxmemory 256MiB·컨테이너 메모리 한도 512MiB, allkeys-lru 정책이며 RDB·AOF 영속화와 데이터 볼륨을 사용하지 않는다. 앱의 Redis health 검사는 끄고 캐시 작업 오류·DB 경로·응답 지연을 관측한다.

## 준비 사항

Docker Engine 또는 Docker Desktop과 Docker Compose v2를 준비한다. 이미지 내부에서 Gradle로 빌드하므로 Docker 실행에는 별도 JDK·Gradle 설치가 필요하지 않다. 첫 실행에는 이미지와 의존성을 내려받을 네트워크 연결이 필요하다. 호스트에서 앱을 실행하려면 Java 25와 Gradle도 준비한다.

## API

| API | 동작 |
| --- | --- |
| GET /api/branches | 지점 목록 |
| GET /api/vehicles | branchId·pickupAt·returnAt으로 차량 검색 |
| POST /api/reservations | Idempotency-Key 헤더와 JSON으로 선점 |
| GET /api/reservations/{id} | 예약 상세와 현재 상태 |
| POST /api/reservations/{id}/payment | 결제 접수 또는 저장된 현재 상태 반환 |
| POST /api/reservations/{id}/cancellation | 인수 전 취소, 환불 확인 중 202 + 상세 Location, 그 외 200 |
| POST /api/reservations/{id}/pickup | 인수 가능 시간의 확정 예약 인도, 200 + 현재 상세 |
| POST /api/reservations/{id}/return | 대여 중 예약 반납, 200 + 현재 상세 |
| Payment의 POST /api/payments | sync 모드에서만 제공하는 내부 HTTP 결제 API |

선점 최초 생성은 201, 같은 키·조건의 재전송은 200이다. 비동기 결제 접수는 202, 이미 완료한 결제 결과는 200이다. 입력 오류는 400, 조회 대상 없음은 404, 배정·요청 조건 충돌은 409다. sync 모드의 결제 통신 결과 미확인은 503이며 결제 거절과 구분한다.

검색 API는 다음처럼 확인한다.

```powershell
Invoke-RestMethod 'http://localhost:8081/api/branches'
Invoke-RestMethod 'http://localhost:8081/api/vehicles?branchId=1&pickupAt=2032-03-01T10:00:00&returnAt=2032-03-02T10:00:00'
```

## 실행과 접속

프로젝트 루트에서 실행한다. Flyway는 예약 DB에 V1~V7, 결제 DB에 V1~V3을 적용한다. Flyway는 각 DB의 이력을 확인해 아직 적용하지 않은 마이그레이션을 실행한다.

loki-init은 loki-data에 완료 표시가 없을 때만 root로 소유권을 10001:10001로 맞추고 권한을 설정한다. 성공하면 완료 표시를 남긴 뒤 종료한다. 이후 Loki는 10001:10001 사용자로 실행된다.

otel-collector-init은 application-logs와 otel-collector-data의 완료 표시를 각각 확인한다. 표시가 없는 볼륨만 root로 디렉터리와 10001:10001 소유권·접근 권한을 준비하고, 성공한 볼륨에 완료 표시를 남긴 뒤 종료한다. Web·Reservation·Payment와 Collector는 초기화 성공 후 10001:10001 사용자로 실행한다. 앱은 로그 볼륨에 파일을 쓰고 Collector는 읽기 전용으로 연결한다. Collector의 상태 볼륨만 쓰기 가능하게 연결한다.

완료 표시는 각 볼륨 루트의 .permissions-10001-10001-v1 파일이다. 초기화 컨테이너는 docker compose up에서 다시 실행될 수 있지만, 표시가 있으면 디렉터리 생성과 재귀 소유권 변경·권한 설정을 건너뛴다. 기존 볼륨에 표시가 없으면 처음 한 번 초기화한다. 컨테이너를 다시 만들거나 docker compose down 후 up을 해도 볼륨이 유지되면 표시가 남는다. 볼륨을 새로 만들면 표시도 없어지므로 해당 볼륨만 다시 초기화한다. 초기화에 실패한 볼륨에는 표시를 남기지 않아 다음 실행에서 재시도한다.

```sh
docker compose up --build -d --wait
docker compose ps
```

| 대상 | 접속 정보 |
| --- | --- |
| 검색·예약 화면 | http://localhost:8080 |
| Reservation API | http://localhost:8081 |
| Payment 상태 확인 | http://localhost:8082/actuator/health |
| Grafana | http://localhost:3000, admin / rental-local |
| Prometheus | http://localhost:9090 |
| Tempo | http://localhost:3200 |
| Loki 준비 상태 | http://localhost:3100/ready |
| Collector 상태 | http://localhost:13133 |
| Collector 추적 수신 | http://localhost:4318/v1/traces |
| Redis, 로컬 앱 | localhost:6379 / DB 0, 검색 캐시 전용 |
| Kafka, 로컬 앱 | localhost:9092 |
| Kafka, 컨테이너 사이 | kafka:9092 |
| 예약 DB | localhost:5432 / reservation / reservation / reservation-local |
| 결제 DB | localhost:5433 / payment / payment / payment-local |

DB 접속 정보는 주소 / DB / 계정 / 비밀번호 순서다. 비동기 모드에서는 Payment의 HTTP 결제 API를 열지 않는다.

Kafka는 처음 접속한 주소 이후에 브로커가 알려 주는 advertised listener 주소로 통신한다. 컨테이너가 localhost로 되돌아가거나 로컬 앱이 kafka라는 컨테이너 이름을 받지 않도록 내부·외부 listener를 나눴다. 호스트의 9092는 컨테이너의 외부 listener인 29092에 연결된다.

## 접수와 최종 상태를 나눠 확인하기

화면에서 미래의 빈 기간으로 차량을 선점하고 모의 결제를 누른다. 결제 접수 안내 후 상세 화면이 2초마다 상태를 조회한다. 최종 상태는 CONFIRMED 또는 PAYMENT_FAILED다. 기본 10% 거절이 있으므로 접수 성공과 승인 성공을 같은 의미로 보지 않는다.

API는 PowerShell에서 다음처럼 확인한다.

```powershell
$headers = @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
$body = @{
    branchId = 1
    vehicleId = 1
    pickupAt = '2032-03-01T10:00:00'
    returnAt = '2032-03-02T10:00:00'
} | ConvertTo-Json
$held = Invoke-RestMethod -Method Post -Uri 'http://localhost:8081/api/reservations' -Headers $headers -ContentType 'application/json' -Body $body
$id = $held.id
$queued = Invoke-WebRequest -UseBasicParsing -Method Post -Uri "http://localhost:8081/api/reservations/$id/payment"
$queued.StatusCode
$queued.Headers.Location
$queued.Content
for ($attempt = 0; $attempt -lt 60; $attempt++) {
    $current = Invoke-RestMethod "http://localhost:8081/api/reservations/$id"
    $current.status
    if ($current.status -in @('CONFIRMED', 'PAYMENT_FAILED')) { break }
    Start-Sleep -Milliseconds 500
}
```

새 결제 요청의 응답은 202이고 Location은 예약 상세 API 주소다. 반복 조회가 끝나도 PAYMENT_PENDING이라면 최종 결과를 아직 확인하지 못한 것이며 승인 성공으로 집계하지 않는다. 이미 완료된 예약에 같은 결제 POST를 보내면 200과 기존 최종 상태를 반환한다.

같은 예약 ID의 결제 요청을 여러 번 보내도 예약·결제 DB와 결과는 같아야 한다. 실제로 재실행할 때는 이미 확정된 기간을 피하도록 새 날짜를 사용한다.

## 취소와 환불 확인

선점·결제 상세 화면에서 예약 취소를 누른다. 인수 시각은 서버에서 검사한다. 취소한 예약은 CANCELLED가 되고, 환불 확인이 필요하면 refundStatus=PENDING이 반환된다. 상세 화면은 환불 확인 중에도 주기적으로 갱신된다.

위 API 예시에서 얻은 예약 ID로 취소하고 상세를 조회한다.

```powershell
$cancellation = Invoke-WebRequest -UseBasicParsing -Method Post "http://localhost:8081/api/reservations/$id/cancellation"
$cancellation.StatusCode
$cancellation.Headers.Location
for ($attempt = 0; $attempt -lt 120; $attempt++) {
    $current = Invoke-RestMethod "http://localhost:8081/api/reservations/$id"
    $current | Select-Object status, paymentOutcome, refundStatus, cancelledAt
    if ($current.refundStatus -ne 'PENDING') { break }
    Start-Sleep -Milliseconds 500
}
```

NONE은 결제 요청 전 취소, COMPLETED는 모의 전액 환불, NOT_REQUIRED는 승인 금액이 없다는 뜻이다. PENDING이 남으면 아웃박스·소비 위치·DLT를 확인한다. 같은 취소를 다시 요청해도 환불 기록을 늘리지 않는다.

선점 취소·결제 결과 후 취소·결제와 취소 동시 요청은 다음 스크립트로 확인한다. 앱이 실행 중인 상태에서 k6 컨테이너만 시작한다.

```sh
docker compose --profile load run --rm --no-deps -e RUN_ID=1 -e REFUND_WAIT_SECONDS=120 k6 run /scripts/cancellation-race.js
```

재실행할 때 RUN_ID를 늘려 대여 기간을 나눈다. cancellation_submit은 취소 HTTP 응답 시간(ms), cancellation_terminal_wait는 취소 전송부터 최종 상세 상태를 관측할 때까지의 시간(ms)이다. 후자는 폴링 간격을 포함하고, 동시 전송에서는 함께 기다린 결제 응답 시간도 포함될 수 있다. 취소 재요청 결과 일치와 취소한 차량·기간 재선점도 검사한다.

승인 후 환불 경로를 확인하려면 PAYMENT_FAILURE_RATE=0으로 Payment를 실행하고 결제 결과 후 취소 사례를 확인한다. 기본 설정에서는 결제 거절에 따라 NOT_REQUIRED도 정상 결과다. 스크립트는 같은 예약 ID의 환불 DB 행 수까지 조회하지 않으므로 DB 검증도 함께 수행한다.

```sql
-- 예약 DB: 최종 환불 결과를 아직 확인하지 못한 취소 건수
SELECT COUNT(*) AS pending_refunds
FROM reservation WHERE status = 'CANCELLED' AND refund_status = 'PENDING';

-- 결제 DB: 원금과 실제 모의 환불 금액
SELECT p.reservation_id, p.status AS payment_status, p.amount AS payment_amount,
       r.status AS refund_status, r.amount AS refund_amount
FROM payment p JOIN refund r ON r.reservation_id = p.reservation_id;
```

## 차량 인수와 반납

결제가 확정된 예약만 인수할 수 있다. 인수 가능 구간은 인수 예정 시각 이상·반납 예정 시각 미만이다. 화면의 차량 인수 버튼은 현재 시각에 맞춰 표시하며 API에서도 시각·예약 상태·차량 운영 상태를 검사한다. 인수 전부터 열어 둔 상세 화면은 예약 상태 새로고침으로 표시를 갱신한다.

| 처리 | 상태·기록 |
| --- | --- |
| 인수 | CONFIRMED → RENTED, pickedUpAt 기록 |
| 반납 | RENTED → RETURNED, returnedAt 기록 |
| 인수·반납 재요청 | 최초 실제 시각과 현재 상태 반환 |
| 반납 후 인수·결제 재요청 | RETURNED를 반환하고 상태를 되돌리지 않음 |
| 대여·반납 후 취소 | 409 |

실제 인수·반납 시각은 서버 Clock으로 기록하고 pickupAt·returnAt은 계약한 예정 시각으로 남긴다. 반납 예정 시각이 지나도 자동 반납하지 않는다. 지연 반납은 허용하고 조기 반납 시 자동 환불·지연 반납 추가 요금은 구현하지 않는다.

기간 배제 제약은 HELD·PAYMENT_PENDING·CONFIRMED·RENTED를 검사한다. 실제 대여 중인 예약은 차량 행 잠금과 RENTED 부분 고유 인덱스로 차량당 하나만 허용한다. 앞 예약이 미반납이면 다음 예약의 인수는 409다. 실제 반납 후 다음 예약의 인수 가능 시간 안에서 다시 요청한다.

예정 반납 시각에 도달한 미반납 차량은 검색에서 제외하고 새 선점도 거부한다. 기존 다음 예약을 자동 취소·환불하거나 차량을 자동 교체하지 않는다. 반납 완료는 실제 대여와 활성 기간 배정을 종료한다. 정비 대기·손상 정산·노쇼 처리는 구현하지 않는다. 직원 인증·인도 권한 검사도 구현 범위에 포함하지 않는다.

이미 인수할 수 있는 확정 예약 ID로 API를 확인한다. 실제 시각을 요청 본문에 보내지 않는다.

```powershell
Invoke-RestMethod -Method Post "http://localhost:8081/api/reservations/$id/pickup"
Invoke-RestMethod "http://localhost:8081/api/reservations/$id"
Invoke-RestMethod -Method Post "http://localhost:8081/api/reservations/$id/return"
```

실제 시각을 기다리는 기능 검증은 다음과 같이 실행한다. 검사 차량의 앞으로 4분에 활성 예약·대여가 없어야 한다. 거절 비율 0으로 두 예약을 승인하고, 단일 반복 안에서 인수·반납 요청을 각각 세 개씩 동시에 보낸다. 전체 실행은 보통 1분 이상 걸리며 처리량 벤치마크가 아니다.

```powershell
$env:PAYMENT_FAILURE_RATE = '0'
docker compose up -d --wait payment-service
docker compose --profile load run --rm --no-deps -e BASE_URL=http://reservation-service:8081 -e BRANCH_ID=1 -e VEHICLE_ID=1 k6 run /scripts/rental-lifecycle.js
Remove-Item Env:PAYMENT_FAILURE_RATE
docker compose up -d --wait payment-service
```

조기 인수·인수 전 반납·대여 후 취소 거부, 최초 실제 시각의 재사용, 지연 반납 중 검색·새 선점·다음 인수 차단, 앞 차량 반납 후 다음 인수를 확인한다. 예상한 409만 요청별 기대 응답으로 지정한다. k6는 DB 행 수를 직접 조회하지 않으므로 정합성 SQL도 함께 확인한다.

```sql
-- 예약 DB: 차량별 실제 대여가 중복되면 안 된다. 기대 결과는 0행이다.
SELECT vehicle_id, COUNT(*) FROM reservation WHERE status = 'RENTED'
GROUP BY vehicle_id HAVING COUNT(*) > 1;

-- 실제 시각과 계약 시각을 비교한다.
SELECT id, vehicle_id, status, pickup_at, picked_up_at, return_at, returned_at
FROM reservation WHERE picked_up_at IS NOT NULL ORDER BY picked_up_at DESC;

-- 반납 예정 시각부터 현재까지의 미반납 지연 시간이다. 단위는 초다.
SELECT id, EXTRACT(EPOCH FROM (LOCALTIMESTAMP - return_at)) AS overdue_seconds
FROM reservation WHERE status = 'RENTED' AND return_at <= LOCALTIMESTAMP;
```

## Kafka의 처리 위치 확인

토픽과 컨슈머 그룹의 처리 위치는 다음 명령으로 확인한다.

```sh
docker compose exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --list
docker compose exec -T kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:9092 --group payment-workers --describe
docker compose exec -T kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:9092 --group reservation-results --describe
docker compose exec -T kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:9092 --group refund-workers --describe
docker compose exec -T kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:9092 --group reservation-refunds --describe
```

LAG는 각 파티션의 아직 처리하지 못한 건수다. 결제를 모두 처리하고 나면 관련 네 그룹의 lag가 0으로 내려가는지 확인한다. DLT에 보관하고 원본 소비 위치를 진행한 경우에도 원본 lag는 0이 될 수 있으므로 DLT 건수와 예약의 최종 상태도 같이 확인한다.

각 DB의 아웃박스는 별도로 조회한다. published_at이 있는 메시지는 Kafka 전송 승인을 받은 것이며 소비자가 비즈니스 처리를 완료했다는 뜻은 아니다.

```sql
-- 예약 DB와 결제 DB에서 각각 실행한다.
SELECT event_id, topic, message_key, created_at, available_at, published_at, lease_token
FROM outbox_message
ORDER BY created_at DESC;

SELECT COUNT(*) AS unpublished
FROM outbox_message WHERE published_at IS NULL;
```

최종 데이터 정합성도 확인한다.

```sql
-- 결제 DB: 예약 ID별 결제가 한 행인지와 최종 상태를 확인한다.
SELECT reservation_id, amount, expires_at, completed_at, status FROM payment;

-- 예약 DB: 활성 배정끼리 같은 차량과 기간이 겹치지 않아야 한다. 기대 결과는 0행이다.
SELECT a.id, b.id
FROM reservation a
JOIN reservation b ON a.vehicle_id = b.vehicle_id
    AND a.id < b.id AND a.during && b.during
WHERE a.status IN ('HELD', 'PAYMENT_PENDING', 'CONFIRMED', 'RENTED')
  AND b.status IN ('HELD', 'PAYMENT_PENDING', 'CONFIRMED', 'RENTED');
```

위 두 SELECT는 서로 다른 DB에서 실행한다. 서비스 코드가 다른 서비스의 DB를 직접 조회하게 만들지는 않는다.

## 중단과 재전달 검증

다음은 기능의 실패 경로를 확인하는 실험이다. 각 실험에는 새로운 예약과 빈 대여 기간을 사용한다.

| 실험 | 관찰할 결과 |
| --- | --- |
| Payment 중단 후 접수 | 202는 반환되며 예약은 결제 중 유지, 요청 토픽 lag 증가 |
| Kafka 중단 후 접수 | 요청 아웃박스에 미전송 행이 남고 예약은 결제 중 유지 |
| 다시 시작 | 아웃박스 전송·소비가 재개되고 최종 상태 반영 |
| 같은 요청 이벤트 재전달 | 결제 한 행과 동일 결과 유지, 확정 상태 중복 변경 없음 |
| 형식이 잘못된 이벤트 | DLT에 보관되고 정상 메시지 처리는 계속 진행 |
| 승인 기한을 넘긴 대기 | Payment가 FAILED를 저장한 뒤 예약 배정 해제 |

앱들이 정상 시작한 뒤 Payment만 중지해 본다.

```sh
docker compose stop payment-service
```

새 예약의 결제 API를 호출하고 202와 PAYMENT_PENDING, payment-workers 그룹의 lag를 확인한다. 아웃박스 전송이 끝났다면 예약 DB 미전송 건수는 0이어도 소비 lag는 남는다. 다음 명령으로 다시 시작한다.

```sh
docker compose start payment-service
```

Kafka 중단 실험도 정상 시작 이후 진행한다. 현재 Compose의 앱 기동 순서는 Kafka의 초기 상태 확인을 기다리므로 브로커를 끈 채 앱을 처음 시작하는 실험과는 구분한다.

```sh
docker compose stop kafka
```

새 결제를 접수하고 예약 DB에서 미전송 아웃박스와 전송 실패 메트릭을 확인한다. 이후 다시 시작해 메시지가 전송되고 결과가 반영되는지 확인한다. 임대 중 프로세스까지 종료했다면 최대 60초 임대 만료도 기다릴 수 있다.

```sh
docker compose start kafka
```

같은 요청 이벤트를 재전달하려면 처리한 메시지의 키와 본문을 읽어 같은 토픽에 보낸다. PowerShell 예시는 가장 먼저 보관된 한 건을 사용하므로 대상 예약 ID를 확인한 뒤 실행한다.

```powershell
$record = docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 --topic payment.requested.v1 --from-beginning --max-messages 1 --timeout-ms 10000 --property print.key=true --property 'key.separator=|'
$record
$record | docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 --topic payment.requested.v1 --property parse.key=true --property 'key.separator=|'
```

결제 DB의 해당 예약 ID 행과 최종 상태가 바뀌지 않아야 한다. 이미 전송 완료한 같은 결과 아웃박스를 무조건 다시 발행하지는 않는다. 결과 반영 실패가 DLT에 남은 경우에는 그 결과 메시지를 재전달해야 한다.

형식 오류 실험은 예약에 연결되지 않는 잘못된 JSON 한 건을 요청 토픽에 보낸다.

```powershell
'demo|{not-json}' | docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 --topic payment.requested.v1 --property parse.key=true --property 'key.separator=|'
docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 --topic payment.requested.v1.DLT --from-beginning --max-messages 1 --timeout-ms 10000 --property print.key=true --property 'key.separator=|'
```

DLT는 자동 승인·거절 큐가 아니다. 실제 비즈니스 메시지가 DLT에 남았다면 먼저 예외와 원래 예약·결제 상태를 확인하고 처리 코드나 조건을 수정한다. 그 뒤 읽은 메시지의 키·본문을 해당 원본 토픽으로 재전송한다. 위의 의도적으로 잘못 만든 JSON을 그대로 재전송하면 다시 DLT로 이동한다. DLT를 읽었다는 이유로 원본 예약의 상태를 직접 덮어쓰지 않는다.

## 동기·비동기 지연 비교

모드를 바꾸기 전에는 테스트 예약의 최종 상태, 두 DB의 미전송 0건, 두 그룹의 lag 0과 DLT 미처리 여부를 확인한다. 처리 중에 모드를 바꾸면 한쪽은 HTTP를 기대하고 다른 쪽은 Kafka만 소비하는 상태가 될 수 있다. 두 서비스는 항상 같은 PAYMENT_MODE로 재생성한다.

먼저 승인만 일어나는 동기 기준 실험을 실행한다. PowerShell에서 다음처럼 설정한다.

```powershell
$env:PAYMENT_MODE = 'sync'
$env:PAYMENT_FAILURE_RATE = '0'
$env:PAYMENT_MIN_MILLIS = '200'
$env:PAYMENT_MAX_MILLIS = '5000'
$env:VUS = '5'
$env:ITERATIONS = '20'
$env:RUN_ID = '10'
docker compose up -d --wait payment-service reservation-service web-service
docker compose --profile load run --rm k6 run /scripts/payment-latency.js
```

비동기 모드로 재생성하고 같은 동시 사용자 수·요청 수·승인 지연으로 측정한다.

```powershell
$env:PAYMENT_MODE = 'async'
$env:RUN_ID = '11'
docker compose up -d --wait payment-service reservation-service web-service
docker compose --profile load run --rm k6 run /scripts/async-payment-latency.js
```

payment-latency.js는 200 최종 결과를 기대하는 동기 전용 스크립트다. async-payment-latency.js는 202 접수 지연과 예약 상세에서 최종 상태를 관측할 때까지의 시간을 분리한다. 기본 0.5초 간격으로 조회하므로 관측 시간에는 최대 한 조회 간격 수준의 추가 지연이 생긴다.

두 스크립트의 RUN_ID는 이미 확정한 기간 재사용을 피하는 값이다. 재실행마다 바꾸고 ITERATIONS는 1~1,000으로 사용한다. 동기 스크립트는 2030년 7월, 비동기 스크립트는 2031년 1월을 기준으로 서로 다른 슬롯을 만든다. 실제 실행 시 생성된 인수일이 미래인지 확인한다.

| 방식 | 결제 API p95 / p99 | 최종 상태 관측 p95 / p99 | DB 확정 지연 | 미완료 수 | 미전송·lag·DLT |
| --- | --- | --- | --- | --- | --- |
| sync | 직접 측정 | 응답이 최종 결과 | 직접 측정 | 직접 측정 | 해당 모드의 상태 확인 |
| async | 202 접수 지연 측정 | 조회로 최종 상태를 관측한 시간 | 직접 측정 | 직접 측정 | 직접 측정 |

이 표는 측정 전 양식이다. 비동기 접수 지연이 줄어도 결제 소비가 밀리면 최종 확정 시간은 늘어날 수 있다. 가상 사용자마다 최종 상태를 기다리는 폐쇄형 부하이므로 동시에 미완료 상태로 남을 수 있는 요청도 VUS의 영향을 받는다. 이 실험만으로 지속 유입 한계 처리량을 단정하지 않는다.

부하를 높일 때도 202 건수뿐 아니라 unfinished_payments, 컨슈머 lag, 오래된 미전송 시간과 예약의 PAYMENT_PENDING 체류를 함께 본다.

```sh
docker compose --profile load run --rm k6
```

## 검색 캐시 정합성과 부하 비교

실행한 로컬 개발 DB에 검색 전용 데이터를 추가한다. 지점 900은 차량 500대·기간 배정 5,000건, 지점 901은 정합성 검사용 차량 1대다. 검색용 확정 예약은 Payment 호출 없이 만든 데이터이므로 결제·환불·인수 검증에는 API로 만든 예약을 사용한다.

```sh
docker compose cp ./scripts/search-fixture.sql postgres:/tmp/search-fixture.sql
docker compose exec -T postgres psql -U reservation -d reservation -v ON_ERROR_STOP=1 -f /tmp/search-fixture.sql
# 검색 캐시만 저장하는 Redis DB 0을 비워 직접 추가한 데이터를 반영한다.
docker compose exec -T redis redis-cli FLUSHDB
docker compose --profile load run --rm --no-deps -e BRANCH_ID=901 -e VEHICLE_ID=9010001 k6 run /scripts/search-cache-consistency.js
```

정합성 검사는 캐시 활성·TTL 5초·Redis 정상 상태에서 실행한다. 테스트 기간에는 지점 901의 다른 활성 예약과 다른 클라이언트의 검색·예약 상태 변경이 없어야 한다. 지점 900 캐시를 준비하고 지점 901의 선점·취소 후에도 DB 재조회 없이 재사용하는지 확인한다. DB 경로 카운터는 앱 전체 값이므로 검사 중 다른 검색을 섞지 않는다. 양수·빈 결과 적중, 선점·취소 후 해당 지점 결과 변경과 다른 지점 캐시 보존, 재전송·충돌 롤백의 무효화 생략, 맞붙은 기간 구분과 TTL 후 DB 재조회를 확인한다.

캐시 활성·비활성은 Reservation 환경 변수로 바꾸고 컨테이너를 재생성한다. 같은 데이터·도착률·기간·추적 비율을 사용한다. 단일 Reservation 인스턴스에 직접 요청하고 다른 검색·예약 변경이 없는 환경에서 실행한다. 다중 인스턴스 실험에는 노드별 카운터 집계가 필요하다.

```powershell
$env:SEARCH_CACHE_TTL = '5s'
$env:SEARCH_CACHE_ENABLED = 'false'
docker compose up -d --no-deps --wait reservation-service
docker compose --profile load run --rm --no-deps -e BRANCH_ID=900 -e CACHE_LABEL=off -e WORKLOAD=hot -e RATE=30 -e DURATION=60s k6 run /scripts/search-cache-load.js
$env:SEARCH_CACHE_ENABLED = 'true'
docker compose up -d --no-deps --wait reservation-service
docker compose exec -T redis redis-cli FLUSHDB
docker compose --profile load run --rm --no-deps -e BRANCH_ID=900 -e CACHE_LABEL=on -e WORKLOAD=hot -e RATE=30 -e DURATION=60s k6 run /scripts/search-cache-load.js
```

WORKLOAD=hot은 4조건 반복, wide는 매번 다른 기간, mixed는 80% 반복·20% 다른 기간이다. 각 유형을 캐시 비활성·활성으로 비교한다. CACHE_LABEL은 k6 결과 이름이고 실제 앱 설정은 SEARCH_CACHE_ENABLED다. 기본 준비 요청은 20회 × 4조건이며 WARMUP_ROUNDS=0의 준비 없는 실험은 별도 구간으로 해석한다.

constant-arrival-rate로 검색 시작 도착률을 고정하고 dropped_iterations가 0이 아니면 실패 처리한다. 응답 차량 수·ID 집합·정렬·기간을 검증하고 측정 구간의 search_latency p95·p99(ms), 적중률·DB 검색 경로/요청을 기록한다. JVM 시작 시각과 카운터 차이도 확인한다. 준비 요청·Actuator 요청은 search_latency에 포함하지 않는다.

측정 검색 수는 마지막 JSON의 requests와 search_latency 표본 수를 사용한다. 전체 http_reqs에는 준비·Actuator 요청도 들어간다. search_latency는 timings.duration으로 전송·대기·수신 합이며 연결 확보·TCP/TLS 연결 시간을 제외한다.

같은 조합을 최소 3회 반복하고 활성·비활성 순서를 바꾸며 CPU·메모리·GC·DB 대기와 함께 읽는다. 캐시 미스가 많거나 JSON·네트워크 비용이 크면 캐시가 더 느릴 수 있다. 백분위끼리 단순 평균한 값을 전체 요청의 p95라고 부르지 않는다. 성능 수치는 직접 측정해 기록한다.

| 캐시·유형 | search_latency p95 / p99(ms) | 적중률 | DB 검색 경로/요청 | 오류·누락 반복 |
| --- | --- | --- | --- | --- |
| off / hot | 직접 기록 | 직접 기록 | 직접 기록 | 직접 기록 |
| on / hot | 직접 기록 | 직접 기록 | 직접 기록 | 직접 기록 |
| off / wide | 직접 기록 | 직접 기록 | 직접 기록 | 직접 기록 |
| on / wide | 직접 기록 | 직접 기록 | 직접 기록 | 직접 기록 |
| off·on / mixed | 각각 기록 | 각각 기록 | 각각 기록 | 각각 기록 |

정상 기동 후 Redis만 중지해 같은 도착률에서 장애 우회를 검사한다. 캐시 활성 상태로 실행하며 --no-deps가 부하 실행 중 의존 컨테이너를 다시 시작하지 않게 한다.

```powershell
docker compose stop redis
Invoke-RestMethod 'http://localhost:8081/actuator/health'
docker compose --profile load run --rm --no-deps -e BRANCH_ID=900 -e CACHE_LABEL=outage -e WORKLOAD=hot -e RATE=30 -e DURATION=60s k6 run /scripts/search-cache-load.js
docker compose up -d --no-deps --wait redis
docker compose exec -T redis redis-cli PING
docker compose --profile load run --rm --no-deps -e BRANCH_ID=900 -e CACHE_LABEL=recovery -e WORKLOAD=hot -e RATE=30 -e DURATION=60s k6 run /scripts/search-cache-load.js
Remove-Item Env:SEARCH_CACHE_ENABLED
Remove-Item Env:SEARCH_CACHE_TTL
docker compose up -d --no-deps --wait reservation-service
```

장애 중 200 응답·동일 결과와 캐시 작업 오류·DB 경로 증가를, 복구 후 적중 재개를 확인한다. 캐시 장애 때 늘어나는 DB 요청을 감당하는지도 지연·오류·DB 대기로 판단한다. Redis 재시작은 앱 재시작과 구분한다.

## 취소·환불 관측

Grafana의 취소 접수 p95는 Reservation 서비스 진입부터 취소 DB 커밋까지, 모의 환불 처리 p95는 Payment 환불 서비스 진입부터 환불·결과 아웃박스 커밋까지의 초 단위 지표다. Kafka 대기 시간과 최종 상태 폴링 시간은 포함하지 않는다. 예약 ID로 Loki 로그를 찾고 traceId로 Tempo를 연결한다. 환불 리스너의 추적은 Kafka 관측으로 연결한다.

## 대여·반납 관측

reservation.pickup과 reservation.return은 서비스 진입부터 DB 커밋 또는 오류 반환까지의 요청 처리 시간이다. Prometheus에서는 초 단위이며 재요청·거절도 포함한다. 실제 차량 이용 시간이나 지연 반납 시간이 아니다.

rental.active는 RENTED 예약 수, rental.overdue는 그중 반납 예정 시각에 도달했지만 미반납인 예약 수다. 5초 주기로 한 DB 조회에서 집계하며 Collector 수집 주기에 따른 추가 지연이 있다. 초기·집계 실패 값은 NaN으로 정상적인 0건과 구분한다. 같은 DB를 읽는 앱 인스턴스의 값을 합산하지 않고 대시보드에서 max로 표시한다. 인스턴스별 집계 시각 차이가 있으므로 정확한 재고 판단은 DB 조회로 수행한다.

Grafana의 인수·반납 p95와 대여 중·미반납 건수 패널을 확인한다. 예약 ID는 Loki 로그와 Tempo 추적에서 연결하고 예약·차량 ID를 메트릭 태그로 넣지 않는다.

## 검색 캐시 관측

http.server.requests의 uri=/api/vehicles는 검색 HTTP 처리 시간·완료 요청 수다. MVC 처리와 응답 직렬화를 포함하고 클라이언트 네트워크 시간은 포함하지 않는다. vehicle.search.db는 검색 DB 트랜잭션 호출부터 반환까지이며 지점 확인·차량 조회·DTO 변환을 포함한다. Prometheus 단위는 초, k6 search_latency는 ms다. 새 지점 영역의 최초 존재 확인은 이 DB 경로 관측 바깥의 읽기 트랜잭션이다. DB 경로 호출 수를 전체 SQL 실행 횟수로 표시하지 않는다.

search.cache.lookup의 hit·miss는 각 앱 인스턴스에서 지점별 RedisCache 통계를 합산한 값이다. 동적 캐시를 지점별 메트릭으로 등록하지 않아 지점 ID가 태그로 늘어나지 않는다. 비활성 요청은 포함하지 않는다. 실험의 적중률은 hit 증가량/검색 HTTP 완료 요청 수로 계산하므로 비활성·장애 요청도 분모에 들어간다. search.cache.errors는 get·put·evict·clear 작업 오류 횟수다. 한 요청에서 조회와 저장이 모두 실패할 수 있어 실패 요청 수와 구분한다.

Grafana 검색 패널과 CPU·JVM·DB 패널을 함께 확인한다. [5m] rate에는 앞 실험이 섞일 수 있으므로 실행별 비교에는 k6 카운터 차이를 사용한다. 앱 재시작 시 통계가 초기화되므로 스크립트가 JVM 시작 시각도 검사한다. 캐시 오류는 JSON 로그, DB 조회는 vehicle.search.db 추적에서 확인한다. 검색 조건·지점·예약 ID를 메트릭 태그로 넣지 않는다.

Redis 서버 상태는 redis-cli INFO memory·INFO stats로 확인한다. keyspace_hits는 서버의 명령 통계로 검색 HTTP 요청을 분모로 계산한 적중률과 구분한다.

## 대시보드·추적·로그 읽기

로그·메트릭·추적은 OpenTelemetry Collector를 거쳐 저장소로 전달한다.

| 데이터 | 수집·저장 경로 |
| --- | --- |
| 로그 | 앱 JSON 파일 → Collector filelog → Loki |
| 메트릭 | Actuator → Collector prometheus 수신기 → Collector 8889 → Prometheus |
| 추적 | 앱 OpenTelemetry → Collector 4318 → Tempo |

Prometheus는 Collector의 주소만 수집한다. 앱의 OTLP 메트릭 전송은 끈다. Collector 상태는 http://localhost:13133 에서 확인하고, 전달 결과는 실제 로그·메트릭·추적 조회로 확인한다. 이 상태 주소만으로 저장소 전송 성공을 판단하지 않는다.

Grafana의 렌트카 검색·예약·결제·대여 관측 대시보드에서 동기 요청 p95·p99, 비동기 접수 p95, 예약 생성부터 확정까지의 p95를 비교한다. 최근 5분 이동 구간을 사용하므로 모드 전환 직후에는 이전 실험의 데이터가 섞일 수 있다. 실험 구간과 집계 범위를 맞춰 해석한다.

대시보드 위쪽에는 기본 운영 지표를, 그 아래에는 결제 지연 패널을 배치한다. 아래쪽의 앱 로그·ERROR 로그 패널은 Loki를 조회한다.

| 패널 | 확인할 내용 |
| --- | --- |
| 메트릭 수집 상태 | 앱의 메트릭 주소와 Collector 수집 성공은 1, 실패는 0이다. 비즈니스 기능의 정상 여부와는 별개다. |
| 프로세스 CPU 사용률 | JVM이 보고하는 앱 프로세스의 CPU 사용률이다. 호스트나 Docker 전체 사용률은 아니다. |
| JVM 힙 메모리 | 사용 용량과 JVM이 현재 확보한 용량을 비교한다. 확보 용량은 최대 허용 용량이나 프로세스 전체 메모리가 아니다. |
| GC 중단 시간 비율 | 사용하지 않는 객체를 정리하는 GC 때문에 멈춘 누적 시간을 최근 5분의 비율로 본다. 개별 GC의 p95는 아니다. |
| HTTP 처리량·5xx 비율 | Actuator 요청을 제외한 초당 요청 수와 서버 오류 비율이다. 예약 충돌 409를 5xx 오류로 세지 않는다. |
| JVM 스레드 | 현재 스레드와 모니터 잠금을 기다리는 BLOCKED 스레드를 비교한다. HTTP 요청 수나 가상 스레드 전체 수가 아니다. |
| DB 사용·최대 연결·대기 | 사용 연결이 최대치에 가까워질 때 연결을 빌리려는 대기가 늘어나는지 확인한다. DB가 없는 Web에는 값이 없다. |
| 앱 로그·ERROR 로그 | 대시보드 조회 시간 범위에서 세 앱의 최신 로그를 각각 최대 200줄 조회한다. ERROR가 없으면 해당 패널이 비어 있을 수 있다. |

처리량이 늘면서 CPU·힙·GC·DB 대기 중 무엇이 함께 늘어나는지 보고 결제 지연과 연결해 해석한다. 요청이 없거나 GC가 아직 발생하지 않은 구간에는 일부 지표가 표시되지 않을 수 있다. 수집이 끊긴 상태를 정상적인 0으로 해석하지 않도록 수집 상태도 함께 본다.

로그 패널의 한 줄을 펼치면 JSON 필드와 traceId의 Tempo 링크를 확인할 수 있다. 조회 범위가 넓거나 예약 ID로 더 좁혀야 하면 Explore에서 검색한다. 패널은 Loki의 조회 결과를 표시하므로 수집되지 않은 로그를 새로 만들어 주지는 않는다.

아웃박스의 미전송 건수와 미전송 메시지의 저장 후 경과 시간은 DB에 저장한 메시지가 Kafka로 전달되지 못하고 있는지 보여 준다. Kafka 그룹 lag는 Kafka에 저장됐지만 해당 컨슈머 그룹이 아직 처리를 완료하지 않은 메시지 수를 보여 준다. Kafka 리스너 p95에는 Payment의 모의 승인 대기도 포함된다. DB 연결 사용량과 비교해 sleep 중 연결을 잡지 않는지도 확인한다.

Tempo에서는 원래 결제 접수 traceId로 추적을 찾는다. 요청이 반환된 뒤 실행된 outbox.publish와 Kafka 전송·소비, payment.mock, 결과 아웃박스 전송, reservation.payment.result가 이어지는지 확인한다. 수동 콘솔 재전송은 원래 추적 헤더를 복사하지 않으므로 별도 trace가 생길 수 있으며 reservationId로 같은 예약을 연결한다.

```sh
docker compose logs --tail=200 reservation-service payment-service
```

PowerShell에서는 예약 ID로 로그를 좁힌다.

```powershell
docker compose logs --no-log-prefix reservation-service payment-service | Select-String $id
```

결제·아웃박스 처리 로그는 JSON의 traceId와 reservationId로 찾는다. 시작 로그나 메시지를 해석하기 전에 발생한 JSON 형식 오류처럼 예약에 연결되지 않는 로그에는 reservationId가 없을 수 있다.

Grafana Explore에서 Loki를 선택해 예약 ID로 Reservation·Payment의 로그를 함께 검색한다. Collector의 filelog 수신기가 공유 application-logs 볼륨에서 앱 3개의 JSON 파일을 읽어 Loki에 OTLP로 전송한다. 아웃박스와 소비 재시도로 traceId가 여러 개라면 reservationId로 먼저 묶고 각 로그의 Tempo 링크를 연다.

```logql
{compose_project="rental-car", service_name=~"reservation-service|payment-service"}
  | json
  | __error__=""
  | reservationId="실제-예약-UUID"
```

원본 JSON의 reservationId는 검색할 때 읽는 필드이며 Loki 수집 라벨에 넣지 않는다. JSON으로 해석하지 못한 줄은 __error__ 조건으로 제외한다. 특정 예약을 해석하지 못한 메시지 형식 오류는 service_name 라벨과 JSON의 level 필드로도 찾아야 한다. 다음 검색은 예약 ID 유무와 관계없이 앱의 ERROR 로그를 보여 준다.

```logql
{compose_project="rental-car"}
  | json
  | __error__=""
  | level="ERROR"
```

Loki는 로그를 loki-data에 저장하고 7일이 지난 로그를 주기적인 삭제 대상으로 삼는다. Collector는 읽은 위치와 Loki 전송 대기 로그를 otel-collector-data에 보관한다. 앱은 로그를 application-logs에 쓰고 10MB·날짜 기준으로 순환하며 최대 7일·200MB의 순환 파일 보관 한도를 사용한다. 이 파일 수집 구성은 Docker 실행 기준이며 재전송 과정에서 로그가 중복될 수 있다.

## 로컬 JDK 실행과 종료

Java 25와 Gradle을 준비하고 앱을 호스트에서 실행할 수도 있다. 기존 Compose 앱을 중지한 뒤 DB·Kafka·관측 도구를 시작한다.

```sh
docker compose stop web-service reservation-service payment-service
docker compose up -d --wait postgres payment-postgres redis kafka otel-collector prometheus tempo loki grafana
gradle clean bootJar
```

각 앱의 VM 옵션은 -Duser.timezone=Asia/Seoul로 맞춘다. 앱 기본값은 비동기 모드, Kafka localhost:9092, 예약 DB localhost:5432, 결제 DB localhost:5433, Collector localhost:4318을 사용한다. 각 명령을 다른 터미널에서 실행한다.

```sh
java -Duser.timezone=Asia/Seoul -jar payment-service/build/libs/payment-service.jar
```

```sh
java -Duser.timezone=Asia/Seoul -jar reservation-service/build/libs/reservation-service.jar
```

```sh
java -Duser.timezone=Asia/Seoul -jar web-service/build/libs/web-service.jar
```

호스트 앱의 캐시 기본 Redis 주소는 localhost:6379다. 호스트 앱을 대상으로 k6 컨테이너를 실행할 때는 --no-deps와 -e BASE_URL=http://host.docker.internal:8081을 사용한다. Docker Desktop 기준 주소이며 Linux Engine은 호스트 연결 설정이 필요하다.

호스트에서 sync 비교 모드를 실행하려면 Payment와 Reservation 두 실행 설정 모두에 PAYMENT_MODE=sync를 지정한다.

Collector의 prometheus 수신기는 기본적으로 Compose 서비스 이름을 조회한다. 호스트 앱의 메트릭을 수집하려면 infra/otel-collector/collector.yaml의 세 대상을 host.docker.internal:8080, host.docker.internal:8081, host.docker.internal:8082로 바꾸고 otel-collector를 재시작한다. Docker Desktop 기준이며 Linux Docker Engine에서는 otel-collector의 extra_hosts에 host.docker.internal:host-gateway 매핑도 추가한다. Docker 실행으로 돌아갈 때는 Collector의 세 대상을 원래대로 되돌린다. 호스트 추적도 localhost:4318의 Collector를 사용한다. 호스트 로그는 기본 ./logs에 남고 Docker 공유 볼륨을 읽는 Collector가 자동 수집하지 않는다.

종료하면 DB·Kafka·관측 데이터 볼륨은 유지한다. 로컬 JDK 앱은 각 터미널에서 Ctrl+C로 종료한다.

```sh
docker compose down
```


## 패키지 배치

| 위치 | 역할 |
| --- | --- |
| application/service | 선점·결제·취소·인수·반납 처리 순서, Payment의 승인·환불 흐름 |
| application/transaction | 검색 캐시 미스의 읽기와 예약 상태 변경 DB 트랜잭션 |
| application/event | 정상 커밋 후 검색 무효화에 사용할 지점 ID 알림 |
| application/dto | 기능별 요청·응답·이벤트와 아웃박스 스냅샷, 클래스마다 별도 파일 |
| application/port | 외부 결제 호출과 메시지 보관 계약 |
| domain/entity, domain/vo, domain/enums | 애그리거트·엔티티, 값 객체, 상태 |
| domain/repository, domain/exception | 비즈니스 저장소 계약과 비즈니스 규칙 예외 |
| infrastructure/repository/jpa, adapter | JPA 저장소와 도메인 저장소 연결 |
| infrastructure/messaging/producer, consumer, support | 이벤트 보관 구현, Kafka 소비, 안정적인 이벤트 ID 생성 |
| infrastructure/outbox/entity, transaction | 기술적인 메시지 보관 엔티티와 임대·완료 DB 처리 |
| infrastructure/scheduler | 아웃박스 전송, 선점 만료, sync HTTP 재확인, 대여 현황 집계 |
| infrastructure/dto/rental | 단일 DB 조회의 관측용 대여 집계 결과 |
| infrastructure/cache/handler, listener, resolver | Spring Cache 오류 처리·커밋 후 지점별 무효화·지점 영역 선택 |
| infrastructure/tracing, config | 추적 컨텍스트 저장과 앱 설정 |
| infrastructure/client, simulator | sync HTTP 호출과 모의 승인 지연 |
| presentation/controller, exception | API 요청 처리와 HTTP 오류 변환 |
| Web의 controller, client, dto | 화면·API 호출·기능별 DTO |

요청·응답 DTO를 서비스나 컨트롤러의 내부 클래스로 선언하지 않는다. 기술적인 아웃박스 엔티티를 비즈니스 애그리거트와 섞지 않는다.

## 프로젝트 구조

```text
rental-car/
├── .dockerignore
├── .gitignore
├── Dockerfile
├── README.md
├── build.gradle
├── compose.yaml
├── infra
│   ├── grafana
│   │   ├── dashboards
│   │   │   └── rental-payment.json
│   │   └── provisioning
│   │       ├── dashboards
│   │       │   └── dashboards.yaml
│   │       └── datasources
│   │           └── datasources.yaml
│   ├── loki
│   │   └── loki.yaml
│   ├── otel-collector
│   │   └── collector.yaml
│   ├── prometheus
│   │   └── prometheus.yaml
│   ├── redis
│   │   └── redis.conf
│   └── tempo
│       └── tempo.yaml
├── payment-service
│   ├── build.gradle
│   └── src
│       └── main
│           ├── java
│           │   └── com
│           │       └── example
│           │           └── rental
│           │               └── payment
│           │                   ├── PaymentApplication.java
│           │                   ├── application
│           │                   │   ├── dto
│           │                   │   │   ├── PaymentRequest.java
│           │                   │   │   ├── PaymentResponse.java
│           │                   │   │   ├── messaging
│           │                   │   │   │   ├── OutboxBatch.java
│           │                   │   │   │   ├── OutboxDelivery.java
│           │                   │   │   │   ├── PaymentCompleted.java
│           │                   │   │   │   ├── PaymentRequested.java
│           │                   │   │   │   ├── RefundCompleted.java
│           │                   │   │   │   └── RefundRequested.java
│           │                   │   │   └── refund
│           │                   │   │       └── RefundResponse.java
│           │                   │   ├── port
│           │                   │   │   ├── ApprovalGateway.java
│           │                   │   │   ├── PaymentResultPublisher.java
│           │                   │   │   └── RefundResultPublisher.java
│           │                   │   ├── service
│           │                   │   │   ├── PaymentService.java
│           │                   │   │   └── RefundService.java
│           │                   │   └── transaction
│           │                   │       ├── PaymentTransactions.java
│           │                   │       └── RefundTransactions.java
│           │                   ├── domain
│           │                   │   ├── entity
│           │                   │   │   ├── Payment.java
│           │                   │   │   └── Refund.java
│           │                   │   ├── enums
│           │                   │   │   ├── PaymentStatus.java
│           │                   │   │   └── RefundStatus.java
│           │                   │   ├── exception
│           │                   │   │   └── PaymentConflictException.java
│           │                   │   └── repository
│           │                   │       ├── PaymentRepository.java
│           │                   │       └── RefundRepository.java
│           │                   ├── infrastructure
│           │                   │   ├── config
│           │                   │   │   ├── KafkaConfiguration.java
│           │                   │   │   └── PaymentConfiguration.java
│           │                   │   ├── messaging
│           │                   │   │   ├── consumer
│           │                   │   │   │   ├── PaymentRequestListener.java
│           │                   │   │   │   └── RefundRequestListener.java
│           │                   │   │   ├── producer
│           │                   │   │   │   ├── OutboxPaymentResultPublisher.java
│           │                   │   │   │   └── OutboxRefundResultPublisher.java
│           │                   │   │   └── support
│           │                   │   │       ├── PaymentEventIds.java
│           │                   │   │       └── RefundEventIds.java
│           │                   │   ├── outbox
│           │                   │   │   ├── entity
│           │                   │   │   │   └── OutboxMessage.java
│           │                   │   │   └── transaction
│           │                   │   │       └── OutboxTransactions.java
│           │                   │   ├── repository
│           │                   │   │   ├── adapter
│           │                   │   │   │   ├── PaymentRepositoryAdapter.java
│           │                   │   │   │   └── RefundRepositoryAdapter.java
│           │                   │   │   └── jpa
│           │                   │   │       ├── JpaOutboxRepository.java
│           │                   │   │       ├── JpaPaymentRepository.java
│           │                   │   │       └── JpaRefundRepository.java
│           │                   │   ├── scheduler
│           │                   │   │   └── OutboxRelay.java
│           │                   │   ├── simulator
│           │                   │   │   └── MockApprovalGateway.java
│           │                   │   └── tracing
│           │                   │       └── TraceCarrier.java
│           │                   └── presentation
│           │                       ├── controller
│           │                       │   └── PaymentController.java
│           │                       └── exception
│           │                           └── ApiExceptionHandler.java
│           └── resources
│               ├── application.yaml
│               └── db
│                   └── migration
│                       ├── V1__create_payment.sql
│                       ├── V2__create_outbox.sql
│                       └── V3__create_refund.sql
├── reservation-service
│   ├── build.gradle
│   └── src
│       └── main
│           ├── java
│           │   └── com
│           │       └── example
│           │           └── rental
│           │               └── reservation
│           │                   ├── ReservationApplication.java
│           │                   ├── application
│           │                   │   ├── dto
│           │                   │   │   ├── messaging
│           │                   │   │   │   ├── OutboxBatch.java
│           │                   │   │   │   ├── OutboxDelivery.java
│           │                   │   │   │   ├── PaymentCompleted.java
│           │                   │   │   │   ├── PaymentRequested.java
│           │                   │   │   │   ├── RefundCompleted.java
│           │                   │   │   │   └── RefundRequested.java
│           │                   │   │   ├── payment
│           │                   │   │   │   ├── CheckoutCompletion.java
│           │                   │   │   │   ├── PaymentCommand.java
│           │                   │   │   │   └── PaymentResult.java
│           │                   │   │   ├── refund
│           │                   │   │   │   └── RefundCommand.java
│           │                   │   │   ├── reservation
│           │                   │   │   │   ├── HoldRequest.java
│           │                   │   │   │   ├── HoldResult.java
│           │                   │   │   │   └── ReservationResponse.java
│           │                   │   │   └── vehicle
│           │                   │   │       ├── BranchResponse.java
│           │                   │   │       ├── SearchResponse.java
│           │                   │   │       └── VehicleResponse.java
│           │                   │   ├── event
│           │                   │   │   └── VehicleSearchChanged.java
│           │                   │   ├── exception
│           │                   │   │   ├── BranchNotFoundException.java
│           │                   │   │   ├── PaymentUnavailableException.java
│           │                   │   │   ├── ReservationNotFoundException.java
│           │                   │   │   └── VehicleNotFoundException.java
│           │                   │   ├── port
│           │                   │   │   ├── PaymentGateway.java
│           │                   │   │   ├── PaymentRequestPublisher.java
│           │                   │   │   └── RefundRequestPublisher.java
│           │                   │   ├── service
│           │                   │   │   ├── CancellationService.java
│           │                   │   │   ├── CheckoutService.java
│           │                   │   │   ├── RentalService.java
│           │                   │   │   ├── ReservationExpiryService.java
│           │                   │   │   ├── ReservationService.java
│           │                   │   │   └── VehicleSearchService.java
│           │                   │   └── transaction
│           │                   │       ├── CancellationTransactions.java
│           │                   │       ├── CheckoutTransactions.java
│           │                   │       ├── RentalTransactions.java
│           │                   │       ├── ReservationTransactions.java
│           │                   │       └── VehicleSearchTransactions.java
│           │                   ├── domain
│           │                   │   ├── entity
│           │                   │   │   ├── Branch.java
│           │                   │   │   ├── Reservation.java
│           │                   │   │   └── Vehicle.java
│           │                   │   ├── enums
│           │                   │   │   ├── PaymentOutcome.java
│           │                   │   │   ├── RefundStatus.java
│           │                   │   │   ├── ReservationStatus.java
│           │                   │   │   └── VehicleStatus.java
│           │                   │   ├── exception
│           │                   │   │   └── ReservationConflictException.java
│           │                   │   ├── repository
│           │                   │   │   ├── BranchRepository.java
│           │                   │   │   ├── ReservationRepository.java
│           │                   │   │   └── VehicleRepository.java
│           │                   │   └── vo
│           │                   │       ├── BranchId.java
│           │                   │       └── RentalPeriod.java
│           │                   ├── infrastructure
│           │                   │   ├── cache
│           │                   │   │   ├── handler
│           │                   │   │   │   └── VehicleSearchCacheErrorHandler.java
│           │                   │   │   ├── listener
│           │                   │   │   │   └── VehicleSearchInvalidationListener.java
│           │                   │   │   └── resolver
│           │                   │   │       └── VehicleSearchCacheResolver.java
│           │                   │   ├── client
│           │                   │   │   └── PaymentClient.java
│           │                   │   ├── config
│           │                   │   │   ├── KafkaConfiguration.java
│           │                   │   │   ├── ReservationConfiguration.java
│           │                   │   │   └── VehicleSearchCacheConfiguration.java
│           │                   │   ├── dto
│           │                   │   │   └── rental
│           │                   │   │       └── RentalCounts.java
│           │                   │   ├── messaging
│           │                   │   │   ├── consumer
│           │                   │   │   │   ├── PaymentResultListener.java
│           │                   │   │   │   └── RefundResultListener.java
│           │                   │   │   ├── producer
│           │                   │   │   │   ├── OutboxPaymentRequestPublisher.java
│           │                   │   │   │   └── OutboxRefundRequestPublisher.java
│           │                   │   │   └── support
│           │                   │   │       ├── PaymentEventIds.java
│           │                   │   │       └── RefundEventIds.java
│           │                   │   ├── outbox
│           │                   │   │   ├── entity
│           │                   │   │   │   └── OutboxMessage.java
│           │                   │   │   └── transaction
│           │                   │   │       └── OutboxTransactions.java
│           │                   │   ├── repository
│           │                   │   │   ├── adapter
│           │                   │   │   │   ├── BranchRepositoryAdapter.java
│           │                   │   │   │   ├── ReservationRepositoryAdapter.java
│           │                   │   │   │   └── VehicleRepositoryAdapter.java
│           │                   │   │   └── jpa
│           │                   │   │       ├── JpaBranchRepository.java
│           │                   │   │       ├── JpaOutboxRepository.java
│           │                   │   │       ├── JpaReservationRepository.java
│           │                   │   │       └── JpaVehicleRepository.java
│           │                   │   ├── scheduler
│           │                   │   │   ├── OutboxRelay.java
│           │                   │   │   ├── PaymentRecoveryJob.java
│           │                   │   │   ├── RentalMetricsScheduler.java
│           │                   │   │   └── ReservationExpiryJob.java
│           │                   │   └── tracing
│           │                   │       └── TraceCarrier.java
│           │                   └── presentation
│           │                       ├── controller
│           │                       │   ├── CancellationController.java
│           │                       │   ├── CheckoutController.java
│           │                       │   ├── RentalController.java
│           │                       │   ├── ReservationController.java
│           │                       │   └── VehicleSearchController.java
│           │                       └── exception
│           │                           └── ApiExceptionHandler.java
│           └── resources
│               ├── application.yaml
│               └── db
│                   └── migration
│                       ├── V1__create_catalog.sql
│                       ├── V2__seed_catalog.sql
│                       ├── V3__create_reservation.sql
│                       ├── V4__add_payment_state.sql
│                       ├── V5__create_outbox.sql
│                       ├── V6__add_cancellation.sql
│                       └── V7__add_rental_lifecycle.sql
├── scripts
│   ├── async-payment-latency.js
│   ├── cancellation-race.js
│   ├── payment-latency.js
│   ├── rental-lifecycle.js
│   ├── reservation-race.js
│   ├── search-cache-consistency.js
│   ├── search-cache-load.js
│   └── search-fixture.sql
├── settings.gradle
└── web-service
    ├── build.gradle
    └── src
        └── main
            ├── java
            │   └── com
            │       └── example
            │           └── rental
            │               └── web
            │                   ├── WebApplication.java
            │                   ├── client
            │                   │   └── ReservationClient.java
            │                   ├── config
            │                   │   └── WebConfiguration.java
            │                   ├── controller
            │                   │   ├── CancellationPageController.java
            │                   │   ├── PaymentPageController.java
            │                   │   ├── RentalPageController.java
            │                   │   ├── ReservationPageController.java
            │                   │   └── SearchController.java
            │                   └── dto
            │                       ├── reservation
            │                       │   ├── HoldRequest.java
            │                       │   └── ReservationView.java
            │                       └── search
            │                           ├── BranchView.java
            │                           ├── SearchForm.java
            │                           ├── SearchResult.java
            │                           └── VehicleView.java
            └── resources
                ├── application.yaml
                ├── static
                │   └── search.css
                └── templates
                    ├── reservation-error.html
                    ├── reservation.html
                    └── search.html
```
