// Thin HTTP helpers: JSON bodies, bearer tokens, a client IP per virtual user, and a "name" tag per endpoint so
// results group by route instead of by every product id.
import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
import { BASE_URL } from './config.js';

// Statuses that are a normal answer for a request, not a failure (http_req_failed counts everything else)
const OK = http.expectedStatuses({ min: 200, max: 299 });

/**
 * The app sits behind a load balancer in production and reads the client IP from X-Forwarded-For when the request
 * comes from a trusted proxy (TRUSTED_PROXIES, 127.0.0.1 by default). Each virtual user acts as its own phone on a
 * carrier network, so per-IP rate limits see many clients, as they would in production, instead of one machine.
 */
export function clientIp(seed) {
    const n = seed === undefined ? exec.vu.idInTest : seed;
    return `100.${64 + ((n >> 16) & 63)}.${(n >> 8) & 255}.${n & 255}`;
}

export function request(method, path, options = {}) {
    const { body, rawBody, headers: extra, token, name, kind, expected, ip, query } = options;
    const headers = {
        Accept: 'application/json',
        'X-Forwarded-For': ip || clientIp(),
        ...extra,
    };
    if (body !== undefined || rawBody !== undefined) {
        headers['Content-Type'] = 'application/json';
    }
    if (token) {
        headers.Authorization = `Bearer ${token}`;
    }
    const url = BASE_URL + path + (query ? `?${toQuery(query)}` : '');
    const payload = rawBody !== undefined ? rawBody : body === undefined ? null : JSON.stringify(body);
    return http.request(method, url, payload, {
        headers,
        tags: { name: name || `${method} ${path}`, kind: kind || (method === 'GET' ? 'read' : 'write') },
        responseCallback: expected ? http.expectedStatuses(...expected) : OK,
    });
}

export const get = (path, options) => request('GET', path, options);
export const post = (path, body, options = {}) => request('POST', path, { ...options, body });
export const put = (path, body, options = {}) => request('PUT', path, { ...options, body });
export const del = (path, options) => request('DELETE', path, options);

/** Checks the status, records the check, and returns the parsed body (or null). */
export function expectStatus(response, statuses, label) {
    const wanted = Array.isArray(statuses) ? statuses : [statuses];
    const ok = check(response, { [`${label} answers ${wanted.join(' or ')}`]: (r) => wanted.includes(r.status) });
    if (!ok && __ENV.DEBUG) {
        console.warn(`${label}: ${response.status} ${response.body && response.body.substring(0, 300)}`);
    }
    return ok ? json(response) : null;
}

export function json(response) {
    if (!response.body || response.body.length === 0) {
        return null;
    }
    try {
        return response.json();
    } catch (e) {
        return null;
    }
}

/** The "code" of a problem answer, such as STORE_BUSY. */
export function problemCode(response) {
    const body = json(response);
    return body && body.code ? body.code : null;
}

function toQuery(query) {
    return Object.keys(query)
        .filter((key) => query[key] !== undefined && query[key] !== null)
        .map((key) => `${encodeURIComponent(key)}=${encodeURIComponent(query[key])}`)
        .join('&');
}
