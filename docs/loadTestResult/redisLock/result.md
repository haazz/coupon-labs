# redisLock 부하 테스트 결과

| 항목 | 값 |
| --- | --- |
| 실행 위치 | macOS k6 -> Linux `192.168.0.57:8080` |
| 부하 패턴 | 10분 동안 0 -> 10,000 VU |
| 총 HTTP 요청 | 160,838 |
| 평균 요청률 | 255.08 req/s |
| HTTP 실패율 | 76.40% |
| 평균 응답 시간 | 16,007.24 ms |
| p95 응답 시간 | 59,996.31 ms |
| 최대 응답 시간 | 61,654.84 ms |
| DB 발급 건수 | 59,710 |
| DB 중복 회원 | 0 |
| DB 일관성 | 정상 |

[k6 결과 대시보드](./k6Dashboard.html)

원시 결과는 `k6Summary.json`, `k6.log`, `app.log`, `dbResult.json`, `serverMetrics.json`에 저장했다.
