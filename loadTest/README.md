# k6 쿠폰 발급 부하 테스트

10분 동안 VU를 0에서 10,000까지 선형으로 증가시킨다. 테스트를 시작할 때 쿠폰을 하나 만들고, 각 반복에서 서로 다른 회원 ID로 해당 쿠폰의 발급 API를 호출한다.

```bash
k6 run loadTest/couponIssue.js
```

Docker Compose로 실행할 수도 있다.

```bash
docker compose -f pessimisticLock/compose.yaml --profile load-test run --rm k6
docker compose -f redisLock/compose.yaml --profile load-test run --rm k6
docker compose -f conditionalUpdate/compose.yaml --profile load-test run --rm k6
docker compose -f redisCache/compose.yaml --profile load-test run --rm k6
```

기본 대상은 `http://localhost:8080`이며 Docker Compose에서는 `http://host.docker.internal:8080`이다. 다른 서버를 테스트하려면 `BASE_URL`을 지정한다.

```bash
BASE_URL=http://192.168.0.23:8080 k6 run loadTest/couponIssue.js
```

10,000 VU는 k6 실행기에 많은 CPU, 메모리, 네트워크 자원을 요구한다. 애플리케이션의 커넥션 풀과 OS 파일 디스크립터 한도도 함께 확인한다.
