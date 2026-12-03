import http from 'k6/http';
import { check, sleep } from 'k6';

const base = __ENV.BASE_URL || 'http://localhost:8081';
const branchId = Number(__ENV.BRANCH_ID || 1);
const vehicleId = Number(__ENV.VEHICLE_ID || 1);
export const options = {
    scenarios: { lifecycle: { executor: 'shared-iterations', vus: 1, iterations: 1, maxDuration: '6m' } },
    thresholds: { checks: ['rate==1'], http_req_failed: ['rate==0'] },
};

/** 테스트 시각을 한국 시각의 오프셋 없는 API 문자열로 만든다. */
function localTime(epochMillis) {
    return new Date(epochMillis + 9 * 3600000).toISOString().slice(0, 19);
}

/** 같은 선점 요청의 중복을 구분할 UUID를 만든다. */
function key() {
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, token => {
        const n = Math.floor(Math.random() * 16);
        return (token === 'x' ? n : (n & 3) | 8).toString(16);
    });
}

/** @param start 인수 예정 시각 @param end 반납 예정 시각 @return 선점 응답 */
function hold(start, end) {
    return http.post(base + '/api/reservations', JSON.stringify({
        branchId, vehicleId, pickupAt: localTime(start), returnAt: localTime(end),
    }), {
        headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key() },
        tags: { name: 'POST /api/reservations' },
    });
}

/** @param id 예약 ID @param operation 처리 경로 @param status 기대 응답 @return API 응답 */
function post(id, operation, status = 200) {
    return http.post(base + '/api/reservations/' + id + '/' + operation, null, {
        responseCallback: http.expectedStatuses(status),
        tags: { name: 'POST /api/reservations/:id/' + operation },
    });
}

/** @param id 예약 ID @return 상세 응답 */
function find(id) {
    return http.get(base + '/api/reservations/' + id, {
        tags: { name: 'GET /api/reservations/:id' },
    });
}

/** @param epochMillis 기다릴 시각 */
function waitUntil(epochMillis) {
    while (true) {
        const remaining = epochMillis - Date.now();
        if (remaining <= 0) return;
        sleep(Math.min(0.5, remaining / 1000));
    }
}

/** @param id 예약 ID @param deadline 확인 제한 시각 @return 승인 확인 성공 여부 */
function confirm(id, deadline) {
    const submitted = http.post(base + '/api/reservations/' + id + '/payment', null, {
        tags: { name: 'POST /api/reservations/:id/payment' },
    });
    if (!check(submitted, { '결제 접수': r => r.status === 200 || r.status === 202 })) return false;
    while (Date.now() < deadline) {
        const current = find(id);
        if (!check(current, { '상세 조회': r => r.status === 200 })) return false;
        if (current.json('status') === 'CONFIRMED') return true;
        if (current.json('status') === 'PAYMENT_FAILED') break;
        sleep(0.5);
    }
    check(false, { '제한 시간 내 승인': value => value });
    console.error('승인 여부와 모의 결제 설정을 확인해 주세요. 예약 ID=' + id);
    return false;
}

/** 같은 예약의 동시 재요청에서 최초 실제 시각이 바뀌지 않는지 확인한다. */
function duplicate(
    id,
    operation,
    state,
    timeField
) {
    const url = base + '/api/reservations/' + id + '/' + operation;
    const params = { tags: { name: 'POST /api/reservations/:id/' + operation } };
    const replies = http.batch([
        { method: 'POST', url, params },
        { method: 'POST', url, params },
        { method: 'POST', url, params },
    ]);
    let first;
    let ok = true;
    for (const reply of replies) {
        if (!check(reply, { '동시 요청 성공': r => r.status === 200 })) { ok = false; continue; }
        const value = reply.json(timeField);
        first = first || value;
        ok = check(reply, { '상태와 최초 시각 일치': r => r.json('status') === state
                && value != null && value === first }) && ok;
    }
    return ok;
}

