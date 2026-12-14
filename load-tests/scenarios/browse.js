// A visitor who opens the app without logging in: which store delivers here and how fast, the category list, a
// category's products with their stock, a search or a few typed letters, and one product page.
import { sleep } from 'k6';
import { get, expectStatus } from '../lib/api.js';
import { anyOf, between } from '../lib/data.js';
import { SEARCH_TERMS, SUGGEST_PREFIXES } from '../lib/catalog.js';
import { SERVICE_RADIUS_METERS, pointNear } from '../lib/places.js';

export function browse(data) {
    const store = anyOf(data.stores);
    const here = pointNear(store, SERVICE_RADIUS_METERS * 0.9);

    const serving = expectStatus(get('/api/v1/stores/serving', { query: here }), 200, 'serving store');
    expectStatus(get('/api/v1/deliveries/estimate', { query: here }), 200, 'delivery estimate');
    const storeId = serving && serving.storeId ? serving.storeId : store.id;
    expectStatus(get('/api/v1/categories'), 200, 'categories');
    sleep(between(0.5, 2));

    const page = expectStatus(get(`/api/v1/categories/${anyOf(data.subcategories)}/products`,
        { query: { page: 0, size: 20 }, name: 'GET /api/v1/categories/{id}/products' }), 200, 'category products');
    if (page && page.products.length > 0) {
        expectStatus(get(`/api/v1/stores/${storeId}/availability`, {
            query: { productIds: page.products.map((p) => p.id).join(',') },
            name: 'GET /api/v1/stores/{storeId}/availability',
        }), 200, 'availability');
    }
    sleep(between(0.5, 2));

    if (Math.random() < 0.6) {
        expectStatus(get('/api/v1/products/search', { query: { q: anyOf(SEARCH_TERMS), storeId } }), 200, 'search');
    } else {
        expectStatus(get('/api/v1/products/suggest', { query: { q: anyOf(SUGGEST_PREFIXES), storeId } }), 200,
            'suggest');
    }
    sleep(between(0.5, 2));

    expectStatus(get(`/api/v1/products/${anyOf(data.products)}`, { name: 'GET /api/v1/products/{id}' }), 200,
        'product');
}
