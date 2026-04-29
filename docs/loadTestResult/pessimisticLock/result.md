# pessimisticLock 부하 테스트 결과

| 항목 | 값 |
| --- | --- |
| 실행 위치 | macOS k6 -> Linux `192.168.0.57:8080` |
| 부하 패턴 | 10분 동안 0 -> 10,000 VU |
| 총 HTTP 요청 | 101,374 |
| 평균 요청률 | 160.77 req/s |
| HTTP 실패율 | 53.43% |
| 평균 응답 시간 | 25,262.71 ms |
| p95 응답 시간 | 59,998.85 ms |
| 최대 응답 시간 | 60,346.70 ms |
| DB 발급 건수 | 65,520 |
| DB 중복 회원 | 0 |
| DB 일관성 | 정상 |

[k6 결과 대시보드](./k6Dashboard.html)

원시 결과는 `k6Summary.json`, `k6.log`, `app.log`, `dbResult.json`, `serverMetrics.json`에 저장했다.
