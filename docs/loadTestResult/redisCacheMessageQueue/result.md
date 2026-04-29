# redisCacheMessageQueue 부하 테스트 결과

| 항목 | 값 |
| --- | --- |
| 실행 위치 | macOS k6 -> Linux `192.168.0.57:8080` |
| 부하 패턴 | 10분 동안 0 -> 10,000 VU |
| Kafka 파티션 / Consumer | 12 / 12 |
| 총 HTTP 요청 | 1,338,698 |
| API 수락 | 1,338,031 |
| 평균 요청률 | 2,181.97 req/s |
| HTTP 실패율 | 0.05% |
| 평균 응답 시간 | 1,447.25 ms |
| p95 응답 시간 | 2,608.14 ms |
| 최대 응답 시간 | 6,024.34 ms |
| 무실패 연속 10초 최대 API TPS | 9,733.8 TPS |
| DB 발급 건수 | 1,338,031 |
| 전체 DB 반영률 | 324.45 issues/s |
| HTTP 종료 후 drain 시간 | 3,510.42초 (약 58분 30초) |
| 최종 Consumer lag | 0 |
| DLT 메시지 | 0 |
| Redis 예약 회원 | 1,338,031 |
| DB 중복 회원 | 0 |
| 최종 일관성 | 정상 |
| k6 종료 코드 | 0 |

[k6 결과 대시보드](./k6Dashboard.html)

`202 Accepted`는 Redis 선점과 Kafka broker 접수를 의미하며 DB 저장 완료를 의미하지 않는다. API는 평균 2,181.97 req/s로 요청을 수락했지만 Consumer의 DB 저장 처리량이 더 낮아 테스트 종료 직후 약 116만 건의 lag가 남았고, lag 0까지 약 58분 30초가 추가로 필요했다.

최종적으로 API 수락 수, Kafka 메시지 수, Redis 회원 수와 DB 발급 행 수가 모두 1,338,031건으로 일치했다. DLT와 중복 발급은 0건이다.

원시 결과는 `k6Summary.json`, `k6.log`, `app.log.gz`, `dbResult.json`, `kafkaResult.json`, `serverMetrics.json`, `exitCode.txt`에 저장했다.
