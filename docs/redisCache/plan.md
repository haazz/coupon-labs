# Redis 재고 기반 동기 쿠폰 발급 계획

## 1. 목적과 범위

`conditionalUpdate` 모듈을 기준으로 새로운 `redisCache` 모듈을 만든다. 동일 쿠폰 row의 `issuedCount`를 갱신하지 않고 Redis에서 남은 재고를 원자적으로 차감하여 최대 사용자 동시 접속 상황의 처리 성능을 비교한다.

이 계획의 핵심 역할은 다음과 같다.

- Redis는 발급 가능한 남은 재고와 중복 방지용 회원 집합을 관리한다.
- MySQL은 쿠폰 원본과 최종 `CouponIssue` 발급 이력을 저장한다.
- 발급 가능 여부는 Redis 재고로 판단한다.
- 성공 응답은 `CouponIssue`가 MySQL에 커밋된 뒤 반환한다.
- MySQL의 쿠폰 row에는 `issuedCount`를 저장하거나 갱신하지 않는다.

다음 불변식을 검증한다.

- Redis 재고는 0보다 작아지지 않는다.
- 생성된 `CouponIssue` 수는 `maxIssuedCount`를 초과하지 않는다.
- 같은 회원에게 같은 쿠폰을 두 번 발급하지 않는다.
- DB 트랜잭션이 명확하게 롤백되면 선점한 Redis 재고를 즉시 복구한다.
- `201 Created` 응답 시 MySQL에 `CouponIssue`가 저장되어 있다.

이 모듈은 동시 접속 성능 비교가 목적이므로 다음 운영 기능은 범위에서 제외한다.

- `PENDING`, `CONFIRMED`, `CANCELLED` 예약 상태
- 내부 또는 외부 `requestId`, `reservationId`
- 고립된 예약을 처리하는 reconciliation 스케줄러
- Redis 장애 및 failover 이후 자동 재구축
- 프로세스 강제 종료 또는 DB 커밋 결과 불명확 상황의 요청별 복구
- 메시지 큐와 비동기 발급 API

따라서 Redis 차감 후 프로세스가 종료되거나 DB 결과가 불명확해진 상황까지 정합성을 보장하는 운영 설계는 이 계획에 포함하지 않는다.

## 2. 데이터 모델 변경

### 2.1 Coupon

`Coupon`에는 다음 발급 한도만 유지한다.

```text
maxIssuedCount
```

다음 항목을 제거한다.

- `issuedCount` 필드와 DB 컬럼
- `Coupon.issue()`
- `getIssuedCount()`
- `issuedCount`를 증가시키는 조건부 UPDATE

쿠폰 상태와 발급 기간은 기존과 같이 MySQL의 `Coupon`을 조회하여 검증한다.

### 2.2 CouponIssue

`CouponIssue`는 기존 발급 이력을 유지한다.

```text
id
coupon_id
member_id
status
issued_at
expired_at
```

다음 DB 제약을 최종 방어선으로 유지한다.

```text
UNIQUE (coupon_id, member_id)
```

`requestId`와 `reservationId` 컬럼은 추가하지 않는다. 발급 시 `CouponIssue` 개수를 조회하여 재고를 검증하지도 않는다. 발급 수는 테스트 결과 검증이 필요할 때만 `CouponIssue`를 집계한다.

### 2.3 Repository

`CouponRepository`에는 기존 `findIssuableByCode(code, now)`를 유지하여 다음 조건을 DB에서 검증한다.

- 쿠폰 코드 존재
- `ACTIVE` 상태
- 발급 시작 시각 도달
- 발급 종료 시각 미도달

다음 메서드는 제거한다.

```text
CouponRepository.increaseIssuedCountIfAvailable()
CouponIssueRepository.existsByCouponIdAndMemberId()
```

회원 중복 여부를 DB에서 먼저 조회하지 않는다. Redis에서 빠르게 차단하고, Redis 검증을 통과한 요청의 최종 중복 방지는 DB 유니크 제약에 맡긴다.

## 3. Redis 데이터 구조

쿠폰별로 두 키만 사용한다.

```text
coupon:{couponId}:stock    -> 남은 재고를 저장하는 정수
coupon:{couponId}:members  -> 재고를 선점하거나 발급한 memberId Set
```

`{couponId}` hash tag를 사용하여 같은 쿠폰의 키가 동일한 Redis hash slot에 배치될 수 있게 한다. 현재 프로젝트의 단일 Redis 구성에서도 같은 키 규칙을 사용한다.

