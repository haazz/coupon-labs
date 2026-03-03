# Redis 재고와 Kafka 기반 비동기 쿠폰 발급 계획

## 1. 목적과 범위

Redis에서 쿠폰 재고와 회원 중복을 판정하고, 선점에 성공한 요청만 Kafka로 전달한다. Consumer는 전달받은 요청을 MySQL에 비동기로 저장한다.

역할은 다음과 같이 분리한다.

- Redis: 남은 재고 관리와 회원별 중복 선점 차단
- Kafka: 선점에 성공한 발급 요청 전달
- MySQL: 최종 쿠폰 발급 이력 저장

다음 조건을 보장하는 것을 목표로 한다.

- Redis 재고는 0보다 작아지지 않는다.
- 최종 발급 수는 쿠폰의 최대 발급 수를 초과하지 않는다.
- 같은 회원에게 같은 쿠폰을 두 번 발급하지 않는다.
- Kafka 메시지가 중복 전달되어도 발급 이력은 한 건만 생성된다.
- 정상적으로 처리가 끝난 테스트에서는 API 수락 수와 DB 발급 수가 일치한다.

이 모듈은 비동기 발급 성능 비교가 목적이므로 다음 운영 기능은 범위에서 제외한다.

- 외부 클라이언트가 제공하는 멱등 키
- 발급 요청 상태 조회
- Redis와 MySQL 불일치 자동 복구
- Redis와 Kafka의 고가용성 및 재해 복구 구성
- 프로세스 강제 종료로 발생한 Redis 선점과 Kafka 메시지의 불일치 복구
- Kafka 발행 결과가 불명확한 요청의 자동 판정과 복구

## 2. 처리 구조

```text
Client
  -> Coupon Issue API
       1. 발급 가능한 쿠폰 확인
       2. Redis에서 회원 중복 확인과 재고 차감
       3. Kafka에 발급 요청 발행
       4. broker ack 확인
  <- 202 Accepted

Kafka Consumer
  -> 발급 요청 수신
  -> MySQL에 발급 이력 저장
  -> DB commit 후 Kafka offset commit
```

`202 Accepted`는 Redis 재고 선점과 Kafka 접수가 완료됐다는 의미다. MySQL 저장 완료나 쿠폰 사용 가능 상태를 의미하지 않는다.

## 3. Redis 선점

쿠폰별로 남은 재고와 선점한 회원 집합을 관리한다.

```text
coupon:{couponId}:stock
coupon:{couponId}:members
```

발급 요청은 Redis 원자 연산으로 다음 조건을 판정한다.

1. 재고가 초기화되어 있는가
2. 해당 회원이 이미 선점했는가
3. 남은 재고가 있는가
4. 선점 가능하면 회원을 기록하고 재고를 1 차감한다

동일한 쿠폰과 회원의 요청이 동시에 들어와도 한 요청만 선점에 성공한다. Kafka에는 선점에 성공한 요청만 발행한다.

Redis 선점과 Kafka 발행은 서로 다른 시스템의 연산이므로 하나의 원자 연산으로 묶지 않는다.

## 4. Kafka 메시지

발급 요청 토픽은 하나를 사용한다.

```text
coupon-issue-requests
```

메시지는 다음 값을 전달한다.

```json
{
  "eventId": "UUID",
  "couponId": 1,
  "memberId": 100,
  "issuedAt": "2026-07-20T12:00:00"
}
```

- `eventId`: 요청 추적과 메시지 식별
- `couponId`, `memberId`: 발급 대상과 중복 저장 방지
- `issuedAt`: Redis 선점 시점의 발급 시각 유지

메시지 key는 `eventId`를 사용한다. 단일 쿠폰 부하 테스트에서 메시지가 여러 파티션으로 분산되어 Consumer가 병렬 처리할 수 있게 한다. 동일 쿠폰 메시지 사이의 처리 순서는 보장하지 않는다.

## 5. Producer 정책

Producer는 다음 조건으로 발행한다.

- broker ack를 확인한 뒤 성공 응답한다.
- `acks=all`을 사용한다.
- idempotent producer를 활성화한다.
- Kafka client의 제한된 재시도를 사용한다.

Kafka 전송 전에 실패한 것이 명확하면 Redis에서 회원 선점과 재고 차감을 보상한다.

전송 이후 timeout이나 네트워크 오류가 발생하면 Kafka가 메시지를 받았는지 확정할 수 없다. 이때 Redis를 보상하면 이미 저장된 메시지가 처리될 때 최대 발급 수를 초과할 수 있으므로 Redis 상태를 유지한다.

## 6. Consumer 정책

Consumer는 Kafka의 at-least-once 전달을 전제로 한다.

- 발급 이력을 하나의 DB 트랜잭션으로 저장한다.
- DB commit 이후 Kafka offset을 commit한다.
- 같은 쿠폰과 회원의 발급 이력은 DB 유니크 제약으로 한 건만 허용한다.
- 이미 저장된 발급 요청이 다시 전달되면 성공한 재처리로 판단하고 offset을 commit한다.
- 쿠폰의 발급 수를 나타내는 동일 row를 갱신하지 않는다.

DB commit 후 offset commit 전에 Consumer가 종료되면 같은 메시지가 다시 전달될 수 있다. 중복 전달은 허용하고 최종 DB 결과만 한 건으로 유지한다.

## 7. 재시도와 실패 처리

