package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@SpringBootTest
@Testcontainers
class CouponServiceTest {

    @Container
    @ServiceConnection
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.8");

    @Autowired CouponService couponService;
    @Autowired CouponRepository couponRepository;
    @Autowired CouponIssueRepository couponIssueRepository;

    @BeforeEach
    void setUp() {
        couponIssueRepository.deleteAll();
        couponRepository.deleteAll();
    }

    @Test
    void issuesCoupon() {
        createCoupon(2);

        CouponIssue issue = couponService.issue("WELCOME", 1L);

        assertThat(issue.getId()).isNotNull();
        assertThat(couponRepository.findAll().get(0).getIssuedCount()).isEqualTo(1);
    }

    @Test
    void rejectsDuplicateIssueForSameMember() {
        createCoupon(1);
        couponService.issue("WELCOME", 1L);

        assertThatThrownBy(() -> couponService.issue("WELCOME", 1L))
            .isInstanceOfSatisfying(CouponIssueException.class, exception ->
                assertThat(exception.getError()).isEqualTo(CouponIssueError.ALREADY_ISSUED));
        assertThat(couponIssueRepository.count()).isEqualTo(1);
        assertThat(couponRepository.findAll().get(0).getIssuedCount()).isEqualTo(1);
    }

    @Test
    void rejectsIssueBeyondLimit() {
        createCoupon(1);
        couponService.issue("WELCOME", 1L);

        assertThatThrownBy(() -> couponService.issue("WELCOME", 2L))
            .isInstanceOf(CouponIssueException.class)
            .hasMessage("쿠폰 발급 한도를 초과했습니다.");
    }

    private void createCoupon(int maxIssuedCount) {
        LocalDateTime now = LocalDateTime.now();
        couponService.create(new CreateCouponRequest(
            "가입 쿠폰", "WELCOME", maxIssuedCount, now.minusMinutes(1), now.plusDays(1)));
    }
}