요청 상태와 요청별 키는 만들지 않는다. 테스트가 실행되는 동안 재고와 회원 Set에는 TTL을 설정하지 않는다.

## 4. 쿠폰 등록과 재고 초기화

쿠폰 등록 시 MySQL 저장과 Redis 초기화를 동기적으로 수행한다.

```text
CouponService.create()
  1. 쿠폰 코드를 정규화한다.
  2. TransactionalCouponCreator를 호출한다.
       - DB 트랜잭션에서 Coupon을 저장하고 flush하여 couponId를 확보한다.
       - Redis coupon:{couponId}:stock에 maxIssuedCount를 저장한다.
       - Redis 초기화 성공 시 DB 트랜잭션을 커밋한다.
  3. 201 Created를 반환한다.
```

초기화할 때 기존 재고 키가 있으면 덮어쓰지 않는다. 동일 쿠폰에 대한 중복 초기화가 재고를 원래 수량으로 되돌리지 않도록 신규 쿠폰 키에 대해서만 설정한다. 키가 이미 존재하면 초기화 실패로 처리하고 DB INSERT를 롤백한다.

Redis 초기화가 실패하면 `STOCK_SERVICE_UNAVAILABLE`을 발생시키고 DB INSERT를 롤백한다. HTTP 응답은 `503 Service Unavailable`이다.

Redis 초기화는 성공했지만 DB 트랜잭션이 명확하게 롤백되면 트랜잭션 완료 콜백에서 생성한 재고 키를 즉시 삭제한다. 프로세스 강제 종료로 보상 삭제가 실행되지 않는 경우의 고아 키 정리는 운영 범위에서 제외한다.

## 5. 재고 선점 Lua script

발급 요청은 DB에서 발급 가능한 쿠폰을 조회하여 `couponId`를 얻은 뒤 Redis Lua script를 실행한다.

Lua script는 다음 작업을 하나의 원자 연산으로 처리한다.

1. 재고 키가 존재하는지 확인한다.
2. 회원 Set에 `memberId`가 존재하는지 확인한다.
3. 남은 재고가 1 이상인지 확인한다.
4. 회원 Set에 `memberId`를 추가한다.
5. 남은 재고를 1 차감한다.

반환 결과는 다음과 같이 구분한다.

| 결과 | 의미 | API 처리 |
| --- | --- | --- |
| `ACQUIRED` | 회원 등록과 재고 차감 성공 | DB INSERT 진행 |
| `ALREADY_ISSUED` | 회원 Set에 이미 존재 | `409 Conflict` |
| `SOLD_OUT` | 남은 재고가 0 | `409 Conflict` |
| `STOCK_NOT_INITIALIZED` | 재고 키가 없음 | `503 Service Unavailable` |

Lua 실행 또는 Redis 연결 자체가 실패해도 `STOCK_SERVICE_UNAVAILABLE`과 `503 Service Unavailable`을 반환한다. Redis 없이 DB INSERT를 진행하지 않는다.

재고는 이 선점 단계에서 차감한다. DB 성공 후 별도의 확정 작업이나 추가 재고 차감은 수행하지 않는다.

## 6. 동기 DB 저장 흐름

전체 발급 흐름은 다음과 같다.

```text
CouponController
  -> CouponService.issue(code, memberId)
       1. 쿠폰 코드 정규화
       2. DB에서 발급 가능한 Coupon 조회
       3. Redis Lua로 회원 중복 확인과 재고 1 차감
       4. TransactionalCouponIssuer 호출
            - couponId로 Coupon 참조 획득
            - CouponIssue INSERT
            - DB 트랜잭션 커밋
       5. 201 Created 반환
```

`TransactionalCouponIssuer`는 쿠폰 row를 갱신하지 않는다. Redis 재고 선점 이후 `CouponIssue` INSERT와 flush만 수행한다.

DB 저장이 성공하면 Redis에 추가 명령을 보내지 않는다. 선점 단계에서 감소한 재고와 추가된 회원 정보가 최종 상태가 된다.

동일 쿠폰의 성공 요청은 서로 다른 `CouponIssue` row를 INSERT한다. 기존 조건부 UPDATE 방식처럼 모든 요청이 동일한 `Coupon` row의 잠금을 기다리지 않는다. 다만 `coupon_issues`의 PK와 유니크 인덱스 갱신에 따른 DB 쓰기 비용은 남는다.

## 7. DB 실패와 즉시 보상

Redis 재고 선점 이후 DB 트랜잭션이 예외와 함께 명확히 롤백되면 요청 처리 중 즉시 보상 Lua script를 실행한다.

