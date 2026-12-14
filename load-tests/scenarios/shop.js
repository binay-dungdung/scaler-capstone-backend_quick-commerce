// A logged-in customer who buys: finds products, fills the cart, checks out, places the order (cash on delivery or
// paid online through the simulated gateway), then watches the order for a while, as the tracking screen does.
import { fail, sleep } from 'k6';
import crypto from 'k6/crypto';
import exec from 'k6/execution';
import { get, post, put, del, expectStatus, problemCode } from '../lib/api.js';
import { SHOPPERS, STORES, customerEmail, float } from '../lib/config.js';
import { anyOf, between, popularProduct } from '../lib/data.js';
import { SEARCH_TERMS } from '../lib/catalog.js';
import { SERVICE_RADIUS_METERS, pointNear } from '../lib/places.js';
import { checkoutsRefused, ordersPaid, ordersPlaced, shoppingTrip } from '../lib/metrics.js';
import { forget, tokenFor } from '../lib/session.js';

// Online payments need the simulated gateway's webhook secret, to sign the "payment captured" event
const WEBHOOK_SECRET = __ENV.PAYMENT_WEBHOOK_SECRET || '';
const ONLINE_SHARE = WEBHOOK_SECRET ? float('ONLINE_SHARE', 0.3) : 0;

let me = null;

export function shop(data) {
    const started = Date.now();
    if (me === null) {
        // One customer per virtual user, living near one store, for the whole test. k6 numbers virtual users across
        // all scenarios, so the number is unique but can be high; two users sharing a customer would empty each
        // other's cart
        const number = exec.vu.idInTest;
        if (number > SHOPPERS) {
            fail(`virtual user ${number} has no customer of its own; seed more customers (CUSTOMERS)`);
        }
        const store = data.stores[(number - 1) % STORES];
        me = { email: customerEmail(number), home: pointNear(store, SERVICE_RADIUS_METERS * 0.8), store };
    }
    const token = tokenFor(me.email);
    const auth = { token };

    const serving = expectStatus(get('/api/v1/stores/serving', { query: me.home }), 200, 'serving store');
    const storeId = serving && serving.storeId ? serving.storeId : me.store.id;
    const cart = get('/api/v1/cart', auth);
    if (cart.status === 401) {
        forget(me.email);
        return;
    }
    const current = expectStatus(cart, 200, 'cart');
    if (current && current.items.length > 0) {
        expectStatus(del('/api/v1/cart', auth), 204, 'empty cart');
    }
    expectStatus(get('/api/v1/products/search', { query: { q: anyOf(SEARCH_TERMS), storeId } }), 200, 'search');
    sleep(between(1, 3));

    const wanted = new Set();
    const lines = 1 + Math.floor(Math.random() * 4);
    while (wanted.size < lines) {
        wanted.add(popularProduct(data.products));
    }
    for (const productId of wanted) {
        expectStatus(put(`/api/v1/cart/items/${productId}`, { storeId, quantity: 1 + Math.floor(Math.random() * 2) },
            { token, name: 'PUT /api/v1/cart/items/{productId}' }), 200, 'add to cart');
        sleep(between(0.3, 1.5));
    }
    expectStatus(get('/api/v1/cart', auth), 200, 'cart');
    sleep(between(1, 3));

    const checkout = post('/api/v1/checkouts', { address: 'Load test flat, Bengaluru', ...me.home },
        { token, expected: [201, 409] });
    if (checkout.status === 409) {
        // A busy store or stock that just ran out is a correct answer under load, counted by reason
        checkoutsRefused.add(1, { reason: problemCode(checkout) || 'UNKNOWN' });
        expectStatus(del('/api/v1/cart', auth), 204, 'empty cart');
        return;
    }
    const checkoutBody = expectStatus(checkout, 201, 'checkout');
    if (!checkoutBody) {
        return;
    }
    sleep(between(1, 2));

    const online = Math.random() < ONLINE_SHARE;
    const order = expectStatus(post('/api/v1/orders',
        { checkoutId: checkoutBody.id, paymentMethod: online ? 'ONLINE' : 'CASH_ON_DELIVERY' }, auth), 201,
        'place order');
    if (!order) {
        return;
    }
    ordersPlaced.add(1, { payment: online ? 'ONLINE' : 'CASH_ON_DELIVERY' });
    if (online) {
        payOnline(order);
    }
    shoppingTrip.add(Date.now() - started);

    // The tracking screen: the order, then its delivery a few times
    expectStatus(get(`/api/v1/orders/${order.id}`, { token, name: 'GET /api/v1/orders/{orderId}' }), 200, 'order');
    for (let i = 0; i < 2; i++) {
        sleep(between(2, 4));
        expectStatus(get(`/api/v1/orders/${order.id}/delivery`,
            { token, name: 'GET /api/v1/orders/{orderId}/delivery', expected: [200, 404] }), [200, 404],
            'order delivery');
    }
    if (Math.random() < 0.2) {
        expectStatus(get('/api/v1/orders', { token, query: { page: 0, size: 10 } }), 200, 'my orders');
    }
}

/** The customer pays on the gateway's screen, and the gateway tells us through its signed webhook. */
function payOnline(order) {
    const payment = order.payment && order.payment.checkout;
    if (!payment || !payment.orderId) {
        return;
    }
    sleep(between(2, 5));
    const body = JSON.stringify({
        id: `evt_load_${order.id}`,
        type: 'payment.captured',
        gatewayOrderId: payment.orderId,
        gatewayPaymentId: `sim_pay_load_${order.id}`,
        amount: order.total.amount,
        currency: order.total.currency,
    });
    const timestamp = Math.floor(Date.now() / 1000).toString();
    const signature = crypto.hmac('sha256', WEBHOOK_SECRET, `${timestamp}.${body}`, 'hex');
    const answer = expectStatus(post('/api/v1/payments/webhooks/simulated', undefined, {
        rawBody: body,
        headers: { 'X-Webhook-Timestamp': timestamp, 'X-Webhook-Signature': signature },
        // The gateway's servers, not the customer's phone
        ip: '100.127.0.1',
    }), 200, 'payment webhook');
    if (answer && answer.outcome === 'APPLIED') {
        ordersPaid.add(1);
    }
}
