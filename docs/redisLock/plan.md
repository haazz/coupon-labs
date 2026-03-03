# Redis 분산 락 전환 계획

## 1. 목적

쿠폰 발급 수량의 동시성 제어 방식을 MySQL `PESSIMISTIC_WRITE` 락에서 Redis 분산 락으로 변경한다.

전환 후에도 다음 불변식을 유지해야 한다.

- `issuedCount`는 `maxIssuedCount`를 초과하지 않는다.
- 같은 회원에게 같은 쿠폰을 두 번 발급하지 않는다.
- 발급 수 증가와 `CouponIssue` 저장은 하나의 DB 트랜잭션으로 처리한다.
- 여러 애플리케이션 인스턴스에서 같은 쿠폰을 동시에 발급해도 요청이 직렬화된다.
- DB 트랜잭션이 커밋된 후 Redis 락을 해제한다.

## 2. 현재 구현

현재 `CouponService.issue()`는 하나의 DB 트랜잭션에서 다음 작업을 수행한다.

1. `CouponRepository.findIssuableByCodeForUpdate()`를 호출한다.
2. `PESSIMISTIC_WRITE`로 쿠폰 행을 잠근다.
3. 회원의 중복 발급 여부를 조회한다.
4. `Coupon.issue()`로 발급 한도를 확인하고 `issuedCount`를 증가시킨다.
5. `CouponIssue`를 저장한다.
6. 트랜잭션을 커밋하면서 DB 락을 해제한다.

관련 파일:

- `src/main/java/com/haazz/couponlabs/coupon/CouponService.java`
- `src/main/java/com/haazz/couponlabs/coupon/CouponRepository.java`
- `src/main/java/com/haazz/couponlabs/coupon/Coupon.java`
- `src/main/java/com/haazz/couponlabs/coupon/CouponIssueRepository.java`

## 3. 목표 구조

```text
CouponController
  -> CouponService
       1. 쿠폰별 Redis 락 획득
       2. TransactionalCouponIssuer 호출
            - 일반 JPA 조회
            - 중복 발급 확인
            - 발급 수 증가
            - CouponIssue 저장
            - DB 트랜잭션 커밋
       3. Redis 락 해제
```

Redis 락 조정과 DB 트랜잭션 실행을 서로 다른 Spring Bean으로 분리한다. 같은 클래스에서 내부 호출하면 Spring 프록시를 우회하여 `@Transactional`이 적용되지 않을 수 있다.

다음 구조는 사용하지 않는다.

```java
@Transactional
public void issue(...) {
    lock.lock();
    try {
        // DB 작업
    } finally {
        lock.unlock();
    }
}
```

Spring은 대상 메서드가 반환된 후 트랜잭션을 커밋한다. 위 구조에서는 Redis 락이 DB 커밋보다 먼저 해제될 수 있다.

## 4. 구현 방침

### 4.1 Redis 클라이언트

Redisson을 사용한다.

- `RLock`이 안전한 락 획득과 소유자 기반 해제를 제공한다.
- 락 처리 중 lease가 만료되지 않도록 watchdog을 사용할 수 있다.
- Lettuce로 직접 구현할 때 필요한 소유자 토큰과 Lua 해제 로직을 줄일 수 있다.

`build.gradle`에 Redisson 의존성을 추가한다. 테스트에서는 실제 Redis와의 동작을 확인할 수 있도록 Redis Testcontainer를 사용한다.

### 4.2 락 단위와 키

락은 회원이 아닌 쿠폰 단위로 획득한다. 발급 수량이 쿠폰 전체에서 공유되기 때문이다.

```text
coupon:issue:lock:{normalizedCouponCode}
```

쿠폰 코드는 Redis의 대소문자 구분과 DB collation 차이로 서로 다른 키가 생성되지 않도록 정규화한다. 코드 정규화 정책이 확정되지 않았다면 현재 API와 DB의 코드 비교 규칙을 먼저 확인한다.

