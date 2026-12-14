package com.binaydungdung.quickcommerce.trackingserver.configs;

import com.binaydungdung.quickcommerce.delivery.controllers.OrderDeliveryController;
import com.binaydungdung.quickcommerce.delivery.controllers.RiderLocationController;
import com.binaydungdung.quickcommerce.delivery.events.RiderLocationConsumer;
import com.binaydungdung.quickcommerce.delivery.models.Delivery;
import com.binaydungdung.quickcommerce.delivery.repositories.DeliveryRepository;
import com.binaydungdung.quickcommerce.delivery.services.DefaultDeliveryTrackingService;
import com.binaydungdung.quickcommerce.delivery.services.DefaultRiderLocationService;
import com.binaydungdung.quickcommerce.identity.login.models.Session;
import com.binaydungdung.quickcommerce.identity.login.repositories.SessionRepository;
import com.binaydungdung.quickcommerce.identity.token.configs.TokenCheckConfiguration;
import com.binaydungdung.quickcommerce.messaging.configs.MessagingConfiguration;
import com.binaydungdung.quickcommerce.messaging.models.OutboxEvent;
import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository;
import com.binaydungdung.quickcommerce.shared.logging.RequestLogFilter;
import com.binaydungdung.quickcommerce.shared.logging.UserLogFilter;
import com.binaydungdung.quickcommerce.shared.web.ApiExceptionHandler;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import java.time.Clock;

/**
 * Everything the tracking server runs, by name: the delivery module's live tracking (riders sending where they are,
 * the consumer group that keeps each rider's last point, and customers following their order), messaging without the
 * outbox jobs, and the access token check against the identity server's key set. Shifts, rider assignment and the
 * rest of deliveries stay on the main server.
 *
 * <p>It reads and writes only the riders' last points in the main server's database, so it does not migrate the
 * tables; Hibernate checks at startup that they look as it expects. The main server must be deployed first.
 */
@Configuration
@EntityScan(basePackageClasses = {Delivery.class, OutboxEvent.class, Session.class})
@EnableJpaRepositories(basePackageClasses = {DeliveryRepository.class, OutboxEventRepository.class,
        SessionRepository.class})
@Import({
        RiderLocationController.class,
        OrderDeliveryController.class,
        RiderLocationConsumer.class,
        DefaultRiderLocationService.class,
        DefaultDeliveryTrackingService.class,
        MessagingConfiguration.class,
        TokenCheckConfiguration.class,
        ApiExceptionHandler.class,
        RequestLogFilter.class,
        UserLogFilter.class
})
public class TrackingServerConfiguration {

    /** The only source of "now" in the server. Tests replace it with a fixed clock. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