```text
1. coupon:{couponId}:members에서 memberId 제거
2. 실제로 memberId가 제거된 경우에만 재고 1 증가
```

`SREM` 결과가 1일 때만 `INCR`하여 같은 보상 명령이 반복 실행되어도 재고가 여러 번 증가하지 않게 한다.

```text
DB 커밋 성공
  -> Redis 상태 유지
  -> 201 Created

DB 롤백 확인
  -> Redis 회원 제거와 재고 1 복구
  -> 원래 DB 오류 반환
```

`uk_coupon_issue_coupon_member` 유니크 제약 위반은 `ALREADY_ISSUED`로 변환하고 Redis 선점을 보상한 뒤 `409 Conflict`를 반환한다. 다른 DB 오류도 트랜잭션 롤백이 완료된 뒤 Redis 선점을 보상하고 `5xx`를 반환한다.

보상 과정에서 Redis 명령이 실패하면 `STOCK_SERVICE_UNAVAILABLE`과 `503 Service Unavailable`을 반환한다. 이때 발생하는 Redis 불일치의 운영 복구는 이 모듈의 범위에 포함하지 않는다.

## 8. 트랜잭션 경계

Redis 명령을 DB 트랜잭션과 하나로 묶을 수 없으므로 오케스트레이션과 DB 트랜잭션을 분리한다.

```text
CouponService
  - 발급 가능한 쿠폰 DB 조회
  - Redis 재고 선점
  - 트랜잭션 컴포넌트 호출
  - 트랜잭션 예외를 받은 뒤 Redis 보상

TransactionalCouponIssuer
  - CouponIssue INSERT
  - flush
  - DB 커밋 또는 롤백
```

보상은 `TransactionalCouponIssuer`의 예외가 프록시 밖으로 반환되어 DB 롤백이 끝난 뒤 실행한다. DB 트랜잭션 안에서 Redis 보상을 먼저 실행하지 않는다.

쿠폰 등록은 Redis 초기화 실패가 DB INSERT를 롤백시켜야 하므로 별도의 트랜잭션 생성 컴포넌트에서 저장, flush, Redis 초기화를 실행한다.

## 9. API와 오류 정책

기존 API 형식은 유지한다.

```http
POST /coupons
POST /coupons/{code}/issues
```

발급 성공은 MySQL 커밋 이후 기존과 같이 `201 Created`를 반환한다.

| 상황 | 오류 | HTTP 상태 |
| --- | --- | --- |
| 쿠폰 없음, 비활성 또는 발급 기간 아님 | `COUPON_NOT_FOUND` | `404 Not Found` |
| Redis 회원 Set에 이미 존재 | `ALREADY_ISSUED` | `409 Conflict` |
| DB 회원 유니크 제약 위반 | `ALREADY_ISSUED` | `409 Conflict` |
| Redis 재고 소진 | `ISSUE_LIMIT_EXCEEDED` | `409 Conflict` |
| Redis 키 없음 또는 Redis 명령 실패 | `STOCK_SERVICE_UNAVAILABLE` | `503 Service Unavailable` |
| 쿠폰 등록 중 Redis 초기화 실패 | `STOCK_SERVICE_UNAVAILABLE` | `503 Service Unavailable` |
| 그 외 DB 오류 | 기존 서버 오류 | `5xx` |

외부 멱등 키를 사용하지 않는다. 첫 발급은 성공했지만 클라이언트가 응답을 받지 못한 경우, 같은 회원의 재시도에는 기존 성공 응답 대신 `409 ALREADY_ISSUED`를 반환한다.

기존 `LOCK_SERVICE_UNAVAILABLE`은 제거하고 `STOCK_SERVICE_UNAVAILABLE`로 교체한다.

## 10. 구현 단계

### 단계 1. 새 모듈 생성

- `conditionalUpdate`를 기준으로 독립적인 `redisCache` 모듈을 만든다.
- Java, Spring Boot, MySQL, Redis, 테스트 컨테이너 버전은 비교 대상 모듈과 동일하게 유지한다.
- Redis는 기존 Redisson 단일 서버 구성을 사용한다.

### 단계 2. DB 수량 갱신 제거

- `Coupon.issuedCount`, `Coupon.issue()`, `getIssuedCount()`를 제거한다.
- `increaseIssuedCountIfAvailable()` 조건부 UPDATE를 제거한다.
- `existsByCouponIdAndMemberId()` 사전 조회를 제거한다.
- `CouponIssue`의 회원 유니크 제약은 유지한다.
- 새로운 테스트 DB 스키마에 `issued_count` 컬럼이 생성되지 않는지 확인한다.

