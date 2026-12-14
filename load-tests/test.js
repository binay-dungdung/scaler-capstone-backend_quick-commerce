// The load test: visitors browsing, customers buying, logins, store operators packing and riders delivering, all at
// once against one running server, shaped by a profile.
//
//   k6 run -e PROFILE=load load-tests/test.js                  (or use run.sh, which also keeps the results)
//
// PROFILE   smoke (default) | load | stress | spike | soak
// SCALE     multiplies the arrival rates below (default 1)
// SCENARIOS comma list to run only some of: browse, shop, login, fulfil, ride
// See README.md for every setting.
import { browse } from './scenarios/browse.js';
import { shop } from './scenarios/shop.js';
import { logins } from './scenarios/login.js';
import { fulfil } from './scenarios/fulfil.js';
import { ride } from './scenarios/ride.js';
import { discover } from './lib/data.js';
import { RIDERS, SCALE, SHOPPERS, STORES, float } from './lib/config.js';

const PROFILE = __ENV.PROFILE || 'smoke';

// Arrival rates per second at SCALE=1, for the load profile: a browsing session is about 7 requests and a shopping
// trip about 12, so this is roughly 140 requests a second plus the riders' and operators' traffic
const RATES = {
    browse: float('BROWSE_RATE', 15) * SCALE,
    shop: float('SHOP_RATE', 1.5) * SCALE,
    login: float('LOGIN_RATE', 0.5) * SCALE,
};

// How long one iteration takes with think time, to size the pool of virtual users for arrival-rate executors
const ITERATION_SECONDS = { browse: 6, shop: 18, login: 2 };

// Each profile: arrival-rate stages as multiples of RATES, and how long the operators and riders keep working
const PROFILES = {
    smoke: { stages: [[30, 1 / 15]], drain: 30, smoke: true },
    load: { stages: [[120, 1], [360, 1], [60, 0]], drain: 60 },
    stress: { stages: [[60, 1], [120, 1], [60, 2], [120, 2], [60, 3], [120, 3], [60, 4], [120, 4], [60, 5],
        [120, 5], [60, 0]], drain: 60 },
    spike: { stages: [[60, 1], [60, 1], [10, 5], [60, 5], [10, 1], [180, 1], [30, 0]], drain: 60 },
    soak: { stages: [[120, 1], [float('SOAK_MINUTES', 60) * 60, 1], [60, 0]], drain: 60 },
};

const profile = PROFILES[PROFILE];
if (!profile) {
    throw new Error(`Unknown PROFILE ${PROFILE}; use one of ${Object.keys(PROFILES).join(', ')}`);
}
const RUN_SECONDS = profile.stages.reduce((sum, [seconds]) => sum + seconds, 0) + profile.drain;
const PEAK = Math.max(...profile.stages.map(([, multiple]) => multiple));
const ENABLED = (__ENV.SCENARIOS || 'browse,shop,login,fulfil,ride').split(',').map((s) => s.trim());

function arrival(name, exec, maxVUsCap) {
    const rate = RATES[name];
    const peakVUs = Math.ceil(rate * PEAK * ITERATION_SECONDS[name] * 1.5) + 2;
    return {
        executor: 'ramping-arrival-rate',
        exec,
        // Rates per minute keep fractional per-second rates exact
        timeUnit: '1m',
        startRate: 0,
        preAllocatedVUs: Math.min(peakVUs, maxVUsCap),
        maxVUs: Math.min(peakVUs * 2, maxVUsCap),
        stages: profile.stages.map(([seconds, multiple]) => ({
            duration: `${seconds}s`,
            target: Math.round(rate * multiple * 60),
        })),
        tags: { scenario_kind: 'customer' },
    };
}

function smoke(exec, iterations) {
    return { executor: 'per-vu-iterations', exec, vus: 1, iterations, maxDuration: `${RUN_SECONDS}s` };
}

// One long iteration per operator or rider, running until the test ends
function worker(exec, count) {
    return {
        executor: 'per-vu-iterations',
        exec,
        vus: count,
        iterations: 1,
        maxDuration: `${RUN_SECONDS + 60}s`,
        tags: { scenario_kind: 'staff' },
    };
}

const ALL = profile.smoke
    ? {
        browse: smoke('browseScenario', 3),
        shop: smoke('shopScenario', 2),
        login: smoke('loginScenario', 2),
        fulfil: worker('fulfilScenario', STORES),
        ride: worker('rideScenario', RIDERS),
    }
    : {
        browse: arrival('browse', 'browseScenario', 5000),
        shop: arrival('shop', 'shopScenario', SHOPPERS),
        login: arrival('login', 'loginScenario', 1000),
        fulfil: worker('fulfilScenario', STORES),
        ride: worker('rideScenario', RIDERS),
    };

const scenarios = {};
for (const name of ENABLED) {
    if (!ALL[name]) {
        throw new Error(`Unknown scenario ${name}`);
    }
    scenarios[name] = ALL[name];
}

// What "good enough" means, checked at the end of every run; a failed threshold makes k6 exit with code 99. Smoke
// checks only that everything works: a few requests to a server that has just started say nothing about latency.
const CORRECTNESS = {
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
    'checkouts_refused{reason:OUT_OF_STOCK}': ['count==0'],
};

const LATENCY = {
    'http_req_duration{kind:read}': ['p(95)<300', 'p(99)<1000'],
    'http_req_duration{kind:write}': ['p(95)<500', 'p(99)<1500'],
    // Logins of the login scenario only; riders and operators all log in as the test starts
    'http_req_duration{scenario:login,kind:login}': ['p(95)<1500'],
    'http_req_duration{name:GET /api/v1/products/search}': ['p(95)<300'],
    'http_req_duration{name:POST /api/v1/checkouts}': ['p(95)<800'],
    'http_req_duration{name:POST /api/v1/orders}': ['p(95)<800'],
    'http_req_duration{name:POST /api/v1/riders/me/location}': ['p(95)<200'],
    // A packed order waits for a rider at most about two runs of the assignment job
    packed_to_assigned: ['p(95)<30000'],
};

export const options = {
    scenarios,
    setupTimeout: '5m',
    summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
    thresholds: profile.smoke ? CORRECTNESS : { ...CORRECTNESS, ...LATENCY },
};

export function setup() {
    return discover();
}

export function browseScenario(data) {
    browse(data);
}

export function shopScenario(data) {
    shop(data);
}

export function loginScenario() {
    logins();
}

export function fulfilScenario(data) {
    fulfil(data, RUN_SECONDS);
}

export function rideScenario(data) {
    ride(data, RUN_SECONDS);
}
