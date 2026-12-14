// The store operator at each dark store: takes every new order, picks it and packs it. Packing hands the order to
// delivery, which assigns a rider. Runs for the whole test, one operator per store.
import { sleep } from 'k6';
import exec from 'k6/execution';
import { get, post, expectStatus } from '../lib/api.js';
import { float, operatorEmail } from '../lib/config.js';
import { forget, tokenFor } from '../lib/session.js';

// Picking and packing take minutes in a real store; here they are squeezed so orders keep moving
const PICK_SECONDS = float('PICK_SECONDS', 2);
const IDLE_SECONDS = 1;

export function fulfil(data, runSeconds) {
    const index = exec.scenario.iterationInTest;
    const store = data.stores[index];
    const email = operatorEmail(index + 1);
    while (secondsLeft(runSeconds) > 0) {
        const token = tokenFor(email);
        const confirmed = listOrders(store.id, 'CONFIRMED', token);
        if (confirmed === null) {
            forget(email);
            continue;
        }
        if (confirmed.length === 0) {
            sleep(IDLE_SECONDS);
            continue;
        }
        const picking = confirmed.filter((order) => moveTo(order.id, 'PICKING', token));
        sleep(PICK_SECONDS);
        picking.forEach((order) => moveTo(order.id, 'PACKED', token));
    }
}

function listOrders(storeId, status, token) {
    const response = get('/api/v1/admin/orders', { token, query: { storeId, status, page: 0, size: 50 },
        expected: [200, 401] });
    if (response.status === 401) {
        return null;
    }
    const body = expectStatus(response, 200, 'store orders');
    return body ? body.orders : [];
}

/** False when the order moved on without us, such as a customer who cancelled; that is a normal race. */
function moveTo(orderId, status, token) {
    const response = post(`/api/v1/admin/orders/${orderId}/status`, { status },
        { token, name: 'POST /api/v1/admin/orders/{orderId}/status', expected: [200, 409] });
    return expectStatus(response, [200, 409], `move order to ${status}`) !== null && response.status === 200;
}

export function secondsLeft(runSeconds) {
    return runSeconds - (Date.now() - exec.scenario.startTime) / 1000;
}
