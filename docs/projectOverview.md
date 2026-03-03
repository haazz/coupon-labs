# Coupon Labs 프로젝트 정리

## 1. 프로젝트 개요

Coupon Labs는 쿠폰 생성과 회원별 쿠폰 발급을 제공하는 Spring Boot REST API다.

현재 구현 범위는 다음과 같다.

- 쿠폰 생성
- 쿠폰 코드로 발급
- 회원별 중복 발급 방지
- 최대 발급 수량 제한
- 쿠폰 상태와 발급 가능 기간 확인
- 동시 발급 시 Redis 분산 락을 이용한 수량 정합성 보호

## 2. 기술 스택

| 구분 | 기술 |
| --- | --- |
| 언어 | Java 17 LTS |
| 프레임워크 | Spring Boot 3.5.11 |
| 웹 | Spring MVC |
| 데이터 접근 | Spring Data JPA, Hibernate |
| 데이터베이스 | MySQL 8.4.8 LTS |
| 분산 락 | Redis 8.6.1, Redisson 3.52.0 |
| 검증 | Jakarta Bean Validation |
| 빌드 | Gradle Wrapper 8.14.4 |
| 테스트 | JUnit 5, AssertJ, Spring Boot Test, Testcontainers |
| 로컬 인프라 | Docker Compose |

## 3. 디렉터리 구조

```text
coupon-labs/
├── build.gradle
├── compose.yaml
├── settings.gradle
├── gradlew
├── docs/
│   └── projectOverview.md
└── src/
    ├── main/
    │   ├── java/com/haazz/couponlabs/
    │   │   ├── CouponlabsApplication.java
    │   │   └── coupon/
    │   │       ├── ApiExceptionHandler.java
    │   │       ├── Coupon.java
    │   │       ├── CouponController.java
    │   │       ├── CouponIssue.java
    │   │       ├── CouponIssueError.java
    │   │       ├── CouponIssueException.java
    │   │       ├── CouponIssueRepository.java
    │   │       ├── CouponIssueStatus.java
    │   │       ├── CouponRepository.java
    │   │       ├── CouponService.java
    │   │       ├── CouponStatus.java
    │   │       ├── CreateCouponRequest.java
    │   │       └── IssueCouponRequest.java
    │   └── resources/application.properties
    └── test/java/com/haazz/couponlabs/
        ├── CouponlabsApplicationTests.java
        └── coupon/CouponServiceTest.java
```

## 4. 아키텍처

애플리케이션은 단일 `coupon` 패키지 안에서 일반적인 계층형 구조를 사용한다.

```text
HTTP 요청
   │
   ▼
CouponController
   │ 요청 검증, 응답 생성
   ▼
CouponService
   │ Redis 락 획득/해제
   ▼
TransactionalCouponIssuer
   │ DB 트랜잭션
   ├───────────────┐
   ▼               ▼
CouponRepository   CouponIssueRepository
   │               │
   └───────┬───────┘
           ▼
         MySQL
```

### 주요 컴포넌트

| 컴포넌트 | 책임 |
| --- | --- |
| `CouponController` | 쿠폰 생성 및 발급 HTTP 엔드포인트 제공 |
| `CouponService` | 쿠폰 생성, Redis 락 획득과 트랜잭션 실행 조정 |
| `RedisCouponIssueLock` | 쿠폰 코드별 Redisson 락 획득과 안전한 해제 |
| `TransactionalCouponIssuer` | 중복 확인, 수량 증가, 발급 저장을 단일 DB 트랜잭션으로 처리 |
| `Coupon` | 쿠폰 상태와 발급 수량 보유, 한도 검증 및 수량 증가 |
| `CouponIssue` | 특정 회원에게 발급된 쿠폰과 발급/만료 정보 보유 |
| `CouponRepository` | 발급 가능한 쿠폰을 일반 JPA 조회로 조회 |
| `CouponIssueRepository` | 발급 내역 저장 및 회원 중복 발급 확인 |
| `ApiExceptionHandler` | 쿠폰 발급 도메인 예외를 HTTP 오류 응답으로 변환 |

