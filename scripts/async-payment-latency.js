import http from 'k6/http';
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import { Trend, Counter } from 'k6/metrics';

// 접수 응답과 최종 결과 대기는 서로 다른 지표다.
const submitLatency = new Trend('async_payment_submit', true);
const terminalWait = new Trend('async_payment_terminal_wait', true);
const confirmed = new Counter('confirmed_reservations');
const declined = new Counter('declined_reservations');
const timedOut = new Counter('unfinished_payments');
const vus = Number(__ENV.VUS || 5);
const iterations = Number(__ENV.ITERATIONS || 20);
const runId = Number(__ENV.RUN_ID || 0);
const waitSeconds = Number(__ENV.PAYMENT_WAIT_SECONDS || 120);
if (!Number.isInteger(runId) || runId < 0 || !Number.isInteger(iterations)
    || iterations < 1 || iterations > 1000 || !Number.isInteger(vus) || vus < 1
    || !Number.isFinite(waitSeconds) || waitSeconds <= 0) {
    throw new Error('RUN_ID, ITERATIONS, VUS와 PAYMENT_WAIT_SECONDS 설정을 확인해 주세요.');
}
export const options = {
    scenarios: { checkout: { executor: 'shared-iterations', vus, iterations, maxDuration: '10m' } },
    thresholds: { checks: ['rate==1'], http_req_failed: ['rate==0'] },
    summaryTrendStats: ['avg', 'min', 'max', 'p(95)', 'p(99)'],
};
const base = __ENV.BASE_URL || 'http://localhost:8081';

/** 겹치지 않는 기간을 선점하고 접수·최종 상태를 각각 측정한다. */
export default function () {
    const index = runId * 1000 + exec.scenario.iterationInTest;
    // 동기 비교 스크립트와 다른 날짜 구간을 사용한다. API에는 오프셋 없는 값을 보낸다.
    const start = Date.UTC(2031, 0, 1, 10) + index * 2 * 86400000;
    const body = JSON.stringify({
        branchId: Number(__ENV.BRANCH_ID || 1),
        vehicleId: Number(__ENV.VEHICLE_ID || 1),
        pickupAt: new Date(start).toISOString().slice(0, 19),
        returnAt: new Date(start + 86400000).toISOString().slice(0, 19),
    });
    const key = 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, token => {
        const random = Math.floor(Math.random() * 16);
        return (token === 'x' ? random : (random & 3) | 8).toString(16);
    });
    const held = http.post(base + '/api/reservations', body, {
        headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key },
        tags: { name: 'POST /api/reservations' },
    });
    if (!check(held, { '선점 생성': response => response.status === 201 })) {
        return;
    }
    const id = held.json('id');
    const started = Date.now();
    const submitted = http.post(base + '/api/reservations/' + id + '/payment', null, {
        tags: { name: 'POST /api/reservations/:id/payment' },
    });
    submitLatency.add(submitted.timings.duration);
    if (!check(submitted, { '비동기 결제 접수': response => response.status === 202 })) {
        return;
    }
    // 최종 결과를 기다리지만 이것을 접수 API 응답 시간에 합치지 않는다.
    while (Date.now() - started < waitSeconds * 1000) {
        const current = http.get(base + '/api/reservations/' + id, {
            tags: { name: 'GET /api/reservations/:id' },
        });
        if (!check(current, { '예약 상태 조회': response => response.status === 200 })) {
            return;
        }
        const status = current.json('status');
        if (status === 'CONFIRMED' || status === 'PAYMENT_FAILED') {
            terminalWait.add(Date.now() - started);
            confirmed.add(status === 'CONFIRMED' ? 1 : 0);
            declined.add(status === 'PAYMENT_FAILED' ? 1 : 0);
            check(true, { '제한 시간 내 최종 상태': value => value });
            return;
        }
        sleep(0.5);
    }
    // 미완료를 성공으로 숨기지 않는다. ID로 실제 예약 상태를 확인할 수 있다.
    timedOut.add(1);
    console.error('제한 시간 내 결제 결과를 확인하지 못했습니다. 예약 ID=' + id);
    check(false, { '제한 시간 내 최종 상태': value => value });
}