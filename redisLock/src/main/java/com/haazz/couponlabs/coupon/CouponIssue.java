package com.haazz.couponlabs.coupon;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;

@Entity
@Table(name = "coupon_issues", uniqueConstraints =
    @UniqueConstraint(name = CouponIssue.COUPON_MEMBER_UNIQUE_CONSTRAINT,
        columnNames = {"coupon_id", "member_id"}))
public class CouponIssue {

    static final String COUPON_MEMBER_UNIQUE_CONSTRAINT = "uk_coupon_issue_coupon_member";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "coupon_id", nullable = false)
    private Coupon coupon;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CouponIssueStatus status;

    @Column(nullable = false)
    private LocalDateTime issuedAt;

    @Column(nullable = false)
    private LocalDateTime expiredAt;

    protected CouponIssue() {
    }

    public CouponIssue(Coupon coupon, Long memberId, LocalDateTime issuedAt) {
        this.coupon = coupon;
        this.memberId = memberId;
        this.status = CouponIssueStatus.ACTIVE;
        this.issuedAt = issuedAt;
        this.expiredAt = issuedAt.plusDays(30);
    }

    public Long getId() {
        return id;
    }

    public Long getMemberId() {
        return memberId;
    }
}
