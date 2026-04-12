package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazz.couponlabs.IntegrationTestSupport;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CouponServiceTest extends IntegrationTestSupport {

    @Autowired CouponService couponService;
    @Autowired CouponRepository couponRepository;
    @Autowired CouponIssueRepository couponIssueRepository;
    @Autowired CouponStock couponStock;
    @Autowired DataSource dataSource;

    @BeforeEach
    void setUp() {
        couponIssueRepository.deleteAll();
        couponRepository.deleteAll();
    }

    @Test
    void createsStockAndIssuesCoupon() {
        Coupon coupon = createCoupon(2);

        CouponIssue issue = couponService.issue(" welcome ", 1L);

        assertThat(issue.getId()).isNotNull();
        assertThat(coupon.getCode()).isEqualTo("WELCOME");
        assertThat(couponStock.getRemaining(coupon.getId())).isEqualTo(1);
        assertThat(couponIssueRepository.count()).isEqualTo(1);
    }

    @Test
    void rejectsDuplicateIssueForSameMember() {
        Coupon coupon = createCoupon(1);
        couponService.issue("WELCOME", 1L);

        assertThatThrownBy(() -> couponService.issue("WELCOME", 1L))
            .isInstanceOfSatisfying(CouponIssueException.class,
                exception -> assertThat(exception.getError())
                    .isEqualTo(CouponIssueError.ALREADY_ISSUED));
        assertThat(couponStock.getRemaining(coupon.getId())).isZero();
        assertThat(couponIssueRepository.count()).isEqualTo(1);
    }

    @Test
    void rejectsIssueBeyondLimitWithoutWritingIssue() {
        Coupon coupon = createCoupon(1);
        couponService.issue("WELCOME", 1L);

        assertThatThrownBy(() -> couponService.issue("WELCOME", 2L))
            .isInstanceOfSatisfying(CouponIssueException.class,
                exception -> assertThat(exception.getError())
                    .isEqualTo(CouponIssueError.ISSUE_LIMIT_EXCEEDED));
        assertThat(couponStock.getRemaining(coupon.getId())).isZero();
        assertThat(couponIssueRepository.count()).isEqualTo(1);
    }

    @Test
    void rejectsIssueWhenStockIsMissing() {
        Coupon coupon = createCoupon(1);
        couponStock.delete(coupon.getId());

        assertThatThrownBy(() -> couponService.issue("WELCOME", 1L))
            .isInstanceOfSatisfying(CouponIssueException.class,
                exception -> assertThat(exception.getError())
                    .isEqualTo(CouponIssueError.STOCK_SERVICE_UNAVAILABLE));
        assertThat(couponIssueRepository.count()).isZero();
    }

    @Test
    void couponTableDoesNotHaveIssuedCountColumn() throws Exception {
        try (var connection = dataSource.getConnection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            try (ResultSet columns = metadata.getColumns(
                connection.getCatalog(), null, "coupons", "issued_count")) {
                assertThat(columns.next()).isFalse();
            }
        }
    }

    private Coupon createCoupon(int maxIssuedCount) {
        LocalDateTime now = LocalDateTime.now();
        return couponService.create(new CreateCouponRequest(
            "가입 쿠폰", "WELCOME", maxIssuedCount,
            now.minusMinutes(1), now.plusDays(1)));
    }
}
