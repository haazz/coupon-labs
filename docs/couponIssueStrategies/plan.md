# 쿠폰 발급 최대 TPS 부하 테스트 계획

## 1. 목적

비관적 락과 Redis 분산 락의 관측 최대 쿠폰 발급 TPS, 포화 지점, latency와 DB 정합성을 같은 조건에서 비교한다.

- RPS: k6가 초당 전송하는 쿠폰 발급 HTTP 요청 수
- 쿠폰 발급 TPS: DB commit까지 성공한 초당 쿠폰 발급 수

## 2. 공통 조건

- k6 `ramping-arrival-rate` 사용
- 최대 VU: 10,000
- HTTP keep-alive 사용
- 요청 timeout: 10분
- 실행마다 고유한 쿠폰 코드 사용
- 쿠폰 최대 발급 수량: 200,000,000
- 요청마다 고유한 회원 ID 사용
- k6 HTML 대시보드 수집 주기: 1초
- 동일한 서버, JVM, MySQL 설정 사용
- Redis 분산 락 테스트만 Redis 사용
- HTTP `201 Created` 응답을 성공한 쿠폰 발급으로 집계

## 3. Ramp-up 단계

목표 RPS마다 별도 테스트를 실행한다. 각 테스트는 직전 성공 RPS부터 다음 목표 RPS까지 3분 동안 중단 없이 선형으로 증가한다. 별도 유지 구간은 두지 않는다.

| 테스트 | 시작 RPS | 목표 RPS | Ramp-up 시간 |
| --- | ---: | ---: | ---: |
| 1 | 0 | 100 | 3분 |
| 2 | 100 | 1,000 | 3분 |
| 3 | 1,000 | 10,000 | 3분 |
| 4 | 10,000 | 100,000 | 3분 |
| 5 | 100,000 | 1,000,000 | 3분 |

각 목표값은 총 요청 건수가 아니라 초당 요청 수인 RPS다. 이전 테스트가 성공한 경우에만 다음 테스트를 실행한다. 최초 실패 테스트의 결과를 저장한 뒤 후속 테스트는 실행하지 않는다.

k6 시나리오:

```javascript
const startRps = Number(__ENV.START_RPS);
const targetRps = Number(__ENV.TARGET_RPS);

export const options = {
  scenarios: {
    coupon_issue_ramp: {
      executor: 'ramping-arrival-rate',
      startRate: startRps,
      timeUnit: '1s',
      preAllocatedVUs: 1000,
      maxVUs: 10000,
      gracefulStop: '10m',
      stages: [
        { duration: '3m', target: targetRps },
      ],
    },
  },
  thresholds: {
    checks: ['rate==1'],
    http_req_failed: ['rate==0'],
    dropped_iterations: ['count==0'],
  },
};
```

모든 테스트를 통과할 경우 총 Ramp-up 시간은 15분이며 예정 요청 수는 약 109,998,000건이다. 각 테스트의 DB 검증 결과를 저장한 뒤 쿠폰과 발급 데이터를 초기화해 이전 테스트의 데이터 크기가 다음 테스트 latency에 영향을 주지 않게 한다.

예를 들어 두 번째 테스트는 100 RPS에서 시작해 초당 5 RPS씩 증가한다. 400 RPS에는 시작 후 60초에 도달하므로 성공 TPS가 400 부근에서 정체되는지 시계열로 확인할 수 있다.

## 4. 테스트 대상

동일한 Ramp-up 시나리오를 다음 전략에 각각 실행한다.

1. MySQL 비관적 락
2. Redis 분산 락

## 5. 수집 지표

테스트별로 다음 지표를 저장한다.

