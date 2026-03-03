# JPA 조건부 갱신 기반 쿠폰 발급 전환 계획

## 1. 목적

쿠폰 발급 수량의 동시성 제어 방식을 Redis 분산 락에서 MySQL 조건부 UPDATE로 변경한다. Spring Data JPA의 JPQL bulk UPDATE가 반환하는 영향받은 행 수로 발급 가능 여부를 판단한다.

전환 후에도 다음 불변식을 유지해야 한다.

- `issuedCount`는 `maxIssuedCount`를 초과하지 않는다.
- 같은 회원에게 같은 쿠폰을 두 번 발급하지 않는다.
- `issuedCount` 증가와 `CouponIssue` 저장은 하나의 DB 트랜잭션으로 처리한다.
- 여러 애플리케이션 인스턴스가 동시에 요청해도 MySQL이 최종 정합성을 보장한다.
- 실패한 발급 요청은 수량을 소비하지 않는다.

이 방식은 명시적인 애플리케이션 락을 제거하지만 완전한 lock-free 처리는 아니다. MySQL은 같은 쿠폰 행을 갱신하는 동안 필요한 행 잠금을 내부적으로 사용한다. Redis에서 전체 발급 절차를 직렬화하는 대신 원자적인 UPDATE 구간만 DB에서 조정한다.

## 2. 현재 구현

현재 발급 흐름은 다음과 같다.

```text
CouponService.issue()
  1. 쿠폰 코드 정규화
  2. 쿠폰 코드별 Redis 분산 락 획득
  3. TransactionalCouponIssuer.issue() 호출
       - 발급 가능한 쿠폰 조회
       - 회원 중복 발급 사전 확인
       - Coupon.issue()로 메모리에서 한도 검사와 수량 증가
       - CouponIssue 저장
       - DB 트랜잭션 커밋
  4. Redis 락 해제
```

관련 파일:

- `src/main/java/com/haazz/couponlabs/coupon/CouponService.java`
- `src/main/java/com/haazz/couponlabs/coupon/TransactionalCouponIssuer.java`
- `src/main/java/com/haazz/couponlabs/coupon/CouponRepository.java`
- `src/main/java/com/haazz/couponlabs/coupon/CouponIssueRepository.java`
- `src/main/java/com/haazz/couponlabs/coupon/Coupon.java`
- `src/main/java/com/haazz/couponlabs/coupon/CouponIssue.java`
- `src/main/java/com/haazz/couponlabs/coupon/CouponIssueLock.java`
- `src/main/java/com/haazz/couponlabs/coupon/RedisCouponIssueLock.java`

현재 `Coupon.issue()`는 조회한 엔티티의 `issuedCount`를 검사한 뒤 값을 증가시킨다. Redis 락 없이 이 read-modify-write 흐름을 유지하면 여러 요청이 같은 수량을 읽고 동시에 발급에 성공할 수 있다.

회원 중복 발급에는 이미 다음 DB 제약이 존재한다.

```text
UNIQUE (coupon_id, member_id)
```

`existsByCouponIdAndMemberId()`는 빠른 실패를 위한 사전 검사로 유지할 수 있지만 동시 요청의 최종 방어선은 유니크 제약이어야 한다.

## 3. 목표 구조

```text
CouponController
  -> CouponService
       1. 쿠폰 코드 정규화
       2. TransactionalCouponIssuer 호출
            - 발급 가능한 쿠폰 조회
            - 회원 중복 발급 사전 확인
            - 조건부 UPDATE로 issuedCount 1 증가
            - 영향받은 행이 0이면 발급 한도 초과
            - CouponIssue 저장
            - DB 트랜잭션 커밋
```

조건부 갱신과 발급 내역 저장은 반드시 같은 `@Transactional` 메서드에서 실행한다.

```text
조건부 UPDATE 성공 -> CouponIssue INSERT 성공 -> 함께 커밋
조건부 UPDATE 성공 -> CouponIssue INSERT 실패 -> 함께 롤백
조건부 UPDATE 실패 -> 예외 발생 -> 변경 없이 롤백
```

Redis 장애 여부와 관계없이 MySQL만으로 발급 수량과 회원 중복 발급의 최종 정합성을 보장한다.

## 4. JPA 조건부 갱신 설계

### 4.1 Repository 쿼리

`CouponRepository`에 JPQL bulk UPDATE를 추가한다.