/** 실제 시각을 기다려 지연 반납과 다음 예약의 인수 차단·해제를 검증한다. */
export default function () {
    // API의 예정 시각 정밀도에 맞추고, 두 예약의 경계는 정확히 맞붙인다.
    const now = Math.floor(Date.now() / 1000) * 1000;
    const aPickup = now + 45000;
    const aReturn = now + 65000;
    const bReturn = now + 180000;
    const a = hold(aPickup, aReturn);
    const b = hold(aReturn, bReturn);
    if (!check(a, { '예약 A 생성': r => r.status === 201 })
        || !check(b, { '예약 B 생성': r => r.status === 201 })) return;
    const aid = a.json('id');
    const bid = b.json('id');
    console.log('검증 예약을 생성했습니다. 예약 A=' + aid + ', 예약 B=' + bid);
    // 45초 안에 두 예약을 승인해야 조기 인수 거부까지 검증할 수 있다.
    if (!confirm(aid, aPickup - 2000) || !confirm(bid, aPickup - 1000)) return;
    if (!check(Date.now(), { '조기 인수 검사 시간 확보': value => value < aPickup })) return;
    check(post(aid, 'pickup', 409), { '예정 시각 전 인수 거부': r => r.status === 409 });
    check(post(aid, 'return', 409), { '인수 전 반납 거부': r => r.status === 409 });
    waitUntil(aPickup);
    if (!duplicate(
        aid,
        'pickup',
        'RENTED',
        'pickedUpAt'
    )) return;
    check(post(aid, 'cancellation', 409), { '대여 후 취소 거부': r => r.status === 409 });

    // 앞 예약의 예정 시각이 끝나도 실제 반납 전까지 다음 차량 인도를 막아야 한다.
    waitUntil(aReturn + 1000);
    const blocked = post(bid, 'pickup', 409);
    check(blocked, { '미반납 차량의 다음 인수 거부': r => r.status === 409 });
    const freeStart = bReturn + 60000;
    const freeEnd = freeStart + 60000;
    const query = base + '/api/vehicles?branchId=' + branchId
        + '&pickupAt=' + encodeURIComponent(localTime(freeStart))
        + '&returnAt=' + encodeURIComponent(localTime(freeEnd));
    const hidden = http.get(query, { tags: { name: 'GET /api/vehicles' } });
    check(hidden, { '지연 반납 차량 검색 제외': r => r.status === 200
            && !r.json('vehicles').some(v => v.id === vehicleId) });
    // 선점 실패가 의도된 검사이므로 이 요청만 기대 응답을 409로 설정한다.
    const deniedHold = http.post(base + '/api/reservations', JSON.stringify({
        branchId, vehicleId, pickupAt: localTime(freeStart), returnAt: localTime(freeEnd),
    }), {
        headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key() },
        responseCallback: http.expectedStatuses(409),
        tags: { name: 'POST /api/reservations' },
    });
    check(deniedHold, { '지연 반납 차량 새 선점 거부': r => r.status === 409 });

    if (!duplicate(
        aid,
        'return',
        'RETURNED',
        'returnedAt'
    )) return;
    if (!duplicate(
        bid,
        'pickup',
        'RENTED',
        'pickedUpAt'
    )) return;
    if (!duplicate(
        bid,
        'return',
        'RETURNED',
        'returnedAt'
    )) return;
    check(post(aid, 'pickup'), { '반납 후 인수 재요청은 되돌리지 않음': r => r.status === 200
            && r.json('status') === 'RETURNED' });
    check(post(bid, 'payment'), { '반납 후 결제 재요청은 되돌리지 않음': r => r.status === 200
            && r.json('status') === 'RETURNED' });
    check(post(bid, 'cancellation', 409), { '반납 후 취소 거부': r => r.status === 409 });
    const available = http.get(query, { tags: { name: 'GET /api/vehicles' } });
    check(available, { '반납 후 빈 기간 검색 복구': r => r.status === 200
            && r.json('vehicles').some(v => v.id === vehicleId) });
}