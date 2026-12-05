import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
import { Counter, Trend } from 'k6/metrics';

const base = __ENV.BASE_URL || 'http://localhost:8081';
const branchId = Number(__ENV.BRANCH_ID || 900);
const workload = __ENV.WORKLOAD || 'hot';
const label = __ENV.CACHE_LABEL || 'on';
const rate = Number(__ENV.RATE || 30);
const duration = __ENV.DURATION || '60s';
const warmupRounds = Number(__ENV.WARMUP_ROUNDS || 20);
if (branchId !== 900 || !['hot', 'wide', 'mixed'].includes(workload)
    || !['on', 'off', 'outage', 'recovery'].includes(label)
    || !Number.isInteger(rate) || rate < 1 || rate > 1000
    || !/^[1-9][0-9]*(s|m)$/.test(duration)
    || !Number.isInteger(warmupRounds) || warmupRounds < 0 || warmupRounds > 100) {
    throw new Error('검색 부하 테스트 지점 900과 실행 설정을 확인해 주세요.');
}
const latency = new Trend('search_latency', true);
const dbLoads = new Counter('search_db_loads');
const cacheHits = new Counter('search_cache_hits');
const cacheMisses = new Counter('search_cache_misses');
const cacheErrors = new Counter('search_cache_errors');
export const options = {
    scenarios: { search: { executor: 'constant-arrival-rate', rate, timeUnit: '1s', duration,
            preAllocatedVUs: 20, maxVUs: 100 } },
    thresholds: { checks: ['rate==1'], http_req_failed: ['rate==0'], dropped_iterations: ['count==0'] },
    summaryTrendStats: ['avg', 'p(95)', 'p(99)', 'max'],
    systemTags: ['status', 'method', 'name', 'scenario', 'expected_response', 'check'],
    tags: { cache: label, workload },
};

/** 검색 기간을 겹치지 않는 일 단위 슬롯의 문자열로 만든다. */
function period(day) {
    const start = Date.UTC(2035, 0, 1 + day, 10);
    return { pickup: new Date(start).toISOString().slice(0, 19),
        returned: new Date(start + 3600000).toISOString().slice(0, 19) };
}

/** @param index 반복 번호 @return 부하 유형에 맞는 날짜 오프셋 */
function dayFor(index) {
    if (workload === 'wide' || (workload === 'mixed' && index % 5 === 0)) return 1000 + index;
    return index % 4;
}

/** @param day 날짜 오프셋 @param phase 준비·측정 구분 @return 검색 응답 */
function search(day, phase) {
    const range = period(day);
    return http.get(base + '/api/vehicles?branchId=' + branchId
        + '&pickupAt=' + encodeURIComponent(range.pickup)
        + '&returnAt=' + encodeURIComponent(range.returned), {
        tags: { name: 'GET /api/vehicles', phase },
    });
}

/** 결과 건수뿐 아니라 날짜별 차량 집합·정렬·검색 조건을 확인한다. */
function correct(response, day) {
    if (response.status !== 200) return false;
    const result = response.json();
    const range = period(day);
    const reserved = day < 40 && day % 2 === 0;
    const expected = reserved ? 250 : 500;
    return result.branchId === 900 && result.pickupAt.startsWith(range.pickup)
        && result.returnAt.startsWith(range.returned) && result.vehicles.length === expected
        && result.vehicles.every((v, i, all) => v.id >= 9000001 && v.id <= 9000500
            && (!reserved || v.id % 2 !== (day / 2) % 2)
            && (i === 0 || all[i - 1].id < v.id));
}

/** @param name 메트릭 이름 @param tag 선택 태그 @param statistic 읽을 통계 @return 측정값 */
function count(name, tag = '', statistic = 'COUNT') {
    const url = base + '/actuator/metrics/' + name + (tag ? '?tag=' + encodeURIComponent(tag) : '');
    const response = http.get(url, { responseCallback: http.expectedStatuses(200, 404),
        tags: { name: 'GET /actuator/metrics/:name', phase: 'control' } });
    if (response.status === 404 && statistic === 'COUNT') return 0;
    if (response.status !== 200) throw new Error('메트릭 조회에 실패했습니다. 이름=' + name);
    const value = response.json('measurements').find(m => m.statistic === statistic);
    if (!value) throw new Error('메트릭 통계를 확인해 주세요. 이름=' + name);
    return value.value;
}

/** @return 검색 경로 누적 카운터의 현재 값 */
function snapshot() {
    return { requests: count('http.server.requests', 'uri:/api/vehicles'), db: count('vehicle.search.db'),
        hit: count('search.cache.lookup', 'result:hit'), miss: count('search.cache.lookup', 'result:miss'),
        errors: count('search.cache.errors'), started: count('process.start.time', '', 'VALUE') };
}

/** 준비 요청을 제외한 카운터 기준점을 만든다. */
export function setup() {
    for (let round = 0; round < warmupRounds; round++) {
        for (let slot = 0; slot < 4; slot++) {
            const day = workload === 'wide' ? 100 + round * 4 + slot : slot;
            const response = search(day, 'warmup');
            if (!check(response, { '준비 검색 결과': r => correct(r, day) })) {
                throw new Error('검색 테스트 데이터를 확인해 주세요.');
            }
        }
    }
    // 준비 요청 종료 후 애플리케이션 카운터를 읽는다.
    return snapshot();
}

/** 동일 도착률에서 검색 API 응답 시간과 결과를 검증한다. */
export default function () {
    const day = dayFor(exec.scenario.iterationInTest);
    const response = search(day, 'measure');
    latency.add(response.timings.duration);
    check(response, { '측정 검색 결과': r => correct(r, day) });
}

/** 카운터 차이를 출력한다. 다른 검색 요청이 없는 독립 실행 환경을 사용한다. */
export function teardown(before) {
    const after = snapshot();
    const delta = {};
    check(after.started, { '측정 중 JVM 재시작 없음': value => value === before.started });
    for (const key of Object.keys(after)) if (key !== 'started') delta[key] = after[key] - before[key];
    check(delta, { '측정 중 앱 카운터 초기화 없음': value => Object.values(value).every(n => n >= 0) });
    const total = delta.requests;
    check(total, { '검색 요청 수 존재': value => value > 0 });
    if (label === 'off') check(delta, {
        '캐시 비활성 경로 확인': value => value.db === total && value.hit === 0 && value.miss === 0 && value.errors === 0,
    });
    if (label === 'on' || label === 'recovery') {
        check(delta, { '캐시 활성 정상 경로 확인': value => value.errors === 0 && value.hit + value.miss === total });
        if (workload !== 'wide') check(delta.hit, { '반복 조건 캐시 적중 확인': value => value > 0 });
    }
    if (label === 'outage') check(delta, {
        '장애 시 DB 조회와 캐시 오류 확인': value => value.db === total && value.hit === 0 && value.errors > 0,
    });
    dbLoads.add(Math.max(0, delta.db));
    cacheHits.add(Math.max(0, delta.hit));
    cacheMisses.add(Math.max(0, delta.miss));
    cacheErrors.add(Math.max(0, delta.errors));
    console.log(JSON.stringify({ cache: label, workload, requests: total,
        hitRatio: total ? delta.hit / total : 0, dbLoadsPerRequest: total ? delta.db / total : 0, delta }));
}