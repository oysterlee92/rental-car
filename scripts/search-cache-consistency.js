import http from 'k6/http';
import { check, sleep } from 'k6';

const base = __ENV.BASE_URL || 'http://localhost:8081';
const branchId = Number(__ENV.BRANCH_ID || 901);
const vehicleId = Number(__ENV.VEHICLE_ID || 9010001);
const pickupAt = '2036-01-10T10:00:00';
const returnAt = '2036-01-10T11:00:00';
export const options = {
    scenarios: { consistency: { executor: 'shared-iterations', vus: 1, iterations: 1, maxDuration: '2m' } },
    thresholds: { checks: ['rate==1'], http_req_failed: ['rate==0'] },
};

/** 재전송에도 사용할 요청 UUID를 만든다. */
function key() {
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, token => {
        const n = Math.floor(Math.random() * 16);
        return (token === 'x' ? n : (n & 3) | 8).toString(16);
    });
}

/** @param start 인수 시각 @param end 반납 시각 @return 검색 응답 */
function search(start = pickupAt, end = returnAt) {
    return http.get(base + '/api/vehicles?branchId=' + branchId
        + '&pickupAt=' + encodeURIComponent(start) + '&returnAt=' + encodeURIComponent(end), {
        tags: { name: 'GET /api/vehicles' },
    });
}

/** 지점 901의 변경으로 지점 900 캐시가 삭제되지 않는지 확인할 검색이다. */
function otherBranch() {
    return http.get(base + '/api/vehicles?branchId=900&pickupAt=' + encodeURIComponent(pickupAt)
        + '&returnAt=' + encodeURIComponent(returnAt), { tags: { name: 'GET /api/vehicles' } });
}

/** @param response 지점 900 검색 응답 @return 검색 전용 차량 집합 일치 여부 */
function otherMatches(response) {
    if (response.status !== 200) return false;
    const result = response.json();
    return result.branchId === 900 && result.pickupAt.startsWith(pickupAt)
        && result.returnAt.startsWith(returnAt) && result.vehicles.length === 500
        && result.vehicles.every((vehicle, index) => vehicle.id === 9000001 + index);
}

/** @param name 메트릭 이름 @return 누적 COUNT */
function count(name) {
    const response = http.get(base + '/actuator/metrics/' + name, {
        tags: { name: 'GET /actuator/metrics/:name' },
    });
    if (response.status !== 200) throw new Error('메트릭을 확인해 주세요. 이름=' + name);
    return response.json('measurements').find(m => m.statistic === 'COUNT').value;
}

/** @param response 검색 응답 @param size 기대 차량 수 @return 결과 일치 여부 */
function matches(response, size) {
    return response.status === 200 && response.json('vehicles').length === size
        && (size === 0 || response.json('vehicles')[0].id === vehicleId);
}

/** 빈 결과도 캐시하고 DB 상태 변경과 충돌 롤백을 구분하는지 검증한다. */
export default function () {
    if (branchId !== 901 || vehicleId !== 9010001) {
        throw new Error('정합성 테스트 지점 901과 차량 9010001을 지정해 주세요.');
    }
    // 앞 실행의 결과가 만료된 뒤 채워야 초기 적중 검사 중 만료되는 상황을 줄일 수 있다.
    sleep(6);
    if (!check(search(), { '초기 검색 차량 한 대': r => matches(r, 1) })) return;
    const beforeHit = count('vehicle.search.db');
    check(search(), { '캐시 응답 일치': r => matches(r, 1) });
    check(count('vehicle.search.db'), { '적중 시 DB 검색 생략': value => value === beforeHit });
    const requestKey = key();
    const body = JSON.stringify({ branchId, vehicleId, pickupAt, returnAt });
    const params = { headers: { 'Content-Type': 'application/json', 'Idempotency-Key': requestKey },
        tags: { name: 'POST /api/reservations' } };
    // 다른 지점의 캐시를 채운 직후 변경을 실행해 TTL 만료와 구분한다.
    if (!check(otherBranch(), { '다른 지점 캐시 준비': otherMatches })) return;
    const beforeOtherHold = count('vehicle.search.db');
    const held = http.post(base + '/api/reservations', body, params);
    if (!check(held, { '차량 선점': r => r.status === 201 })) return;
    check(otherBranch(), { '선점 후 다른 지점 결과 일치': otherMatches });
    check(count('vehicle.search.db'), { '선점 후 다른 지점 캐시 보존': value => value === beforeOtherHold });
    const id = held.json('id');
    console.log('캐시 정합성 검사 예약을 생성했습니다. 예약 ID=' + id);
    check(search(), { '선점 후 검색에서 제외': r => matches(r, 0) });
    const beforeEmpty = count('vehicle.search.db');
    check(search(), { '빈 결과 적중': r => matches(r, 0) });
    check(count('vehicle.search.db'), { '빈 결과도 DB 검색 생략': value => value === beforeEmpty });
    check(search(returnAt, '2036-01-10T12:00:00'), { '맞붙은 다른 기간 구분': r => matches(r, 1) });
    check(search(), { '충돌 검사 전 빈 결과 확인': r => matches(r, 0) });
    const beforeConflict = count('vehicle.search.db');
    check(http.post(base + '/api/reservations', body, params), {
        '같은 요청 키 재전송': r => r.status === 200 && r.json('id') === id,
    });
    const conflict = http.post(base + '/api/reservations', body, {
        headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key() },
        responseCallback: http.expectedStatuses(409),
        tags: { name: 'POST /api/reservations' },
    });
    check(conflict, { '오래된 검색 결과로 선점해도 중복 배정 거부': r => r.status === 409 });
    check(search(), { '충돌 후 빈 결과 일치': r => matches(r, 0) });
    check(count('vehicle.search.db'), {
        '재전송·롤백 뒤 캐시 재사용': value => value === beforeConflict,
    });
    // 두 지점의 캐시를 새로 채워 취소 검사가 이전 TTL의 끝과 겹치지 않게 한다.
    sleep(6);
    if (!check(search(), { '취소 전 해당 지점 빈 캐시 준비': r => matches(r, 0) })) return;
    if (!check(otherBranch(), { '취소 전 다른 지점 캐시 준비': otherMatches })) return;
    const beforeOtherCancellation = count('vehicle.search.db');
    const cancelled = http.post(base + '/api/reservations/' + id + '/cancellation', null, {
        tags: { name: 'POST /api/reservations/:id/cancellation' },
    });
    check(cancelled, { '선점 취소': r => r.status === 200 && r.json('status') === 'CANCELLED' });
    check(otherBranch(), { '취소 후 다른 지점 결과 일치': otherMatches });
    check(count('vehicle.search.db'), { '취소 후 다른 지점 캐시 보존': value => value === beforeOtherCancellation });
    check(search(), { '취소 후 검색에 복귀': r => matches(r, 1) });
    const beforeExpiry = count('vehicle.search.db');
    // 기본 TTL 5초를 넘긴 뒤에는 새 DB 검색을 수행해야 한다.
    sleep(6);
    check(search(), { 'TTL 후 결과 일치': r => matches(r, 1) });
    check(count('vehicle.search.db'), { 'TTL 후 DB 재조회': value => value > beforeExpiry });
}