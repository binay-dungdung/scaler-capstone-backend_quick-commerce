// Stores and products the tests run against, found through the public API once in setup(), so the tests don't depend
// on ids from the seed run.
import { fail } from 'k6';
import { get, expectStatus } from './api.js';
import { STORES } from './config.js';
import { storePlace } from './places.js';

export function discover() {
    const stores = [];
    for (let i = 0; i < STORES; i++) {
        const place = storePlace(i);
        const serving = expectStatus(get('/api/v1/stores/serving',
            { query: { latitude: place.latitude, longitude: place.longitude } }), 200, 'serving store');
        if (!serving || !serving.serviceable || serving.storeName !== place.name) {
            fail(`store ${place.name} is not open; run seed.js first (got ${JSON.stringify(serving)})`);
        }
        stores.push({ id: serving.storeId, ...place });
    }
    const categories = expectStatus(get('/api/v1/categories'), 200, 'categories').categories;
    const subcategories = categories.flatMap((c) => c.subcategories.map((s) => s.id));
    const products = [];
    for (const id of subcategories) {
        for (let page = 0; ; page++) {
            const body = expectStatus(get(`/api/v1/categories/${id}/products`,
                { query: { page, size: 50 }, name: 'GET /api/v1/categories/{id}/products' }), 200, 'products');
            products.push(...body.products.map((p) => p.id));
            if (!body.hasMore) {
                break;
            }
        }
    }
    if (products.length === 0) {
        fail('the catalog is empty; run seed.js first');
    }
    // Same order every run, so "popular" products are the same ones each time
    products.sort();
    return { stores, subcategories, products };
}

/**
 * A product picked the way real orders pick them: a few products (milk, bread, onions) take most orders. The first
 * products in the list are picked far more often, which also puts real lock contention on their stock rows.
 */
export function popularProduct(products) {
    return products[Math.floor(products.length * Math.pow(Math.random(), 3))];
}

export function anyOf(list) {
    return list[Math.floor(Math.random() * list.length)];
}

export function between(min, max) {
    return min + Math.random() * (max - min);
}