## 5. 데이터 모델

### `coupons`

| 필드 | 타입 개념 | 제약 및 의미 |
| --- | --- | --- |
| `id` | Long | PK, 자동 증가 |
| `name` | String | 필수, 쿠폰명 |
| `code` | String | 필수, 유일 |
| `maxIssuedCount` | int | 최대 발급 수량 |
| `issuedCount` | int | 현재 발급 수량, 초기값 0 |
| `startAt` | LocalDateTime | 발급 시작 시각 |
| `endAt` | LocalDateTime | 발급 종료 시각 |
| `status` | CouponStatus | `ACTIVE`, `INACTIVE`, `EXPIRED` |

### `coupon_issues`

| 필드 | 타입 개념 | 제약 및 의미 |
| --- | --- | --- |
| `id` | Long | PK, 자동 증가 |
| `coupon_id` | Long | `coupons` 참조, 필수 |
| `member_id` | Long | 회원 식별자, 필수 |
| `status` | CouponIssueStatus | `ACTIVE`, `USED`, `EXPIRED` |
| `issuedAt` | LocalDateTime | 발급 시각 |
| `expiredAt` | LocalDateTime | 발급 시각부터 30일 뒤 |

`coupon_id`와 `member_id` 조합에는 `uk_coupon_issue_coupon_member` 유니크 제약이 있다. 애플리케이션 중복 검사와 별개로 DB에서도 같은 회원의 동일 쿠폰 중복 발급을 차단한다.

## 6. 핵심 발급 흐름

`CouponService.issue(code, memberId)`는 다음 순서로 실행된다.

1. 쿠폰 코드를 trim 및 대문자로 정규화한다.
2. `coupon:issue:lock:{code}` Redis 락을 획득할 때까지 대기한다.
3. `TransactionalCouponIssuer`가 발급 가능한 쿠폰을 일반 조회한다.
4. 같은 회원의 중복 발급 여부를 확인한다.
5. `Coupon.issue()`가 최대 발급 수량을 검증하고 발급 수를 1 증가시킨다.
6. 만료 시각이 30일 뒤인 `CouponIssue`를 저장하고 DB 트랜잭션을 커밋한다.
7. 트랜잭션 메서드가 반환된 후 Redis 락을 해제한다.

Redis 락은 같은 쿠폰에 대한 발급 요청을 직렬화한다. 서로 다른 쿠폰은 별도 키를 사용한다. Redis 연결 실패나 락 획득 timeout에서는 락 없이 발급하지 않는다.

## 7. API

기본 서버 포트는 Spring Boot 기본값인 `8080`이다.

### 쿠폰 생성

```http
POST /coupons
Content-Type: application/json
```

요청 예시:

```json
{
  "name": "가입 쿠폰",
  "code": "WELCOME",
  "maxIssuedCount": 100,
  "startAt": "2026-07-13T00:00:00",
  "endAt": "2026-12-31T23:59:59"
}
```

검증 규칙:

- `name`, `code`: 빈 값 불가
- `maxIssuedCount`: 1 이상
- `startAt`, `endAt`: 필수
- `endAt`: 요청 시점보다 미래이며 `startAt`보다 이후

성공 응답: `201 Created`

```json
{
  "couponId": 1,
  "code": "WELCOME"
}
```

### 쿠폰 발급

```http
POST /coupons/{code}/issues
Content-Type: application/json
```

요청 예시:

```json
{
  "memberId": 1
}
```

`memberId`는 필수이며 양수여야 한다.

성공 응답: `201 Created`

```json
{
  "couponIssueId": 1,
  "memberId": 1
}
```

### 발급 오류

오류 응답 형식:

```json
{
  "code": "ALREADY_ISSUED",
  "message": "이미 발급받은 쿠폰입니다."
}
```