- 목표 RPS
- 시간에 따른 계산 입력 RPS
- 실제 HTTP 완료 RPS
- 성공한 쿠폰 발급 TPS
- 최대 처리량(max throughput, TPS)
- 포화 시작 RPS
- 최대 TPS 도달 시각과 누적 요청 수
- 총 요청 수와 총 성공 발급 수
- `dropped_iterations`
- HTTP 성공 및 실패 수
- HTTP 실패율과 check 성공률
- 평균 latency
- 최소, 중앙값, 최대 latency
- p90, p95, p99 latency
- iteration duration
- 활성 VU와 최대 VU
- TCP blocked, connecting, sending, waiting, receiving 시간
- 송수신 데이터 크기

쿠폰 발급 TPS는 `201 Created` 응답만 증가시키는 k6 Counter의 초당 rate로 계산한다. 최대 TPS는 순간값이 아니라 10초 이동 구간의 성공 TPS 중 가장 높은 값으로 계산한다. Latency는 `http_req_duration{name:issue_coupon}`을 기준으로 계산한다.

서버에서 다음 지표를 함께 수집한다.

- CPU 사용률
- 메모리 사용량
- JVM heap과 GC
- Tomcat 활성 thread와 connection
- HikariCP 활성 connection
- MySQL connection과 lock wait
- Redis connection과 응답 시간

## 6. 포화 및 성공 기준

- 최대 처리량(max throughput): 전체 실행 중 10초 이동 구간에서 관측된 가장 높은 쿠폰 발급 TPS
- 포화 시작점: 입력 RPS는 증가하지만 성공 TPS가 더 이상 증가하지 않고 latency 또는 활성 VU가 증가하기 시작한 지점

1초 단위 시계열을 10초 이동 구간으로 집계한다. 다음 조건을 3개 연속 구간에서 모두 만족하면 서버가 포화된 것으로 판정한다.

```text
계산 입력 RPS는 계속 증가
성공한 쿠폰 발급 TPS 증가율 < 1%
p95 또는 p99 latency 증가, 또는 활성 VU 증가
```

다음 조건을 모두 만족하고 포화가 관측되지 않은 테스트를 성공으로 판정한다.

```text
HTTP 실패 수 == 0
쿠폰 발급 check 성공률 == 100%
dropped_iterations == 0
활성 VU < maxVUs
부하 발생기 CPU와 네트워크가 포화되지 않음
```

포화가 관측되거나 성공 조건 중 하나라도 만족하지 못하면 해당 테스트를 실패로 판정한다. 서버보다 부하 발생기가 먼저 포화된 경우 결과를 `load-generator-limit`으로 분리하고 서버 최대 TPS로 사용하지 않는다.

## 7. 실행 순서

1. 대상 전략의 애플리케이션을 배포한다.
2. 필요한 MySQL과 Redis 연결 상태를 확인한다.
3. 애플리케이션 health check를 실행한다.
4. 0에서 100 RPS까지 첫 Ramp-up 테스트를 실행한다.
5. 대기 중인 요청이 모두 종료됐는지 확인한다.
6. k6 HTML 대시보드, summary JSON, 로그와 종료 코드를 저장한다.
7. k6 summary의 `setup_data.code`에서 쿠폰 코드를 읽고 실제 DB 데이터를 조회한다.
8. DB 검증 결과와 최대 TPS, 포화 시작점, latency, 오류 및 자원 지표를 저장한다.
9. 포화 및 성공 조건을 판정한다.
10. 실패하면 후속 목표 테스트를 중단한다.
11. 성공하면 DB 데이터를 초기화한다.
12. 직전 목표 RPS에서 다음 목표 RPS까지 새 쿠폰으로 테스트한다.
13. 다음 전략에서도 같은 순서를 반복한다.

## 8. DB 검증

매 테스트 완료 후 다음 값을 저장한다.

- 쿠폰 ID와 코드
- `max_issued_count`
- `issued_count`
- `coupon_issues` 행 수
- 고유 `member_id` 수
- 중복 회원 발급 수
- 발급 상태별 행 수
- HTTP 성공 수
- k6 iteration 수
- k6 종료 코드
- 최대 처리량과 포화 시작 RPS

쿠폰별 집계 SQL:

