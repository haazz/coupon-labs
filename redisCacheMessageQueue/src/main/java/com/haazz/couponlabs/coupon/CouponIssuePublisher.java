package com.haazz.couponlabs.coupon;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.common.errors.AuthenticationException;
import org.apache.kafka.common.errors.AuthorizationException;
import org.apache.kafka.common.errors.InvalidTopicException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.errors.UnsupportedVersionException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class CouponIssuePublisher {

    private final KafkaTemplate<String, CouponIssueRequested> kafkaTemplate;
    private final String topic;
    private final Duration publishTimeout;

    public CouponIssuePublisher(KafkaTemplate<String, CouponIssueRequested> kafkaTemplate,
                                @Value("${coupon.issue.topic}") String topic,
                                @Value("${coupon.issue.publish-timeout}") Duration publishTimeout) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
        this.publishTimeout = publishTimeout;
    }

    public void publish(CouponIssueRequested event) {
        try {
            kafkaTemplate.send(topic, event.eventId(), event)
                .get(publishTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new CouponMessagePublishException(false, exception);
        } catch (ExecutionException | TimeoutException exception) {
            throw new CouponMessagePublishException(isSerializationFailure(exception), exception);
        } catch (RuntimeException exception) {
            throw new CouponMessagePublishException(isSerializationFailure(exception), exception);
        }
    }

    private boolean isSerializationFailure(Throwable exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof SerializationException
                || cause instanceof AuthenticationException
                || cause instanceof AuthorizationException
                || cause instanceof InvalidTopicException
                || cause instanceof RecordTooLargeException
                || cause instanceof UnsupportedVersionException) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
