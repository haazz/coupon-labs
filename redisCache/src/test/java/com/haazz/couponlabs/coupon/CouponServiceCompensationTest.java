package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CouponServiceCompensationTest {

    CouponRepository couponRepository = mock(CouponRepository.class);
    TransactionalCouponCreator creator = mock(TransactionalCouponCreator.class);
    TransactionalCouponIssuer issuer = mock(TransactionalCouponIssuer.class);
    CouponStock couponStock = mock(CouponStock.class);
    Clock clock = Clock.fixed(Instant.parse("2026-07-15T00:00:00Z"), ZoneOffset.UTC);
    CouponService service = new CouponService(
        couponRepository, creator, issuer, couponStock, clock);
    Coupon coupon = mock(Coupon.class);

    @Test
    void releasesStockAfterDatabaseRollback() {
        when(couponRepository.findIssuableByCode("WELCOME",
            java.time.LocalDateTime.ofInstant(clock.instant(), clock.getZone())))
            .thenReturn(Optional.of(coupon));
        when(coupon.getId()).thenReturn(1L);
        when(couponStock.acquire(1L, 2L)).thenReturn(CouponStockAcquisition.ACQUIRED);
        RuntimeException failure = new RuntimeException("database failure");
        when(issuer.issue(1L, 2L, java.time.LocalDateTime.ofInstant(
            clock.instant(), clock.getZone()))).thenThrow(failure);

        assertThatThrownBy(() -> service.issue(" welcome ", 2L)).isSameAs(failure);

        verify(couponStock).release(1L, 2L);
    }
}