```sql
SELECT
    c.id AS coupon_id,
    c.code,
    c.max_issued_count,
    c.issued_count,
    COUNT(ci.id) AS coupon_issue_count,
    COUNT(DISTINCT ci.member_id) AS unique_member_count,
    COUNT(ci.id) - COUNT(DISTINCT ci.member_id) AS duplicate_count
FROM coupons c
LEFT JOIN coupon_issues ci ON ci.coupon_id = c.id
WHERE c.code = :couponCode
GROUP BY c.id, c.code, c.max_issued_count, c.issued_count;
```

상태별 집계 SQL:

```sql
SELECT
    ci.status,
    COUNT(*) AS issue_count
FROM coupon_issues ci
JOIN coupons c ON c.id = ci.coupon_id
WHERE c.code = :couponCode
GROUP BY ci.status
ORDER BY ci.status;
```

DB 정합성 조건:

```text
issued_count == coupon_issue_count
coupon_issue_count == unique_member_count
duplicate_count == 0
issued_count <= max_issued_count
```

## 9. 결과 문서

각 실행의 `result.md`에 다음 내용을 명확하게 표기한다.

### 9.1 실행 요약

- 전략과 run ID
- 실행 시작 및 종료 시각
- 최대 처리량(max throughput, TPS)
- 관측 최대 쿠폰 발급 TPS
- 포화 시작 RPS
- 전체 평균 latency
- 전체 p95와 p99 latency
- 총 요청, 성공, 실패 및 dropped iteration 수
- 최종 DB 정합성 결과

### 9.2 테스트별 결과

| Ramp-up | 최대 TPS | 포화 RPS | 평균 latency | p90 | p95 | p99 | 최대 latency | HTTP 실패 | dropped iterations | 최대 VU | 판정 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| 0 → 100 |  |  |  |  |  |  |  |  |  |  |  |
| 100 → 1,000 |  |  |  |  |  |  |  |  |  |  |  |
| 1,000 → 10,000 |  |  |  |  |  |  |  |  |  |  |  |
| 10,000 → 100,000 |  |  |  |  |  |  |  |  |  |  |  |
| 100,000 → 1,000,000 |  |  |  |  |  |  |  |  |  |  |  |

### 9.3 서버 지표

| Ramp-up | CPU | 메모리 | JVM heap | GC pause | Tomcat thread | Hikari active | DB lock wait | Redis latency |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 0 → 100 |  |  |  |  |  |  |  |  |
| 100 → 1,000 |  |  |  |  |  |  |  |  |
| 1,000 → 10,000 |  |  |  |  |  |  |  |  |
| 10,000 → 100,000 |  |  |  |  |  |  |  |  |
| 100,000 → 1,000,000 |  |  |  |  |  |  |  |  |

## 10. 결과 저장

```text
docs/loadTestResult/
  pessimisticLock/
    result.md
    k6Dashboard.html
    k6Summary.json
  redisLock/
    result.md
    k6Dashboard.html
    k6Summary.json
```

각 시스템 디렉터리에는 가장 최신 실행 결과 하나만 유지한다. 재측정 결과를 검증한 뒤 기존 파일을 새 결과로 교체한다.

각 실행 디렉터리에 다음 파일을 저장한다.

```text
result.md
k6Dashboard.html
k6Summary.json
k6.log
dbResult.json
serverMetrics.json
```

k6 실행 시 HTML 대시보드를 문서 디렉터리로 내보낸다.

```bash
K6_WEB_DASHBOARD=true \
K6_WEB_DASHBOARD_PERIOD=1s \
K6_WEB_DASHBOARD_EXPORT="docs/loadTestResult/{strategy}/k6Dashboard.html" \
START_RPS={start-rps} \
TARGET_RPS={target-rps} \
k6 run --summary-export="docs/loadTestResult/{strategy}/k6Summary.json" \
  loadTest/couponIssueRamp.js
```

`result.md`에서 같은 디렉터리의 `k6Dashboard.html`을 상세 결과 페이지로 연결한다.