### 단계 3. Redis 재고 컴포넌트 구현

- 쿠폰 등록 시 재고를 한 번만 초기화하는 명령을 구현한다.
- 회원 확인, 회원 추가, 재고 차감을 수행하는 선점 Lua script를 구현한다.
- 회원 제거와 재고 복구를 수행하는 보상 Lua script를 구현한다.
- Lua 반환값을 도메인 결과와 오류로 변환한다.

### 단계 4. 쿠폰 등록 변경

- Coupon INSERT 후 flush하여 ID를 확보한다.
- 같은 처리 안에서 Redis 재고를 `maxIssuedCount`로 초기화한다.
- Redis 실패 시 DB INSERT가 롤백되는지 검증한다.
- DB 롤백이 확인되면 생성된 Redis 키를 삭제한다.

### 단계 5. 발급 흐름 변경

- DB에서 발급 가능한 쿠폰을 먼저 조회한다.
- Redis 재고 선점에 성공한 요청만 `CouponIssue` INSERT로 전달한다.
- DB 성공 시 별도 Redis 확정 작업 없이 응답한다.
- DB 롤백 시 Redis 선점을 즉시 보상한다.
- 분산 락 관련 컴포넌트와 의존을 제거한다.

### 단계 6. 오류와 테스트 정리

- `STOCK_SERVICE_UNAVAILABLE` 오류를 추가한다.
- Redis 품절, 회원 중복, 키 미초기화, 연결 실패를 구분한다.
- DB 유니크 제약 위반 변환과 Redis 선점 보상을 검증한다.
- 기존 `issuedCount` 기반 테스트를 Redis 재고와 `CouponIssue` 수 검증으로 변경한다.

### 단계 7. 부하 테스트

- 기존 전략과 동일한 부하 조건으로 실행한다.
- 발급 성공 수, 실패 유형, 처리량, 응답 시간, DB query 수를 기록한다.
- 동일 coupon row UPDATE가 제거됐는지 실행 SQL과 DB 지표로 확인한다.

## 11. 테스트 계획

1. 쿠폰 등록 시 Redis 재고가 `maxIssuedCount`로 생성된다.
2. 쿠폰 등록 중 Redis 초기화가 실패하면 DB의 Coupon INSERT가 롤백된다.
3. 수량 100개에 서로 다른 회원 10,000명이 동시에 요청하면 정확히 100건만 성공한다.
4. 성공 후 Redis 재고는 0이고 `CouponIssue`는 100건이다.
5. 같은 회원의 동시 요청은 한 건만 성공하고 나머지는 `ALREADY_ISSUED`다.
6. Redis 품절 요청은 `CouponIssue` INSERT를 실행하지 않는다.
7. DB 트랜잭션이 명확히 실패하면 Redis 재고와 회원 Set이 즉시 원래 상태로 복구된다.
8. 같은 보상 명령을 반복해도 재고는 한 번만 증가한다.
9. DB 유니크 제약 위반 시 Redis 선점을 보상하고 `ALREADY_ISSUED`를 반환한다.
10. Redis 재고 키가 없거나 Redis 연결이 실패하면 DB 발급 없이 `503`을 반환한다.
11. 성공 요청에서 `coupons` row UPDATE가 실행되지 않는다.
12. 성공 응답 수와 `CouponIssue` 수가 일치한다.

## 12. 성능 특성과 한계

이 방식은 성공 요청마다 동일한 `Coupon` row의 `issuedCount`를 갱신하지 않는다. 따라서 조건부 UPDATE 방식과 달리 쿠폰 row lock 경합을 제거할 수 있다. Redis Lua 실행은 짧게 직렬화되지만 DB의 `CouponIssue` INSERT는 병렬로 진행할 수 있다.

다만 다음 비용은 남는다.

- 모든 요청이 쿠폰 상태와 기간 검증을 위해 MySQL을 한 번 조회한다.
- 성공 요청은 MySQL의 `CouponIssue` INSERT 완료를 기다린다.
- `coupon_issues`의 PK와 유니크 인덱스 갱신 비용이 있다.
- Redis 재고 선점과 DB 저장 사이에는 분산 트랜잭션이 없다.

이 계획은 운영 수준의 장애 정합성보다 동일 조건에서의 동시 발급 처리량 비교에 집중한다. 프로세스 종료, DB 결과 불명확, Redis 데이터 유실까지 다뤄야 하는 운영 버전에서는 요청별 예약 기록과 복구 정책을 별도 설계해야 한다.
