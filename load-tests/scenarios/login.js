// Logins from many phones: log in, read the account, refresh the tokens and log out. The password check (BCrypt,
// strength 12) is meant to be slow, so this shows what logins cost the server. Uses the customers the shoppers don't.
import exec from 'k6/execution';
import { get, post, clientIp, expectStatus } from '../lib/api.js';
import { LOGIN_ACCOUNTS, SHOPPERS, customerEmail } from '../lib/config.js';
import { login, refresh } from '../lib/session.js';

export function logins() {
    const number = SHOPPERS + 1 + Math.floor(Math.random() * LOGIN_ACCOUNTS);
    // A new phone each time, so the per-IP login limit (30 a minute) sees what it would in production
    const ip = clientIp(100000 + exec.scenario.iterationInTest);
    const tokens = login(customerEmail(number), ip);
    if (!tokens) {
        return;
    }
    expectStatus(get('/api/v1/accounts/me', { token: tokens.access, ip }), 200, 'my account');
    const fresh = refresh(tokens, ip);
    if (fresh) {
        expectStatus(post('/api/v1/auth/logout', undefined, { token: fresh.access, ip }), 204, 'logout');
    }
}