```java
@Modifying
@Query("""
    update Coupon c
       set c.issuedCount = c.issuedCount + 1
     where c.id = :couponId
       and c.issuedCount < c.maxIssuedCount
    """)
int increaseIssuedCountIfAvailable(@Param("couponId") Long couponId);
```

반환값의 의미는 다음과 같다.

| 영향받은 행 수 | 의미 | 처리 |
| --- | --- | --- |
| `1` | 수량 확보 성공 | `CouponIssue` 저장 진행 |
| `0` | 잔여 수량 없음 | `ISSUE_LIMIT_EXCEEDED` 발생 |

쿠폰의 상태와 발급 기간은 기존 `findIssuableByCode(code, now)` 조회로 먼저 검증한다. 현재 프로젝트에는 쿠폰 상태나 기간을 동시에 변경하는 관리 경로가 없으므로 조건부 UPDATE는 수량 불변식에 집중한다.

향후 상태, 기간 또는 최대 수량을 실행 중 변경하는 기능이 추가되면 UPDATE 시점에도 다음 조건을 포함해야 한다.

```java
and c.status = com.haazz.couponlabs.coupon.CouponStatus.ACTIVE
and c.startAt <= :now
and c.endAt > :now
```

이 경우 영향받은 행이 0인 원인이 품절, 비활성 또는 기간 만료 중 무엇인지 구분하는 오류 정책도 함께 정의한다.

### 4.2 영속성 컨텍스트 처리

JPQL bulk UPDATE는 영속성 컨텍스트를 우회하고 DB를 직접 갱신한다. 따라서 앞서 조회한 `Coupon` 엔티티의 `issuedCount`는 메모리에서 이전 값을 유지한다.

이 전환에서는 다음 원칙을 적용한다.

- 조건부 UPDATE 이후 관리 중인 `Coupon`의 `issuedCount`를 읽거나 수정하지 않는다.
- `Coupon.issue()`를 호출하지 않는다.
- `Coupon` 엔티티는 새 `CouponIssue`의 연관관계를 설정하는 용도로만 사용한다.
- 같은 트랜잭션에서 갱신된 수량이 필요해지면 `EntityManager.refresh()` 또는 재조회를 명시적으로 사용한다.
- 무조건적인 `clearAutomatically = true`는 사용하지 않는다. 발급 내역 저장에 필요한 연관 엔티티까지 분리할 필요가 없기 때문이다.

### 4.3 트랜잭션 처리

`TransactionalCouponIssuer.issue()`는 다음 순서로 처리한다.

```java
@Transactional
public CouponIssue issue(String code, Long memberId) {
    LocalDateTime now = LocalDateTime.now(clock);
    Coupon coupon = couponRepository.findIssuableByCode(code, now)
        .orElseThrow(() ->
            new CouponIssueException(CouponIssueError.COUPON_NOT_FOUND));

    if (couponIssueRepository.existsByCouponIdAndMemberId(
            coupon.getId(), memberId)) {
        throw new CouponIssueException(CouponIssueError.ALREADY_ISSUED);
    }

    int updated = couponRepository
        .increaseIssuedCountIfAvailable(coupon.getId());
    if (updated == 0) {
        throw new CouponIssueException(
            CouponIssueError.ISSUE_LIMIT_EXCEEDED);
    }

    return couponIssueRepository.save(
        new CouponIssue(coupon, memberId, now));
}
```

실제 구현에서는 동시 중복 요청으로 발생하는 유니크 제약 위반을 `ALREADY_ISSUED`로 변환해야 한다. INSERT 실행 시점을 명확히 하고 예외를 트랜잭션 내부에서 확인하려면 `saveAndFlush()` 사용을 검토한다.

### 4.4 동일 회원 동시 요청

`existsByCouponIdAndMemberId()`만으로 중복 발급을 막을 수는 없다. 동일 회원의 두 요청이 사전 검사를 모두 통과할 수 있기 때문이다.

예상 흐름:

```text
요청 A: 조건부 UPDATE 성공 -> CouponIssue INSERT 성공 -> 커밋
요청 B: 조건부 UPDATE 성공 -> CouponIssue INSERT에서 유니크 제약 위반
       -> 요청 B의 조건부 UPDATE도 롤백
```

따라서 최종 상태는 다음과 같아야 한다.

```text
issuedCount 증가량 = 1
CouponIssue 생성 수 = 1
```

