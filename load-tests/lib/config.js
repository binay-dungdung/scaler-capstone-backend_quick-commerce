// Settings for every script, read from environment variables (k6 run -e NAME=value, or exported in the shell).

export const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');

// The seed and the tests must agree on these counts (see seed/accounts.sql)
export const PASSWORD = __ENV.LOAD_TEST_PASSWORD || 'load-test-password';
export const EMAIL_DOMAIN = 'load-test.binaydungdung.example';
export const CUSTOMERS = int('CUSTOMERS', 10000);
export const RIDERS = int('RIDERS', 60);
export const STORES = int('STORES', 3);

// The login scenario uses the last LOGIN_ACCOUNTS customers and shoppers the rest, because every login starts a session
// and an account keeps at most 10, so login traffic would otherwise end the shoppers' sessions
export const LOGIN_ACCOUNTS = int('LOGIN_ACCOUNTS', 1000);
export const SHOPPERS = CUSTOMERS - LOGIN_ACCOUNTS;

// Multiplies every arrival rate, to fit the profile to the machine under test
export const SCALE = float('SCALE', 1);

// Simulated rider trip: location updates on the way and the gap between them
export const TRIP_STEPS = int('TRIP_STEPS', 4);
export const TRIP_STEP_SECONDS = float('TRIP_STEP_SECONDS', 2);

export function int(name, fallback) {
    const value = __ENV[name];
    return value === undefined || value === '' ? fallback : parseInt(value, 10);
}

export function float(name, fallback) {
    const value = __ENV[name];
    return value === undefined || value === '' ? fallback : parseFloat(value);
}

export function customerEmail(number) {
    return `customer-${String(number).padStart(6, '0')}@${EMAIL_DOMAIN}`;
}

export function riderEmail(number) {
    return `rider-${String(number).padStart(4, '0')}@${EMAIL_DOMAIN}`;
}

export function operatorEmail(number) {
    return `operator-${String(number).padStart(2, '0')}@${EMAIL_DOMAIN}`;
}

export const ADMIN_EMAIL = `admin@${EMAIL_DOMAIN}`;