서로 다른 쿠폰은 서로 다른 키를 사용하므로 병렬로 처리할 수 있어야 한다.

### 4.3 락 획득과 해제

- watchdog 기반 `lock()`으로 락을 획득할 때까지 대기한다.
- 락을 획득한 요청만 해제한다.
- DB 트랜잭션 성공과 실패 모두에서 `finally`로 해제한다.
- Redisson watchdog을 기본으로 사용하고 고정 lease time은 처리 시간 측정 후 결정한다.

### 4.4 장애 정책

Redis 연결 실패 시 발급을 계속하지 않는 fail-closed 정책을 사용한다. Redis 락 없이 처리하면 발급 수량이 초과될 수 있기 때문이다.

오류 정책:

| 상황 | 처리 방침 |
| --- | --- |
| Redis 연결 실패 | `503 Service Unavailable` |
| DB 작업 실패 | DB 롤백 후 Redis 락 해제 |
| 락 해제 실패 | 오류 로그와 운영 지표 기록 |

락 획득 timeout은 사용하지 않는다. 외부 요청 timeout은 부하테스트와 운영 환경의 최대 처리 시간을 고려해 별도로 설정한다.

## 5. 단계별 작업

### 단계 1. Redis 실행 환경 구성

수정 파일:

- `build.gradle`
- `compose.yaml`
- `src/main/resources/application.properties`

작업:

- Redisson 의존성을 추가한다.
- Docker Compose에 Redis 서비스와 healthcheck를 추가한다.
- Redis 접속 주소를 환경 변수로 재정의할 수 있게 한다.
- 애플리케이션 시작 시 Redis 연결 설정이 정상 생성되는지 확인한다.

### 단계 2. 락 추상화와 Redisson 구현 추가

추가 파일 예시:

- `CouponIssueLock.java`
- `RedisCouponIssueLock.java`

작업:

- 서비스 코드가 Redisson API에 직접 의존하지 않도록 락 역할을 추상화한다.
- 쿠폰 코드로 락 키를 생성한다.
- watchdog 기반 획득, 현재 요청의 소유권 확인, 안전한 해제를 구현한다.

### 단계 3. 트랜잭션 실행부 분리

수정 및 추가 파일:

- `CouponService.java`
- `TransactionalCouponIssuer.java`

작업:

- `CouponService.issue()`는 Redis 락의 획득과 해제를 담당한다.
- 기존 중복 확인, 수량 증가, 발급 저장 로직은 별도 Bean의 `@Transactional` 메서드로 이동한다.
- transactional Bean의 메서드가 반환되어 DB 커밋이 완료된 후 락을 해제한다.
- 트랜잭션 안에 외부 API 호출이나 불필요한 장시간 작업을 넣지 않는다.

### 단계 4. 비관적 락 제거

수정 파일:

- `CouponRepository.java`

작업:

- `@Lock(LockModeType.PESSIMISTIC_WRITE)`를 제거한다.
- `findIssuableByCodeForUpdate()`를 일반 조회 의미의 `findIssuableByCode()`로 변경한다.
- `ACTIVE`, `startAt <= now`, `endAt > now` 조건은 유지한다.
- 기존 호출부를 새 메서드명으로 변경한다.

### 단계 5. 오류 응답 추가

수정 파일:

- `CouponIssueError.java`
- `CouponIssueException.java`
- `ApiExceptionHandler.java`

작업:

- 락 획득 실패와 Redis 연결 실패를 구분할지 결정한다.
- 클라이언트가 재시도 가능 여부를 판단할 수 있는 오류 코드와 HTTP 상태를 제공한다.
- Redis 내부 예외나 구현 클래스명이 API 응답에 노출되지 않도록 변환한다.

### 단계 6. DB 최종 방어선 보강

Redis 분산 락은 네트워크 분리나 락 소유권 상실 가능성이 있으므로 유일한 정합성 장치로 사용하지 않는다.

필수 유지 사항:

