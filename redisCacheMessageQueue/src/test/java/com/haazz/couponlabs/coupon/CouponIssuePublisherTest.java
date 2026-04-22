package com.haazz.couponlabs.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.common.errors.AuthenticationException;
import org.apache.kafka.common.errors.SerializationException;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.SendResult;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;

@SuppressWarnings("unchecked")
class CouponIssuePublisherTest {

    KafkaTemplate<String, CouponIssueRequested> kafkaTemplate = mock(KafkaTemplate.class);
    CouponIssuePublisher publisher = new CouponIssuePublisher(
        kafkaTemplate, "coupon-issue-requests", Duration.ofMillis(10));
    CouponIssueRequested event = new CouponIssueRequested(
        "event-1", 1L, 2L, LocalDateTime.now());

    @Test
    void loadsBootThreeJsonSerializers() {
        assertThatCode(() -> {
            new JsonSerializer<CouponIssueRequested>();
            new JsonDeserializer<>(CouponIssueRequested.class);
        }).doesNotThrowAnyException();
    }

    @Test
    void classifiesSynchronousSerializationFailureAsNotPublished() {
        when(kafkaTemplate.send("coupon-issue-requests", event.eventId(), event))
            .thenThrow(new SerializationException("invalid event"));

        assertThatThrownBy(() -> publisher.publish(event))
            .isInstanceOfSatisfying(CouponMessagePublishException.class,
                exception -> assertThat(exception.isDefinitelyNotPublished()).isTrue());
    }

    @Test
    void classifiesBrokerAuthenticationRejectionAsNotPublished() {
        CompletableFuture<SendResult<String, CouponIssueRequested>> failed =
            CompletableFuture.failedFuture(
            new AuthenticationException("rejected"));
        when(kafkaTemplate.send("coupon-issue-requests", event.eventId(), event))
            .thenReturn(failed);

        assertThatThrownBy(() -> publisher.publish(event))
            .isInstanceOfSatisfying(CouponMessagePublishException.class,
                exception -> assertThat(exception.isDefinitelyNotPublished()).isTrue());
    }

    @Test
    void keepsReservationWhenBrokerResultTimesOut() {
        when(kafkaTemplate.send("coupon-issue-requests", event.eventId(), event))
            .thenReturn(new CompletableFuture<>());

        assertThatThrownBy(() -> publisher.publish(event))
            .isInstanceOfSatisfying(CouponMessagePublishException.class,
                exception -> assertThat(exception.isDefinitelyNotPublished()).isFalse());
    }
}
