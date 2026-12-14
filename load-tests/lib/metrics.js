// Business numbers next to k6's HTTP numbers: how many orders went through, why checkouts were refused, how long a
// shopping trip took, and how long a packed order waited for a rider.
import { Counter, Trend } from 'k6/metrics';

export const ordersPlaced = new Counter('orders_placed');
export const ordersPaid = new Counter('orders_paid');
export const ordersDelivered = new Counter('orders_delivered');
export const checkoutsRefused = new Counter('checkouts_refused');

// Packed -> a rider has it: at once when a rider is free, otherwise when a rider comes back or the assignment job runs
// (every 15 seconds), so it grows when the store has too few riders for its orders
export const packedToAssigned = new Trend('packed_to_assigned', true);
// The whole shopping trip of one customer, from opening the app to the placed order
export const shoppingTrip = new Trend('shopping_trip', true);
