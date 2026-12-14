// Dark stores the seed adds, and points inside their delivery areas for customers and riders.

export const STORE_PLACES = [
    { name: 'Indiranagar', address: '100 Feet Road, Indiranagar, Bengaluru 560038', latitude: 12.9716, longitude: 77.6412 },
    { name: 'Koramangala', address: '80 Feet Road, Koramangala 5th Block, Bengaluru 560095', latitude: 12.9352, longitude: 77.6245 },
    { name: 'HSR Layout', address: '27th Main Road, HSR Layout Sector 1, Bengaluru 560102', latitude: 12.9121, longitude: 77.6446 },
    { name: 'Whitefield', address: 'ITPL Main Road, Whitefield, Bengaluru 560066', latitude: 12.9698, longitude: 77.7500 },
    { name: 'Jayanagar', address: '11th Main Road, Jayanagar 4th Block, Bengaluru 560011', latitude: 12.9250, longitude: 77.5938 },
    { name: 'Malleshwaram', address: 'Sampige Road, Malleshwaram, Bengaluru 560003', latitude: 13.0035, longitude: 77.5710 },
];

export const SERVICE_RADIUS_METERS = 3000;

const METERS_PER_DEGREE = 111_320;

export function storePlace(index) {
    if (index >= STORE_PLACES.length) {
        throw new Error(`Only ${STORE_PLACES.length} store places are defined; lower STORES`);
    }
    return STORE_PLACES[index];
}

/** A random point within radiusMeters of the place, spread evenly over the circle. */
export function pointNear(place, radiusMeters) {
    const distance = radiusMeters * Math.sqrt(Math.random());
    const angle = Math.random() * 2 * Math.PI;
    const latitude = place.latitude + (distance * Math.cos(angle)) / METERS_PER_DEGREE;
    const longitude = place.longitude
        + (distance * Math.sin(angle)) / (METERS_PER_DEGREE * Math.cos(place.latitude * Math.PI / 180));
    return { latitude: round6(latitude), longitude: round6(longitude) };
}

/** The point a fraction of the way from one point to another. */
export function between(from, to, fraction) {
    return {
        latitude: round6(from.latitude + (to.latitude - from.latitude) * fraction),
        longitude: round6(from.longitude + (to.longitude - from.longitude) * fraction),
    };
}

function round6(value) {
    return Math.round(value * 1e6) / 1e6;
}
