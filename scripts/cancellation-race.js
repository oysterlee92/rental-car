import http from 'k6/http';
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import { Trend } from 'k6/metrics';

// 취소 API 응답과 최종 환불 상태 확인까지 걸린 시간을 분리한다.
const accepted = new Trend('cancellation_submit', true);
const terminal = new Trend('cancellation_terminal_wait', true);
const base = __ENV.BASE_URL || 'http://localhost:8081';
const runId = Number(__ENV.RUN_ID || 0);
const iterations = Number(__ENV.ITERATIONS || 12);
const waitSeconds = Number(__ENV.REFUND_WAIT_SECONDS || 120);
if (!Number.isInteger(runId) || runId < 0 || !Number.isInteger(iterations)
    || iterations < 1 || iterations > 1000 || !Number.isFinite(waitSeconds) || waitSeconds <= 0) {
    throw new Error('RUN_ID, ITERATIONS, REFUND_WAIT_SECONDS를 확인해 주세요.');
}
export const options = {
    scenarios: { cancellation: { executor: 'shared-iterations', vus: 3, iterations, maxDuration: '15m' } },
    thresholds: { checks: ['rate==1'], http_req_failed: ['rate==0'] },
    summaryTrendStats: ['avg', 'min', 'max', 'p(95)', 'p(99)'],
};

/** 재시도에도 같은 요청을 구분할 수 있는 UUID를 만든다. */
function key() {
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, token => {
        const n = Math.floor(Math.random() * 16);
        return (token === 'x' ? n : (n & 3) | 8).toString(16);
    });
}

/** @param body 예약 조건 @return 선점 응답 */
function hold(body) {
    return http.post(base + '/api/reservations', body, {
        headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key() },
        tags: { name: 'POST /api/reservations' },
    });
}

/** @param id 예약 ID @return 상세 응답 */
function find(id) {
    return http.get(base + '/api/reservations/' + id, {
        tags: { name: 'GET /api/reservations/:id' },
    });
}

/** @param id 예약 ID @return 취소 응답 */
function cancel(id) {
    return http.post(base + '/api/reservations/' + id + '/cancellation', null, {
        tags: { name: 'POST /api/reservations/:id/cancellation' },
    });
}

/** 취소와 결제의 도착 순서를 바꾸며 차량 해제와 중복 처리를 확인한다. */
export default function () {
    const index = exec.scenario.iterationInTest;
    // Date.UTC는 테스트 문자열 생성용이다. API에는 오프셋 없는 시각을 전달한다.
    const start = Date.UTC(2032, 0, 1, 10) + (runId * 1000 + index) * 2 * 86400000;
    const body = JSON.stringify({
        branchId: Number(__ENV.BRANCH_ID || 1),
        vehicleId: Number(__ENV.VEHICLE_ID || 1),
        pickupAt: new Date(start).toISOString().slice(0, 19),
        returnAt: new Date(start + 86400000).toISOString().slice(0, 19),
    });
    const held = hold(body);
    if (!check(held, { '선점 생성': r => r.status === 201 })) return;
    const id = held.json('id');
    const paymentUrl = base + '/api/reservations/' + id + '/payment';
    const mode = index % 3;
    if (mode === 1) {
        http.post(paymentUrl, null, { tags: { name: 'POST /api/reservations/:id/payment' } });
        const until = Date.now() + waitSeconds * 1000;
        let result = find(id);
        while (result.status === 200 && result.json('status') === 'PAYMENT_PENDING' && Date.now() < until) {
            sleep(0.5);
            result = find(id);
        }
        if (!check(result, { '결제 결과 확인': r => r.status === 200
                && ['CONFIRMED', 'PAYMENT_FAILED'].includes(r.json('status')) })) return;
    }
    const started = Date.now();
    let submitted;
    if (mode === 2) {
        // 두 HTTP 요청의 시작 순서를 고정하지 않고 서버에서 경합하게 한다.
        const responses = http.batch([
            { method: 'POST', url: paymentUrl, params: { tags: { name: 'POST /api/reservations/:id/payment' } } },
            { method: 'POST', url: base + '/api/reservations/' + id + '/cancellation',
                params: { tags: { name: 'POST /api/reservations/:id/cancellation' } } },
        ]);
        check(responses[0], { '경합 결제 응답': r => r.status === 200 || r.status === 202 });
        submitted = responses[1];
    } else {
        submitted = cancel(id);
    }
    accepted.add(submitted.timings.duration);
    if (!check(submitted, { '취소 접수': r => r.status === 200 || r.status === 202 })) return;
    let result = find(id);
    const until = Date.now() + waitSeconds * 1000;
    while (result.status === 200 && result.json('refundStatus') === 'PENDING' && Date.now() < until) {
        sleep(0.5);
        result = find(id);
    }
    const done = check(result, {
        '최종 취소·환불 상태': r => r.status === 200 && r.json('status') === 'CANCELLED'
            && ['NONE', 'COMPLETED', 'NOT_REQUIRED'].includes(r.json('refundStatus')),
    });
    if (!done) {
        console.error('취소·환불 상태를 확인해 주세요. 예약 ID=' + id);
        return;
    }
    terminal.add(Date.now() - started);
    const duplicate = cancel(id);
    check(duplicate, { '취소 재요청 결과 일치': r => r.status === 200
            && r.json('refundStatus') === result.json('refundStatus')
            && r.json('cancelledAt') === result.json('cancelledAt') });
    // 취소한 차량·기간이 다시 배정되는지 확인한 뒤 새 선점도 해제한다.
    const replacement = hold(body);
    if (check(replacement, { '취소한 기간 재선점': r => r.status === 201 })) {
        const released = cancel(replacement.json('id'));
        check(released, { '검증용 선점 해제': r => r.status === 200 && r.json('refundStatus') === 'NONE' });
    }
}