| 코드 | HTTP 상태 | 발생 조건 |
| --- | --- | --- |
| `COUPON_NOT_FOUND` | `404 Not Found` | 코드가 없거나, 비활성 상태거나, 발급 기간 밖인 경우 |
| `ALREADY_ISSUED` | `409 Conflict` | 같은 회원이 같은 쿠폰을 이미 발급받은 경우 |
| `ISSUE_LIMIT_EXCEEDED` | `409 Conflict` | 최대 발급 수량에 도달한 경우 |
| `LOCK_SERVICE_UNAVAILABLE` | `503 Service Unavailable` | Redis 연결 또는 락 처리에 실패한 경우 |

요청 DTO 검증 실패는 Spring MVC 기본 오류 처리 경로를 사용한다.

## 8. 실행 방법

### 사전 요구사항

- Java 17 JDK
- Docker 및 Docker Compose

### MySQL과 Redis 실행

```bash
docker compose up -d mysql redis
```

기본 로컬 DB 설정:

| 항목 | 값 |
| --- | --- |
| 호스트 | `localhost:3306` |
| 데이터베이스 | `couponlabs` |
| 사용자 | `couponlabs` |
| 비밀번호 | `couponlabs` |

### 애플리케이션 실행

```bash
./gradlew bootRun
```

DB와 Redis 접속 정보는 환경 변수로 재정의할 수 있다.

```bash
DB_URL='jdbc:mysql://localhost:3306/couponlabs' \
DB_USERNAME='couponlabs' \
DB_PASSWORD='couponlabs' \
REDIS_ADDRESS='redis://localhost:6379' \
./gradlew bootRun
```

개발 설정은 `spring.jpa.hibernate.ddl-auto=update`를 사용하므로 실행 시 엔티티 기준으로 스키마를 갱신한다.

## 9. 테스트

```bash
./gradlew test
```

통합 테스트는 Testcontainers로 MySQL 8.4.8과 Redis 8.6.1 컨테이너를 실행하며 다음 동작을 검증한다.

- 정상 쿠폰 발급과 발급 수 증가
- 같은 회원의 중복 발급 거부
- 최대 수량 초과 발급 거부
- 동시 요청에서 최대 발급 수량 정합성
- 같은 회원의 동시 요청 중복 방지
- 서로 다른 쿠폰의 독립적인 락 처리
- 트랜잭션 실패 후 락 해제
- Redis 연결 장애 시 fail-closed 처리

테스트 실행에는 Docker 데몬이 필요하다.

## 10. 현재 구현 제약

- 쿠폰 조회, 수정, 비활성화 API가 없다.
- 발급 쿠폰 사용 및 취소 API가 없다.
- `CouponStatus.EXPIRED`, `CouponIssueStatus.USED`, `CouponIssueStatus.EXPIRED`로 전환하는 로직이 없다.
- 발급 쿠폰 만료 기간은 30일로 코드에 고정되어 있다.
- 회원은 별도 엔티티가 아니라 `memberId` 값으로만 표현된다.
- API 인증과 인가가 없다.
- API 문서 자동화와 DB 마이그레이션 도구가 없다.
- 쿠폰 코드 중복 생성 등 DB 제약 위반을 명시적 API 오류로 변환하지 않는다.
- Redis 장애나 네트워크 분리 상황의 최종 DB 방어를 위한 조건부 UPDATE 또는 낙관적 락이 없다.
- 운영 프로필과 관측성 설정이 없다.

## 11. 설정 요약

`src/main/resources/application.properties`의 주요 설정:

| 설정 | 값 또는 기본값 |
| --- | --- |
| `spring.application.name` | `couponlabs` |
| `spring.datasource.url` | `jdbc:mysql://localhost:3306/couponlabs?serverTimezone=UTC&characterEncoding=UTF-8` |
| `spring.datasource.username` | `couponlabs` |
| `spring.datasource.password` | `couponlabs` |
| `spring.jpa.hibernate.ddl-auto` | `update` |
| `spring.jpa.open-in-view` | `false` |
| `redis.address` | `redis://localhost:6379` |
| `server.tomcat.max-connections` | `12000` |
| `server.tomcat.accept-count` | `2000` |
