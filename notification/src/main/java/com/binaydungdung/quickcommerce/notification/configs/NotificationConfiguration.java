package com.binaydungdung.quickcommerce.notification.configs;

import com.binaydungdung.quickcommerce.notification.api.EmailOutbox;
import com.binaydungdung.quickcommerce.notification.email.configs.EmailOutboxProperties;
import com.binaydungdung.quickcommerce.notification.email.configs.EmailProperties;
import com.binaydungdung.quickcommerce.notification.email.repositories.OutboxEmailRepository;
import com.binaydungdung.quickcommerce.notification.email.services.DefaultEmailOutbox;
import com.binaydungdung.quickcommerce.notification.email.services.EmailOutboxBacklog;
import com.binaydungdung.quickcommerce.notification.email.services.EmailOutboxCleanup;
import com.binaydungdung.quickcommerce.notification.email.services.EmailOutboxSender;
import com.binaydungdung.quickcommerce.notification.email.services.EmailSender;
import com.binaydungdung.quickcommerce.notification.email.services.LoggingEmailSender;
import com.binaydungdung.quickcommerce.notification.email.services.SmtpEmailSender;
import com.binaydungdung.quickcommerce.notification.sms.configs.SmsProperties;
import com.binaydungdung.quickcommerce.notification.sms.services.BackgroundSmsSender;
import com.binaydungdung.quickcommerce.notification.sms.services.LoggingSmsSender;
import com.binaydungdung.quickcommerce.notification.sms.services.SmsSender;
import com.binaydungdung.quickcommerce.notification.sms.services.TwilioSmsSender;
import com.binaydungdung.quickcommerce.shared.logging.LogContextTaskDecorator;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.Optional;

@Configuration
@EnableConfigurationProperties({
    EmailProperties.class,
    EmailOutboxProperties.class,
    SmsProperties.class
})
public class NotificationConfiguration {

    /**
     * Logs emails unless notification.email.sender is smtp. Spring Boot builds the JavaMailSender from spring.mail, and
     * without a host it would connect to localhost, so smtp without spring.mail.host stops the app at startup.
     */
    @Bean
    EmailSender emailSender(EmailProperties properties, Optional<JavaMailSenderImpl> mailSender, Clock clock) {
        return switch (properties.sender()) {
            case LOG -> new LoggingEmailSender();
            case SMTP -> new SmtpEmailSender(
                    mailSender.filter(sender -> StringUtils.hasText(sender.getHost()))
                            .orElseThrow(() -> new IllegalStateException(
                                    "notification.email.sender is smtp, so spring.mail.host must be set")),
                    properties.fromAddress(), clock);
        };
    }

    @Bean
    EmailOutbox emailOutbox(OutboxEmailRepository outbox, Clock clock) {
        return new DefaultEmailOutbox(outbox, clock);
    }

    @Bean
    EmailOutboxSender emailOutboxSender(OutboxEmailRepository outbox, EmailSender emailSender,
                                        PlatformTransactionManager transactionManager,
                                        EmailOutboxProperties properties, MeterRegistry meters, Clock clock) {
        return new EmailOutboxSender(outbox, emailSender, new TransactionTemplate(transactionManager),
            properties, meters, clock);
    }

    /** Checks on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    EmailOutboxBacklog emailOutboxBacklog(OutboxEmailRepository outbox, MeterRegistry meters, Clock clock) {
        return new EmailOutboxBacklog(outbox, meters, clock);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    EmailOutboxCleanup emailOutboxCleanup(OutboxEmailRepository outbox, EmailOutboxProperties properties, Clock clock) {
        return new EmailOutboxCleanup(outbox, properties.cleanup().keepFor(), properties.cleanup().batchSize(), clock);
    }

    /** Logs SMS unless notification.sms.sender is twilio. */
    @Bean
    SmsSender smsSender(SmsProperties properties, RestClient.Builder restClients) {
        return switch (properties.sender()) {
            case LOG -> new LoggingSmsSender();
            case TWILIO -> TwilioSmsSender.create(restClients, properties.twilio());
        };
    }

    /**
     * The SMS get their own small pool, so slow SMS never hold the threads other background work runs on. The pool is
     * not a bean of its own, because any executor bean would stop Spring Boot from making its default one. On shutdown
     * the pool stops taking new SMS and waits a few seconds for the ones already queued. Each SMS is sent with the log
     * context of the request that asked for it, so its log lines carry that request's trace id.
     */
    @Bean(destroyMethod = "shutdown")
    BackgroundSmsSender backgroundSmsSender(SmsSender smsSender, SmsProperties properties, MeterRegistry meters) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("sms-");
        executor.setCorePoolSize(properties.threads());
        executor.setMaxPoolSize(properties.threads());
        executor.setQueueCapacity(properties.queueSize());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.setTaskDecorator(new LogContextTaskDecorator());
        executor.initialize();
        return new BackgroundSmsSender(smsSender, executor, meters);
    }
}
