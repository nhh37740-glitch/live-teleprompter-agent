package com.teleprompter.pipeline;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicsConfig {

    @Bean
    public NewTopic liveSnapshotInTopic() {
        return TopicBuilder.name(KafkaTopics.LIVE_SNAPSHOT_IN).partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic liveInteractionOutTopic() {
        return TopicBuilder.name(KafkaTopics.LIVE_INTERACTION_OUT)
                .partitions(1)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic liveAdviceOutTopic() {
        return TopicBuilder.name(KafkaTopics.LIVE_ADVICE_OUT).partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic livePromptOutTopic() {
        return TopicBuilder.name(KafkaTopics.LIVE_PROMPT_OUT).partitions(1).replicas(1).build();
    }
}
