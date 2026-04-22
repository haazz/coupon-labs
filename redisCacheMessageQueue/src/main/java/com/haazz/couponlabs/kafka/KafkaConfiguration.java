package com.haazz.couponlabs.kafka;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration(proxyBeanMethods = false)
public class KafkaConfiguration {

    @Bean
    NewTopic couponIssueTopic(
        @Value("${coupon.issue.topic}") String topic,
        @Value("${coupon.issue.topic-partitions}") int partitions) {
        return TopicBuilder.name(topic).partitions(partitions).replicas(1).build();
    }

    @Bean
    NewTopic couponIssueDltTopic(
        @Value("${coupon.issue.dlt-topic}") String topic,
        @Value("${coupon.issue.topic-partitions}") int partitions) {
        return TopicBuilder.name(topic).partitions(partitions).replicas(1).build();
    }

    @Bean
    CommonErrorHandler couponIssueErrorHandler(
        KafkaTemplate<Object, Object> kafkaTemplate,
        @Value("${coupon.issue.dlt-topic}") String dltTopic) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
            kafkaTemplate, (record, exception) -> new TopicPartition(dltTopic, record.partition()));
        return new DefaultErrorHandler(recoverer, new FixedBackOff(200L, 3L));
    }
}