유니크 제약 위반을 변환할 때는 모든 `DataIntegrityViolationException`을 중복 발급으로 처리하지 않는다. 가능한 경우 제약 이름 `uk_coupon_issue_coupon_member`를 확인하여 해당 위반만 `ALREADY_ISSUED`로 변환한다. 다른 무결성 오류는 서버 오류로 유지한다.

## 5. Redis 제거 범위

조건부 UPDATE의 기능 및 동시성 검증이 완료된 후 다음 항목을 제거한다.

- `CouponService`의 `CouponIssueLock` 의존성과 락 획득 구문
- `CouponIssueLock.java`
- `RedisCouponIssueLock.java`
- `RedisCouponIssueLockTest.java`
- `RedisConfiguration.java`
- `RedisProperties.java`
- Redisson 의존성
- 애플리케이션의 Redis 접속 설정
- Docker Compose의 Redis 서비스

다른 기능에서 Redis를 사용하기 시작한 경우에는 공용 Redis 인프라와 의존성을 제거하지 않고 쿠폰 발급 락 관련 코드만 제거한다.

`TransactionalCouponIssuer`는 조건부 UPDATE와 발급 저장의 트랜잭션 경계를 명확히 보여주므로 유지한다. Redis 락 제거만을 이유로 `CouponService`와 합치지 않는다.

## 6. 오류 정책

| 상황 | 오류 | HTTP 상태 |
| --- | --- | --- |
| 쿠폰 없음, 비활성 또는 발급 기간 아님 | `COUPON_NOT_FOUND` | `404 Not Found` |
| 조건부 UPDATE 결과 0건 | `ISSUE_LIMIT_EXCEEDED` | `409 Conflict` |
| 회원별 유니크 제약 위반 | `ALREADY_ISSUED` | `409 Conflict` |
| 그 외 DB 오류 | 기존 서버 오류 처리 | `5xx` |

Redis 락 제거 후 `LOCK_SERVICE_UNAVAILABLE`은 더 이상 발급 흐름에서 발생하지 않는다. 외부 API 계약에서 이 오류를 사용하지 않는 것이 확인되면 enum 값과 관련 테스트를 제거한다.

동시 요청에서는 사전 중복 조회 시점과 유니크 제약 위반 시점이 다를 수 있지만 최종 API 응답은 모두 `ALREADY_ISSUED`로 통일한다.

## 7. 단계별 작업

### 단계 1. 조건부 UPDATE 추가

수정 파일:

- `src/main/java/com/haazz/couponlabs/coupon/CouponRepository.java`

작업:

- `@Modifying` JPQL UPDATE를 추가한다.
- `issuedCount < maxIssuedCount` 조건과 증가를 하나의 SQL 문장으로 실행한다.
- 영향받은 행 수를 `int`로 반환한다.
- Repository 테스트에서 한도 미만은 1건, 한도 도달 후에는 0건이 반환되는지 검증한다.

### 단계 2. 발급 트랜잭션 전환

수정 파일:

- `src/main/java/com/haazz/couponlabs/coupon/TransactionalCouponIssuer.java`
- `src/test/java/com/haazz/couponlabs/coupon/CouponServiceTest.java`

작업:

- `coupon.issue()` 호출을 조건부 UPDATE 호출로 교체한다.
- UPDATE 결과가 0이면 `ISSUE_LIMIT_EXCEEDED`를 발생시킨다.
- 수량 증가와 `CouponIssue` INSERT가 같은 트랜잭션에 있는지 유지한다.
- 기존 정상 발급, 중복 발급, 한도 초과 단위 테스트를 변경된 호출 흐름에 맞춘다.

### 단계 3. 유니크 제약 위반 변환

수정 파일:

- `src/main/java/com/haazz/couponlabs/coupon/TransactionalCouponIssuer.java`
- 필요하면 별도 예외 변환 컴포넌트
- 관련 서비스 및 통합 테스트

작업:

- 동시 중복 요청의 INSERT가 실제 트랜잭션 안에서 실행되도록 한다.
- `uk_coupon_issue_coupon_member` 위반만 `ALREADY_ISSUED`로 변환한다.
- 예외 발생 시 앞선 수량 증가가 롤백되는지 검증한다.
- 사전 `exists` 검사는 빠른 실패를 위한 최적화로만 취급한다.

### 단계 4. 락 없는 동시성 검증

수정 파일:

