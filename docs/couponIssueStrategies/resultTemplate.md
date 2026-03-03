# 쿠폰 발급 최대 TPS 부하 테스트 결과

## 실행 요약

| 항목 | 결과 |
| --- | --- |
| 전략 |  |
| Run ID |  |
| 실행 시간 |  |
| 최대 처리량(max throughput) |  TPS |
| 최대 지속 가능 쿠폰 발급 TPS |  TPS |
| 포화 시작점 |  RPS |
| 평균 latency |  |
| p95 latency |  |
| p99 latency |  |
| 총 요청 |  |
| 성공한 쿠폰 발급 |  |
| HTTP 실패 |  |
| Dropped iterations |  |
| DB 정합성 |  |

[k6 상세 대시보드](./k6Dashboard.html)

## 단계별 결과

| 목표 RPS | 발급 TPS | 평균 latency | p90 | p95 | p99 | 최대 latency | HTTP 실패 | dropped iterations | 최대 VU |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 10 |  |  |  |  |  |  |  |  |  |
| 20 |  |  |  |  |  |  |  |  |  |
| 30 |  |  |  |  |  |  |  |  |  |
| 40 |  |  |  |  |  |  |  |  |  |
| 50 |  |  |  |  |  |  |  |  |  |
| 60 |  |  |  |  |  |  |  |  |  |
| 80 |  |  |  |  |  |  |  |  |  |
| 100 |  |  |  |  |  |  |  |  |  |

## 서버 지표

| 목표 RPS | CPU | 메모리 | JVM heap | GC pause | Tomcat thread | Hikari active | DB lock wait | Redis latency |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 10 |  |  |  |  |  |  |  |  |
| 20 |  |  |  |  |  |  |  |  |
| 30 |  |  |  |  |  |  |  |  |
| 40 |  |  |  |  |  |  |  |  |
| 50 |  |  |  |  |  |  |  |  |
| 60 |  |  |  |  |  |  |  |  |
| 80 |  |  |  |  |  |  |  |  |
| 100 |  |  |  |  |  |  |  |  |

## DB 검증

| 항목 | 값 |
| --- | ---: |
| `max_issued_count` |  |
| `issued_count` |  |
| `coupon_issue_count` |  |
| `unique_member_count` |  |
| `duplicate_count` |  |

## 판정

- 최대 지속 가능 TPS:
- 포화 원인:
- DB 정합성:
