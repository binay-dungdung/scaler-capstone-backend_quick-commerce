package com.binaydungdung.quickcommerce.liveupdates.configs;

import com.binaydungdung.quickcommerce.delivery.configs.ConditionalOnTrackingEnabled;
import com.binaydungdung.quickcommerce.liveupdates.events.LiveUpdatesConsumer;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.messaging.api.EventReader;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationPredicate;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.ConsumerAwareRebalanceListener;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.time.Clock;
import java.util.Collection;
import java.util.regex.Pattern;

/**
 * Live updates run where live tracking runs: in the one app by default, and on the tracking server when the main
 * server sets TRACKING_ENABLED=false.
 */
@Configuration
@ConditionalOnTrackingEnabled
@EnableConfigurationProperties(LiveUpdatesProperties.class)
public class LiveUpdatesConfiguration {

    public static final String LISTENER_FACTORY = "liveUpdatesListenerFactory";

    /** The stream paths: every one ends in /updates or /order-updates. */
    static final Pattern STREAM_PATH = Pattern.compile("^/api/v1/.*/(order-)?updates$");

    @Bean
    LiveStreams liveStreams(LiveUpdatesProperties properties, Clock clock, MeterRegistry meters) {
        return new LiveStreams(properties, clock, meters);
    }

    @Bean
    LiveUpdatesConsumer liveUpdatesConsumer(EventReader reader, LiveStreams streams) {
        return new LiveUpdatesConsumer(reader, streams);
    }

    /**
     * Its own listener settings: offsets are never committed (manual acks that never come), a failed message is
     * skipped at once, and the streams are told when the consumer gets or loses its partitions. On getting them, the
     * position of each is looked up before streams are taken, so the first event a stream can miss is one from before
     * it opened.
     */
    @Bean(LISTENER_FACTORY)
    ConcurrentKafkaListenerContainerFactory<String, String> liveUpdatesListenerFactory(
            ConsumerFactory<String, String> consumerFactory, LiveStreams streams) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(new FixedBackOff(0, 0));
        errorHandler.setAckAfterHandle(false);
        factory.setCommonErrorHandler(errorHandler);
        ContainerProperties container = factory.getContainerProperties();
        container.setAckMode(ContainerProperties.AckMode.MANUAL);
        container.setObservationEnabled(true);
        container.setConsumerRebalanceListener(new ConsumerAwareRebalanceListener() {
            @Override
            public void onPartitionsAssigned(Consumer<?, ?> consumer, Collection<TopicPartition> partitions) {
                partitions.forEach(consumer::position);
                streams.updatesFlowing();
            }

            @Override
            public void onPartitionsRevokedBeforeCommit(Consumer<?, ?> consumer,
                                                        Collection<TopicPartition> partitions) {
                if (!partitions.isEmpty()) {
                    streams.updatesStopped();
                }
            }

            @Override
            public void onPartitionsLost(Consumer<?, ?> consumer, Collection<TopicPartition> partitions) {
                streams.updatesStopped();
            }
        });
        return factory;
    }

    /**
     * Leaves the streams out of http.server.requests and tracing: a stream is open for many minutes, and its time
     * would swamp the request latency that the dashboards and alerts watch. The live.* metrics cover them instead.
     */
    @Bean
    ObservationPredicate liveUpdatesObservationPredicate() {
        return (name, context) -> !(context instanceof ServerRequestObservationContext request
                && STREAM_PATH.matcher(request.getCarrier().getRequestURI()).matches());
    }
}
