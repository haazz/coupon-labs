# 쿠폰 발급 전략 부하 테스트 비교

동일한 Linux 서버에서 각 시스템을 독립적으로 실행하고, 10분 동안 VU를 0에서 10,000까지 증가시켰다. 각 측정 후 애플리케이션, MySQL, Redis, Kafka 컨테이너와 데이터 볼륨을 모두 제거했다.

| 전략 | 총 요청 | 평균 요청률 | HTTP 실패율 | p95 | 저장된 발급 | 중복 | 무실패 10초 최대 TPS |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| redisCache | 534,812 | 848.41 req/s | 0.19% | 11,269.27 ms | 535,271 | 0 | 1,292.8 |
| pessimisticLock | 101,374 | 160.77 req/s | 53.43% | 59,998.85 ms | 65,520 | 0 | 184.9 |
| redisLock | 160,838 | 255.08 req/s | 76.40% | 59,996.31 ms | 59,710 | 0 | 132.7 |
| conditionalUpdate | 107,090 | 169.76 req/s | 43.23% | 59,997.99 ms | 77,865 | 0 | 196.4 |
| redisCacheMessageQueue | 1,338,698 | 2,181.97 req/s | 0.05% | 2,608.14 ms | 1,338,031 | 0 | 9,733.8 |

무실패 최대 TPS는 1초 단위 시계열에서 `http_req_failed == 0`, `checks == 1`인 연속 10개 구간의 평균이다.

`redisCacheMessageQueue`의 HTTP 성공은 DB 저장 완료가 아닌 Kafka 접수 완료를 의미한다. 최종 DB 저장 처리량은 324.45 issues/s이고 HTTP 종료 후 lag 0까지 약 58분 30초가 걸렸으므로 동기 전략의 TPS와 직접 비교할 수 없다.

- [pessimisticLock 결과](./pessimisticLock/result.md)
- [conditionalUpdate 결과](./conditionalUpdate/result.md)
- [redisLock 결과](./redisLock/result.md)
- [redisCache 결과](./redisCache/result.md)
- [redisCacheMessageQueue 결과](./redisCacheMessageQueue/result.md)
