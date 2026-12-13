package com.binaydungdung.quickcommerce.configs;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on @Scheduled jobs for the whole app, such as the identity session cleanup. */
@Configuration
@EnableScheduling
public class SchedulingConfiguration {
}