- `(coupon_id, member_id)` 유니크 제약
- `Coupon.issue()`의 최대 발급 수량 검사
- 수량 증가와 발급 내역 저장의 단일 트랜잭션

추가 검토 사항:

- `issued_count < max_issued_count`를 조건으로 하는 원자적 DB UPDATE
- 또는 `Coupon` 엔티티의 `@Version` 낙관적 락
- 유니크 제약 위반을 `ALREADY_ISSUED`로 변환하는 처리

Redis 락 전환과 DB 조건부 UPDATE를 한 번에 변경하면 실패 원인을 구분하기 어려우므로, 우선 분산 락 전환을 테스트한 후 별도 단계로 보강한다.

### 단계 7. 테스트 추가

수정 파일:

- `src/test/java/com/haazz/couponlabs/coupon/CouponServiceTest.java`
- 필요하면 별도 `CouponIssueConcurrencyTest.java`

테스트 환경:

- MySQL Testcontainer
- Redis Testcontainer
- 실제 Redisson client

필수 테스트:

1. 재고 1개에 서로 다른 회원이 동시에 요청하면 정확히 1건만 성공한다.
2. 재고 M개에 M보다 많은 회원이 요청하면 정확히 M건만 성공한다.
3. 같은 회원의 동시 요청은 발급 내역을 1건만 생성한다.
4. 서로 다른 쿠폰의 요청은 서로 차단하지 않는다.
5. DB 트랜잭션 실패 후 Redis 락이 해제되고 DB 변경이 롤백된다.
6. Redis 중단 시 발급이 실패하고 DB 상태가 변경되지 않는다.

동시성 테스트 검증 조건:

```text
coupon.issuedCount == 성공한 발급 수
couponIssue 개수 == 성공한 발급 수
issuedCount <= maxIssuedCount
동일 coupon/member의 couponIssue 개수 <= 1
```

### 단계 8. 부하 테스트와 운영 검증

기존 `loadTest/couponIssue.js`를 사용해 비관적 락 기준 결과와 Redis 분산 락 결과를 비교한다.

확인할 지표:

- 발급 성공 및 실패 건수
- 처리량과 p95 응답 시간
- Redis 락 획득 대기시간
- 락 획득 timeout 횟수
- Redis 연결 오류 횟수
- DB connection pool 사용량
- 쿠폰별 발급 수량과 발급 내역 수의 일치 여부

기능 검증과 동시성 테스트를 먼저 통과시킨 후 부하 테스트를 수행한다. 부하 테스트 통과만으로 정합성이 보장되지는 않는다.

## 6. 완료 조건

- `CouponRepository`에 `PESSIMISTIC_WRITE`가 남아 있지 않다.
- 동일 쿠폰 요청은 Redis 락으로 직렬화된다.
- 서로 다른 쿠폰 요청은 병렬 처리된다.
- Redis 락은 DB 트랜잭션 커밋 이후 해제된다.
- Redis 장애 시 락 없이 발급하지 않는다.
- 기존 정상 발급, 중복 발급, 수량 초과 테스트가 모두 통과한다.
- MySQL과 Redis를 사용한 동시성 테스트가 반복 실행에서도 통과한다.
- 발급 성공 수, `issuedCount`, `CouponIssue` 수가 일치한다.
- 로컬 환경에서 Docker Compose로 MySQL과 Redis를 함께 실행할 수 있다.

## 7. 권장 실행 순서

1. Redis와 Redisson 설정을 추가한다.
2. Redis 락 컴포넌트를 구현한다.
3. 락 조정과 DB 트랜잭션 실행부를 분리한다.
4. JPA 비관적 락을 제거한다.
5. 락 및 Redis 장애 오류를 API 응답으로 변환한다.
6. 기존 회귀 테스트를 실행한다.
7. Redis 기반 동시성 및 장애 테스트를 추가하고 실행한다.
8. k6로 전환 전후 성능을 비교한다.
9. 운영 지표와 timeout 값을 확정한다.