- `src/test/java/com/haazz/couponlabs/coupon/CouponIssueConcurrencyTest.java`

작업:

- Redis 락을 직접 획득하는 테스트를 제거한다.
- 실제 MySQL Testcontainer에서 조건부 UPDATE 동시성을 검증한다.
- 성공 수, `issuedCount`, `CouponIssue` 수가 항상 일치하는지 확인한다.
- 테스트를 반복 실행하여 간헐적인 초과 발급이나 유실 갱신이 없는지 확인한다.

### 단계 5. Redis 락 제거

수정 및 삭제 파일:

- `src/main/java/com/haazz/couponlabs/coupon/CouponService.java`
- `src/main/java/com/haazz/couponlabs/coupon/CouponIssueLock.java`
- `src/main/java/com/haazz/couponlabs/coupon/RedisCouponIssueLock.java`
- `src/test/java/com/haazz/couponlabs/coupon/RedisCouponIssueLockTest.java`
- `src/main/java/com/haazz/couponlabs/redis/RedisConfiguration.java`
- `src/main/java/com/haazz/couponlabs/redis/RedisProperties.java`
- `src/main/resources/application.properties`
- `build.gradle`
- `compose.yaml`

작업:

- `CouponService.issue()`가 코드 정규화 후 transactional issuer를 바로 호출하도록 변경한다.
- 락 추상화와 Redisson 구현을 제거한다.
- Redis가 다른 기능에 사용되지 않는지 확인한 뒤 설정, 의존성 및 실행 환경을 제거한다.
- `LOCK_SERVICE_UNAVAILABLE` 오류와 관련 테스트를 정리한다.

### 단계 6. 문서와 부하 테스트 갱신

수정 파일:

- `docs/projectOverview.md`
- `loadTest/README.md`
- 필요한 부하 테스트 결과 디렉터리와 실행 스크립트

작업:

- 발급 동시성 제어 설명을 Redis 분산 락에서 조건부 UPDATE로 변경한다.
- Redis 락 대기시간 대신 DB UPDATE 지연과 lock wait를 측정한다.
- 같은 부하 조건에서 Redis 락 방식과 조건부 UPDATE 방식의 처리량 및 지연시간을 비교한다.

## 8. 테스트 계획

### 8.1 Repository 테스트

1. 발급 수량이 한도 미만이면 UPDATE 결과가 1이고 수량이 1 증가한다.
2. 발급 수량이 한도와 같으면 UPDATE 결과가 0이고 수량이 변경되지 않는다.
3. 존재하지 않는 쿠폰 ID는 UPDATE 결과가 0이다.

### 8.2 서비스 테스트

1. 발급 가능한 쿠폰은 수량 증가와 발급 내역 저장이 모두 성공한다.
2. 수량이 소진된 쿠폰은 `ISSUE_LIMIT_EXCEEDED`를 반환한다.
3. 이미 발급받은 회원은 `ALREADY_ISSUED`를 반환하고 수량이 증가하지 않는다.
4. 사용할 수 없는 쿠폰은 `COUPON_NOT_FOUND`를 반환한다.
5. `CouponIssue` 저장 실패 시 조건부 UPDATE로 증가한 수량이 롤백된다.

### 8.3 동시성 통합 테스트

1. 수량 1개에 서로 다른 회원이 동시에 요청하면 정확히 1건만 성공한다.
2. 수량 20개에 서로 다른 회원 50명이 동시에 요청하면 정확히 20건만 성공한다.
3. 같은 회원이 동시에 여러 번 요청하면 정확히 1건만 성공한다.
4. 서로 다른 쿠폰은 각각의 수량만큼 독립적으로 발급된다.
5. 동시 중복 INSERT 실패 후 해당 요청의 수량 증가가 롤백된다.

모든 동시성 테스트는 다음 조건을 검증한다.

```text
coupon.issuedCount == 성공한 발급 수
couponIssue 개수 == 성공한 발급 수
issuedCount <= maxIssuedCount
동일 coupon/member의 couponIssue 개수 <= 1
```

### 8.4 회귀 테스트

- 쿠폰 코드 정규화가 유지된다.
- 쿠폰 생성 API와 발급 API 응답 계약이 유지된다.
- Redis 없이 애플리케이션과 통합 테스트가 실행된다.
- 기존 정상 발급, 중복 발급, 수량 초과 테스트가 모두 통과한다.

