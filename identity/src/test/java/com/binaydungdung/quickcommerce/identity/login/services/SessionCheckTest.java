package com.binaydungdung.quickcommerce.identity.login.services;

import com.binaydungdung.quickcommerce.identity.login.repositories.SessionRepository;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SessionCheckTest {

    private final SessionRepository sessions = mock(SessionRepository.class);
    private final SessionStatusCache cache = mock(SessionStatusCache.class);
    private final SessionCheck check = new SessionCheck(sessions, cache);
    private final UUID sessionId = UUID.randomUUID();

    @Test
    void isActiveWhenCacheSaysActiveShouldNotAskDatabase() {
        when(cache.status(sessionId)).thenReturn(SessionStatusCache.Status.ACTIVE);

        assertThat(check.isActive(sessionId)).isTrue();
        verifyNoInteractions(sessions);
    }

    @Test
    void isActiveWhenCacheSaysEndedShouldNotAskDatabase() {
        when(cache.status(sessionId)).thenReturn(SessionStatusCache.Status.ENDED);

        assertThat(check.isActive(sessionId)).isFalse();
        verifyNoInteractions(sessions);
    }

    @Test
    void isActiveWhenCacheHasNoAnswerAndSessionIsActiveShouldRememberActive() {
        when(cache.status(sessionId)).thenReturn(SessionStatusCache.Status.UNKNOWN);
        when(sessions.isActive(sessionId)).thenReturn(true);

        assertThat(check.isActive(sessionId)).isTrue();
        verify(cache).rememberActive(sessionId);
        verify(cache, never()).rememberEnded(any());
    }

    @Test
    void isActiveWhenCacheHasNoAnswerAndSessionHasEndedShouldRememberEnded() {
        when(cache.status(sessionId)).thenReturn(SessionStatusCache.Status.UNKNOWN);
        when(sessions.isActive(sessionId)).thenReturn(false);

        assertThat(check.isActive(sessionId)).isFalse();
        verify(cache).rememberEnded(sessionId);
        verify(cache, never()).rememberActive(any());
    }
}
