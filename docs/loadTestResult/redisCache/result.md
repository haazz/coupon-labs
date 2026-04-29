# redisCache 부하 테스트 결과

| 항목 | 값 |
| --- | --- |
| 실행 위치 | macOS k6 -> Linux `192.168.0.57:8080` |
| 부하 패턴 | 10분 동안 0 -> 10,000 VU |
| 총 HTTP 요청 | 534,812 |
| 평균 요청률 | 848.41 req/s |
| HTTP 실패율 | 0.19% |
| 평균 응답 시간 | 5,789.09 ms |
| p95 응답 시간 | 11,269.27 ms |
| 최대 응답 시간 | 36,321.84 ms |
| DB 발급 행 | 535,271 |
| Redis 발급 수 | 535,271 |
| DB 중복 회원 | 0 |
| DB/Redis 일관성 | 정상 |

[k6 결과 대시보드](./k6Dashboard.html)

테스트 종료 시 진행 중이던 요청이 서버에서 추가 완료되어 DB 발급 행은 k6 완료 iteration보다 많다. 원시 결과는 `k6Summary.json`, `k6.log`, `app.log`, `dbResult.json`, `serverMetrics.json`에 저장했다.
