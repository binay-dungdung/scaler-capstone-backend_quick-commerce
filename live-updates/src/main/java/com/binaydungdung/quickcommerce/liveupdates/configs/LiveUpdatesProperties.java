package com.binaydungdung.quickcommerce.liveupdates.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * How the live update streams behave on one server.
 *
 * <ul>
 *   <li>heartbeatInterval: how long a stream may go without a message before it gets a comment line, so proxies do
 *       not close it as idle and a client that went away is found. Below nginx's 60 second read timeout.</li>
 *   <li>maxStreamDuration: the longest a stream stays open; the client then reconnects and gets a fresh snapshot. A
 *       stream also ends when the caller's access token expires, so the token is checked again on reconnect.</li>
 *   <li>maxStreams: open streams on this server, kept below Tomcat's 8192 connections so normal requests still get
 *       in.</li>
 *   <li>maxStreamsPerAccount: open streams of one account on this server, enough for a few devices and tabs.</li>
 *   <li>queueSize: updates waiting to be written to one stream. A client that falls this far behind is cut off; it
 *       reconnects and starts again from a snapshot.</li>
 *   <li>senderThreads: threads that write updates to streams, so a slow client never holds up the Kafka consumer.</li>
 *   <li>reconnectDelay: how long a client waits before reconnecting, told to each client with a random part of up to
 *       the same again, so clients cut off together do not all come back at once.</li>
 * </ul>
 */
@ConfigurationProperties("live-updates")
public record LiveUpdatesProperties(Duration heartbeatInterval, Duration maxStreamDuration, Integer maxStreams,
                                    Integer maxStreamsPerAccount, Integer queueSize, Integer senderThreads,
                                    Duration reconnectDelay) {

    public LiveUpdatesProperties {
        heartbeatInterval = heartbeatInterval == null ? Duration.ofSeconds(15) : heartbeatInterval;
        maxStreamDuration = maxStreamDuration == null ? Duration.ofMinutes(30) : maxStreamDuration;
        maxStreams = maxStreams == null ? 5000 : maxStreams;
        maxStreamsPerAccount = maxStreamsPerAccount == null ? 5 : maxStreamsPerAccount;
        queueSize = queueSize == null ? 100 : queueSize;
        senderThreads = senderThreads == null ? 8 : senderThreads;
        reconnectDelay = reconnectDelay == null ? Duration.ofSeconds(3) : reconnectDelay;
        if (heartbeatInterval.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("live-updates.heartbeat-interval must be at least 1 second");
        }
        if (maxStreamDuration.compareTo(Duration.ofMinutes(1)) < 0) {
            throw new IllegalArgumentException("live-updates.max-stream-duration must be at least 1 minute");
        }
        if (maxStreams < 1) {
            throw new IllegalArgumentException("live-updates.max-streams must be at least 1");
        }
        if (maxStreamsPerAccount < 1) {
            throw new IllegalArgumentException("live-updates.max-streams-per-account must be at least 1");
        }
        if (queueSize < 10) {
            throw new IllegalArgumentException("live-updates.queue-size must be at least 10");
        }
        if (senderThreads < 1) {
            throw new IllegalArgumentException("live-updates.sender-threads must be at least 1");
        }
        if (reconnectDelay.isNegative() || reconnectDelay.isZero()) {
            throw new IllegalArgumentException("live-updates.reconnect-delay must be positive");
        }
    }
}
