// Adds what a load test needs through the API, as the platform admin: dark stores open all week, the catalog, stock
// in every store, one operator per store and the riders spread over the stores.
//
// Run once after seed/accounts.sql:   k6 run load-tests/seed.js
// Safe to run again: it looks for each store, category, product and assignment first and adds only what is missing,
// and tops stock up to STOCK units.
import { fail } from 'k6';
import { get, post, put, clientIp, expectStatus, problemCode } from './lib/api.js';
import { ADMIN_EMAIL, RIDERS, STORES, int, operatorEmail, riderEmail } from './lib/config.js';
import { CATALOG, productsOf } from './lib/catalog.js';
import { SERVICE_RADIUS_METERS, storePlace } from './lib/places.js';
import { login } from './lib/session.js';

const STOCK = int('STOCK', 100000);
const DAYS = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'];

export const options = {
    scenarios: { seed: { executor: 'shared-iterations', vus: 1, iterations: 1, maxDuration: '30m' } },
    thresholds: { checks: ['rate==1'] },
};

export default function () {
    const admin = loginOrFail(ADMIN_EMAIL);
    const stores = seedStores(admin);
    const products = seedCatalog(admin);
    seedStock(admin, stores, products);
    seedOperators(admin, stores);
    seedRiders(admin, stores);
    checkSearchIndex(admin);
    console.log(`seeded ${stores.length} stores, ${products.length} products, ${RIDERS} riders`);
}

function seedStores(admin) {
    const stores = [];
    for (let i = 0; i < STORES; i++) {
        const place = storePlace(i);
        const serving = get('/api/v1/stores/serving',
            { query: { latitude: place.latitude, longitude: place.longitude } }).json();
        if (serving.storeId && serving.storeName === place.name) {
            stores.push(serving.storeId);
            continue;
        }
        const store = expectStatus(post('/api/v1/admin/stores', {
            ...place,
            serviceRadiusMeters: SERVICE_RADIUS_METERS,
            timeZone: 'Asia/Kolkata',
            openingHours: DAYS.map((day) => ({ day, opensAt: '00:00', closesAt: '00:00' })),
        }, { token: admin }), 201, 'add store');
        stores.push(store.id);
    }
    return stores;
}

function seedCatalog(admin) {
    const existing = expectStatus(get('/api/v1/categories'), 200, 'list categories').categories;
    const products = [];
    for (const category of CATALOG) {
        const top = existing.find((c) => c.name === category.name)
            || expectStatus(post('/api/v1/admin/categories', { name: category.name }, { token: admin }), 201,
                'add category');
        const subs = top.subcategories || [];
        for (const subcategory of category.subcategories) {
            const sub = subs.find((c) => c.name === subcategory.name)
                || expectStatus(post('/api/v1/admin/categories', { name: subcategory.name, parentId: top.id },
                    { token: admin }), 201, 'add category');
            const listed = listProducts(sub.id);
            for (const product of productsOf(subcategory)) {
                const found = listed.find((p) => p.name === product.name && p.packSize === product.packSize);
                if (found) {
                    products.push(found.id);
                    continue;
                }
                const added = expectStatus(post('/api/v1/admin/products', { ...product, categoryId: sub.id },
                    { token: admin }), 201, 'add product');
                products.push(added.id);
            }
        }
    }
    return products;
}

function listProducts(categoryId) {
    const all = [];
    for (let page = 0; ; page++) {
        const body = expectStatus(get(`/api/v1/categories/${categoryId}/products`,
            { query: { page, size: 50 }, name: 'GET /api/v1/categories/{id}/products' }), 200, 'list products');
        all.push(...body.products);
        if (!body.hasMore) {
            return all;
        }
    }
}

function seedStock(admin, stores, products) {
    for (const storeId of stores) {
        for (const productId of products) {
            const response = get('/api/v1/admin/inventory/stock', { token: admin, query: { storeId, productId },
                expected: [200, 404] });
            const available = response.status === 200 ? response.json().available : 0;
            if (available < STOCK) {
                expectStatus(post('/api/v1/admin/inventory/receipts',
                    { storeId, productId, quantity: Math.min(STOCK - available, 100000) }, { token: admin }), 200,
                    'receive stock');
            }
        }
    }
}

function seedOperators(admin, stores) {
    stores.forEach((storeId, i) => {
        const accountId = accountIdOf(operatorEmail(i + 1));
        expectStatus(put(`/api/v1/admin/stores/${storeId}/operators/${accountId}`, undefined,
            { token: admin, name: 'PUT /api/v1/admin/stores/{id}/operators/{accountId}' }), 200, 'assign operator');
    });
}

function seedRiders(admin, stores) {
    for (let n = 1; n <= RIDERS; n++) {
        const accountId = accountIdOf(riderEmail(n));
        const storeId = stores[(n - 1) % stores.length];
        const response = put(`/api/v1/admin/stores/${storeId}/riders/${accountId}`, undefined,
            { token: admin, name: 'PUT /api/v1/admin/stores/{storeId}/riders/{accountId}', expected: [200, 409] });
        if (response.status === 409) {
            fail(`rider ${n} is at another store (${problemCode(response)}); reset the load-test database`);
        }
        expectStatus(response, 200, 'add rider');
    }
}

function checkSearchIndex(admin) {
    const index = expectStatus(get('/api/v1/admin/search/index', { token: admin }), 200, 'search index');
    if (!index.enabled) {
        console.warn('SEARCH_INDEX_ENABLED is off, so search runs on Postgres; set it to test Elasticsearch');
    }
}

function accountIdOf(email) {
    const tokens = loginOrFail(email);
    return expectStatus(get('/api/v1/accounts/me', { token: tokens }), 200, 'my account').id;
}

// Each account logs in from its own address, so the seed's many logins stay under the per-IP login limit
let logins = 0;

function loginOrFail(email) {
    logins += 1;
    const tokens = login(email, clientIp(200000 + logins));
    if (!tokens) {
        fail(`could not log in as ${email}; run seed/accounts.sql first`);
    }
    return tokens.access;
}