| 상황 | 처리 |
| --- | --- |
| 일시적인 DB 오류 | backoff 후 재시도 |
| 이미 저장된 쿠폰과 회원 | 멱등 성공 처리 |
| 역직렬화 실패 | 재시도 없이 DLT 전달 |
| 최대 재시도 초과 | DLT 전달 |
| Consumer 종료 | 미커밋 offset부터 재처리 |

DLT는 `coupon-issue-requests-dlt`를 사용한다. DLT 발행에 성공한 뒤 원본 메시지의 offset을 commit한다.

DLT 이동 시 Redis 재고를 자동 복구하지 않는다. DB 반영 여부가 불명확한 상태에서 재고를 증가시키면 초과 발급될 수 있기 때문이다. 부하 테스트 중 DLT 메시지가 발생하면 해당 실행은 실패로 판정한다.

## 8. 정합성 경계

Redis 선점, Kafka 발행, MySQL 저장은 각각 별도의 트랜잭션 경계를 가진다. Kafka transaction으로 Redis와 MySQL까지 하나의 트랜잭션으로 묶을 수는 없다.

허용하는 불일치 구간은 다음과 같다.

```text
Redis 선점 성공
  -> 프로세스 종료 또는 Kafka 발행 결과 불명확
  -> Redis에는 선점이 남지만 Kafka 메시지는 없을 수 있음
```

이 구간은 성능 비교 단계에서 허용한다. 운영 수준에서 제거해야 한다면 Redis 예약 journal과 relay 또는 DB outbox를 별도로 설계한다.

## 9. API 정책

쿠폰 발급 요청이 Kafka에 접수되면 `202 Accepted`와 `eventId`를 반환한다. 응답에는 아직 생성되지 않은 DB 발급 ID를 포함하지 않는다.

| 상황 | HTTP 상태 |
| --- | --- |
| Kafka 접수 완료 | `202 Accepted` |
| 쿠폰을 발급할 수 없음 | `404 Not Found` |
| 회원 중복 또는 재고 소진 | `409 Conflict` |
| Redis 사용 불가 | `503 Service Unavailable` |
| Kafka 전송 전 실패 | Redis 보상 후 `503 Service Unavailable` |
| Kafka 발행 결과 불명확 | Redis 상태 유지 후 `503 Service Unavailable` |

Kafka 접수 후 클라이언트가 응답을 받지 못하면 같은 회원의 재요청은 Redis에서 중복 요청으로 차단된다. 현재 범위에서는 최초 요청의 최종 DB 저장 결과를 클라이언트가 조회할 수 없다.

## 10. 환경 원칙

Java, Spring Boot, MySQL, Redis, 테스트와 부하 테스트 환경은 기존 프로젝트와 동일하게 유지한다. Kafka 실행 환경과 Kafka 연동에 필요한 의존성만 추가한다.

Kafka 파티션 수와 Consumer 병렬 처리 수는 설정으로 분리하고, 성능 비교 실행에서는 값을 고정하여 결과에 기록한다.

## 11. 구현 순서

1. 기존 Redis 재고 기반 모듈을 기준으로 새 모듈을 구성한다.
2. Kafka 토픽과 발급 요청 메시지 계약을 정의한다.
3. Redis 선점 이후 Kafka에 발행하고 `202`를 반환하도록 변경한다.
4. 중복 메시지를 안전하게 처리하는 Consumer를 구현한다.
5. Consumer 재시도와 DLT를 구성한다.
6. 비동기 처리에 맞게 테스트와 부하 테스트 지표를 변경한다.

## 12. 검증 기준

- 동시 요청에서도 Redis 재고가 최대 발급 수만큼만 차감된다.
- 동일 회원의 여러 요청 중 하나만 Kafka에 전달된다.
- 품절 요청은 Kafka와 DB에 전달되지 않는다.
- 같은 Kafka 메시지를 반복 처리해도 DB 발급 이력은 한 건이다.
- DB commit 후 Consumer가 종료되어도 재처리 결과는 한 건이다.
- Kafka 전송 전 실패를 보상하면 Redis 재고와 회원 집합이 복구된다.
- 정상 종료 후 Consumer lag와 DLT 메시지 수는 0이다.
- 최종 DB 발급 수는 API 수락 수와 같고 최대 발급 수를 초과하지 않는다.
- 쿠폰 row의 발급 수를 갱신하는 UPDATE는 실행되지 않는다.

## 13. 성능 측정

비동기 방식에서는 HTTP 응답 처리량과 실제 쿠폰 발급 처리량을 분리한다.

- API 수락 TPS: Kafka broker ack 후 반환한 `202 Accepted` 수
- DB 발급 TPS: Consumer가 MySQL에 발급 이력을 commit한 수
- Consumer lag: 생산된 메시지와 처리 완료 offset의 차이
- drain 시간: HTTP 부하 종료 후 lag가 0이 될 때까지 걸린 시간

기존 동기 전략의 `201 Created` TPS와 이 모듈의 `202 Accepted` TPS를 같은 의미의 발급 TPS로 직접 비교하지 않는다. 최대 발급 성능은 DB 발급 TPS와 최종 drain 결과를 기준으로 비교하고, API 수락 TPS는 유입 처리 능력으로 별도 기록한다.

이 방식은 API가 DB 저장을 기다리지 않고 Consumer가 발급 이력을 병렬 저장할 수 있다는 장점이 있다. 반면 `202 Accepted`가 DB 저장 완료를 보장하지 않고 Redis 선점과 Kafka 발행 사이에 불일치 가능성이 남는다는 한계가 있다.