## 9. 성능 및 운영 검증

조건부 UPDATE로 전환해도 인기 쿠폰은 하나의 DB 행에 쓰기가 집중된다. Redis 락 대기는 사라지지만 DB 행 갱신 대기와 커넥션 점유가 새로운 병목이 될 수 있다.

확인할 지표:

- 발급 성공 및 실패 건수
- 초당 처리량과 p95, p99 응답 시간
- DB connection pool active 및 pending 수
- MySQL row lock wait 횟수와 대기시간
- 조건부 UPDATE 결과 0건의 비율
- 유니크 제약 위반 횟수
- deadlock 또는 lock wait timeout 횟수
- 쿠폰별 `issuedCount`와 발급 내역 수의 차이

DB deadlock 또는 lock wait timeout은 발급 한도 초과와 구분한다. 무조건 재시도하지 않고 실제 발생 빈도와 API의 멱등성 정책을 확인한 뒤 제한된 재시도를 검토한다.

## 10. 장단점

장점:

- Redis와 Redisson 없이 MySQL이 최종 정합성을 보장한다.
- 별도의 분산 락 획득, watchdog, 해제 실패 처리가 필요 없다.
- 수량 검사와 증가가 하나의 SQL 문장이라 유실 갱신과 초과 발급을 방지한다.
- 실패한 발급의 수량 증가를 DB 트랜잭션으로 롤백할 수 있다.
- 현재 동기식 API 계약을 유지할 수 있다.

단점:

- 인기 쿠폰의 모든 성공 요청이 같은 DB 행을 갱신한다.
- 품절 요청도 조건부 UPDATE를 위해 DB에 접근한다.
- JPQL bulk UPDATE와 영속성 컨텍스트의 상태가 자동으로 동기화되지 않는다.
- 유니크 제약 위반을 비즈니스 오류로 안전하게 변환해야 한다.
- DB 처리량이 전체 발급 처리량의 상한이 된다.

현재처럼 단일 MySQL에 쿠폰 수량과 발급 내역을 함께 저장하고 결과를 즉시 반환하는 구조에서는 조건부 UPDATE가 Redis 분산 락보다 단순한 정합성 제어 방식이다. 품절 요청이 매우 많아 DB 접근 자체가 문제가 되면 Redis 재고 선점이나 메시지 큐 방식은 별도 단계로 검토한다.

## 11. 완료 조건

- `CouponRepository`가 `issuedCount < maxIssuedCount` 조건의 원자적 UPDATE를 제공한다.
- 발급 서비스가 UPDATE의 영향받은 행 수로 수량 확보 성공 여부를 판정한다.
- `Coupon.issue()`의 read-modify-write에 동시성 정합성을 의존하지 않는다.
- 수량 증가와 `CouponIssue` 저장이 같은 DB 트랜잭션에서 커밋 또는 롤백된다.
- 회원 중복 발급의 최종 방어선으로 `(coupon_id, member_id)` 유니크 제약을 유지한다.
- 동시 유니크 제약 위반이 `ALREADY_ISSUED`로 변환된다.
- Redis 락 없이 수량 및 중복 발급 동시성 테스트가 반복 실행에서도 통과한다.
- 성공한 발급 수, `issuedCount`, `CouponIssue` 수가 일치한다.
- 다른 Redis 사용처가 없다면 Redisson과 Redis 실행 환경이 제거된다.
- 프로젝트 개요와 부하 테스트 문서가 조건부 UPDATE 구조를 설명한다.

## 12. 권장 실행 순서

1. `CouponRepository`에 조건부 UPDATE와 Repository 테스트를 추가한다.
2. `TransactionalCouponIssuer`를 affected rows 기반 처리로 전환한다.
3. 저장 실패 시 수량 증가가 롤백되는 테스트를 추가한다.
4. 동시 유니크 제약 위반을 `ALREADY_ISSUED`로 변환한다.
5. Redis 락을 유지한 상태에서 기존 회귀 테스트를 먼저 통과시킨다.
6. `CouponService`에서 Redis 락을 제거한다.
7. MySQL 기반 동시성 테스트를 반복 실행한다.
8. 사용하지 않는 Redis 코드, 설정, 의존성 및 테스트를 제거한다.
9. 프로젝트 문서와 부하 테스트를 갱신한다.
10. 전환 전후 처리량, 지연시간 및 DB lock wait를 비교한다.
