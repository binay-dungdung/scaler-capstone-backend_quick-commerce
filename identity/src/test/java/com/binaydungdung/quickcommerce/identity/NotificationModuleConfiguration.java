package com.binaydungdung.quickcommerce.identity;

import com.binaydungdung.quickcommerce.notification.configs.NotificationConfiguration;
import com.binaydungdung.quickcommerce.notification.email.models.OutboxEmail;
import com.binaydungdung.quickcommerce.notification.email.repositories.OutboxEmailRepository;
import com.binaydungdung.quickcommerce.shared.persistence.FlywayConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Registration, password reset and OTP login queue emails and SMS through the notification module, so the tests that
 * start the whole identity app start it too. The server finds both modules on its own, because its app class sits
 * above every module's package. Kept out of IdentityTestApplication, so slice tests such as @WebMvcTest and
 * @DataJpaTest leave it out.
 */
@Configuration
@Import({NotificationConfiguration.class, FlywayConfiguration.class})
@EntityScan(basePackageClasses = {IdentityTestApplication.class, OutboxEmail.class})
@EnableJpaRepositories(basePackageClasses = {IdentityTestApplication.class, OutboxEmailRepository.class})
class NotificationModuleConfiguration {
}
