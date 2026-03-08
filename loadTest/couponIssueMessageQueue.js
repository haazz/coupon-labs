import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';

const baseUrl = __ENV.BASE_URL || 'http://localhost:8080';
const requestTimeout = __ENV.REQUEST_TIMEOUT || '60s';

export const options = {
  stages: [
    { duration: '10m', target: 10_000 },
  ],
};

const headers = { 'Content-Type': 'application/json' };

export function setup() {
  const timestamp = Date.now();
  const code = `LOAD-${timestamp}`;
  const startAt = new Date(timestamp - 86_400_000).toISOString().slice(0, 19);
  const endAt = new Date(timestamp + 86_400_000).toISOString().slice(0, 19);
  const response = http.post(
    `${baseUrl}/coupons`,
    JSON.stringify({
      name: 'k6 load test coupon',
      code,
      maxIssuedCount: 200_000_000,
      startAt,
      endAt,
    }),
    { headers, tags: { name: 'create_coupon' } },
  );

  const created = check(response, {
    'test coupon created': (res) => res.status === 201,
  });

  if (!created) {
    throw new Error(`Failed to create test coupon: ${response.status} ${response.body}`);
  }

  return { code, memberIdBase: timestamp * 1000 };
}

export default function (data) {
  const memberId = data.memberIdBase + exec.scenario.iterationInTest + 1;
  const response = http.post(
    `${baseUrl}/coupons/${data.code}/issues`,
    JSON.stringify({ memberId }),
    { headers, tags: { name: 'issue_coupon' }, timeout: requestTimeout },
  );

  check(response, {
    'coupon issue accepted': (res) => res.status === 202,
    'event id returned': (res) => {
      if (res.status !== 202) return false;
      return res.json('eventId') !== undefined;
    },
  });
}
