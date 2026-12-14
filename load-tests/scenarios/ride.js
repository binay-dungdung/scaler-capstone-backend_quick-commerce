// Riders: start a shift, send their location while waiting, and when an order is assigned pick it up, ride to the
// customer sending their location on the way, and deliver it. Runs for the whole test, one virtual user per rider.
import { sleep } from 'k6';
import exec from 'k6/execution';
import { get, post, expectStatus } from '../lib/api.js';
import { TRIP_STEPS, TRIP_STEP_SECONDS, riderEmail } from '../lib/config.js';
import { between as pointBetween, pointNear } from '../lib/places.js';
import { between } from '../lib/data.js';
import { ordersDelivered, packedToAssigned } from '../lib/metrics.js';
import { forget, tokenFor } from '../lib/session.js';
import { secondsLeft } from './fulfil.js';

// How often a waiting rider's app asks for work and sends where it is
const WAITING_POLL_SECONDS = 3;
const START_SPREAD_SECONDS = 20;

export function ride(data, runSeconds) {
    const number = exec.scenario.iterationInTest + 1;
    const email = riderEmail(number);
    const store = data.stores[(number - 1) % data.stores.length];
    // Riders start their shifts over the first few seconds, not all in the same instant
    sleep(Math.random() * START_SPREAD_SECONDS);
    expectStatus(post('/api/v1/riders/me/shift/start', undefined, { token: tokenFor(email), expected: [200, 409] }),
        [200, 409], 'start shift');

    while (secondsLeft(runSeconds) > 0) {
        const token = tokenFor(email);
        const response = get('/api/v1/riders/me/delivery', { token, expected: [200, 404, 401] });
        if (response.status === 401) {
            forget(email);
            continue;
        }
        if (response.status === 404) {
            sendLocation(pointNear(store, 150), token);
            sleep(between(WAITING_POLL_SECONDS * 0.8, WAITING_POLL_SECONDS * 1.2));
            continue;
        }
        const current = expectStatus(response, 200, 'current delivery');
        if (current) {
            deliver(current, store, token);
        }
    }
    expectStatus(post('/api/v1/riders/me/shift/end', undefined, { token: tokenFor(email), expected: [200, 409] }),
        [200, 409], 'end shift');
}

function deliver(current, store, token) {
    const delivery = current.delivery;
    const orderId = delivery.orderId;
    if (delivery.status === 'ASSIGNED') {
        packedToAssigned.add(Date.parse(delivery.assignedAt) - Date.parse(delivery.packedAt));
        sleep(between(0.5, 1.5));
        expectStatus(post(`/api/v1/riders/me/deliveries/${orderId}/pickup`, undefined,
            { token, name: 'POST /api/v1/riders/me/deliveries/{orderId}/pickup' }), 200, 'pick up');
    }
    const destination = current.deliveryAddress;
    for (let step = 1; step <= TRIP_STEPS; step++) {
        sleep(TRIP_STEP_SECONDS);
        sendLocation(pointBetween(store, destination, step / TRIP_STEPS), token);
    }
    const done = expectStatus(post(`/api/v1/riders/me/deliveries/${orderId}/deliver`, undefined,
        { token, name: 'POST /api/v1/riders/me/deliveries/{orderId}/deliver' }), 200, 'deliver');
    if (done) {
        ordersDelivered.add(1);
    }
}

function sendLocation(point, token) {
    expectStatus(post('/api/v1/riders/me/location', point, { token }), 204, 'send location');
}
