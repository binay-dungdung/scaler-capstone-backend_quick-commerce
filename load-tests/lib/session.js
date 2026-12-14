// Logs a virtual user in once and keeps its tokens: an app user stays logged in, so a shopper pays for the password
// check once, not on every order. The access token lives 15 minutes; it is refreshed a little before that.
import { fail } from 'k6';
import { post, expectStatus } from './api.js';
import { PASSWORD } from './config.js';

const REFRESH_AFTER_MS = 12 * 60 * 1000;

const sessions = {};

export function login(email, ip) {
    const response = post('/api/v1/auth/login', { email, password: PASSWORD },
        { kind: 'login', ip });
    const body = expectStatus(response, 200, 'login');
    return body ? { access: body.accessToken, refresh: body.refreshToken, at: Date.now() } : null;
}

export function refresh(tokens, ip) {
    const response = post('/api/v1/auth/refresh', { refreshToken: tokens.refresh },
        { kind: 'login', ip });
    const body = expectStatus(response, 200, 'refresh');
    return body ? { access: body.accessToken, refresh: body.refreshToken, at: Date.now() } : null;
}

/** An access token for this account, from this virtual user's earlier login when it is still fresh. */
export function tokenFor(email) {
    let tokens = sessions[email];
    if (tokens && Date.now() - tokens.at > REFRESH_AFTER_MS) {
        tokens = refresh(tokens) || login(email);
    }
    if (!tokens) {
        tokens = login(email);
    }
    if (!tokens) {
        fail(`could not log in as ${email}`);
    }
    sessions[email] = tokens;
    return tokens.access;
}

/** Forgets the tokens after a 401, so the next call logs in again. */
export function forget(email) {
    delete sessions[email];
}
