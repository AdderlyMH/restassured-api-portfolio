// Test data set-up and the user flow of one iteration.
//
// Data rule: never order seeded products (CB-USB has 3 in stock and there is no DELETE endpoint). setup() creates
// its own products with stock 1000000 (the maximum) and returns their ids; the flow orders only from those.
import { group } from 'k6';
import { SharedArray } from 'k6/data';
import { getAs, postAs } from './http.js';
import { checkCreatedOrder, checkOrder, checkProductPage } from './checks.js';

export const PRODUCT_COUNT = 20;
const WARM_UP_ROUNDS = 5;

// Static order shapes, loaded once in the init context and shared read-only by every VU. The product ids are not
// known until setup() has run, so they cannot live here.
const profiles = new SharedArray('order profiles', () => {
  const list = JSON.parse(open('../data/order-profiles.json'));
  for (const p of list) {
    const q = p.quantities;
    if (!Array.isArray(q) || q.length < 1 || q.length > 3 || !q.every((n) => Number.isInteger(n) && n >= 1 && n <= 5)) {
      throw new Error(`order-profiles.json: profile ${JSON.stringify(p)} needs 1 to 3 quantities between 1 and 5`);
    }
  }
  return list;
});

function fail(what, expected, res) {
  throw new Error(`setup: ${what} answered ${res.status} (expected ${expected}): ${res.body}`);
}

/** As admin: creates PRODUCT_COUNT products for this run and returns their ids. Throws on any unexpected status. */
export function createProducts() {
  // One run id per test run (setup() runs once); K6-<run id>-<n> stays well under the 40-character SKU limit
  const runId = Date.now().toString(36).toUpperCase();
  const ids = [];
  for (let n = 1; n <= PRODUCT_COUNT; n++) {
    const price = Math.round((9.99 + Math.random() * 90) * 100) / 100; // 9.99 .. 99.99
    const res = postAs('admin', '/products',
      { sku: `K6-${runId}-${n}`, name: `k6 load product ${runId} ${n}`, price, stock: 1000000 }, 'setup POST /products');
    if (res.status !== 201) {
      fail('POST /products', 201, res);
    }
    ids.push(JSON.parse(res.body).id);
  }
  console.log(`setup: created ${ids.length} products K6-${runId}-1..${PRODUCT_COUNT} (ids ${ids[0]}..${ids[ids.length - 1]})`);
  return ids;
}

/** A few reads before the measured load, so JIT and connection pool start-up do not dominate the first seconds. */
export function warmUp(productIds) {
  for (let round = 0; round < WARM_UP_ROUNDS; round++) {
    const list = getAs('alice', '/products?size=20', 'warmup');
    if (list.status !== 200) {
      fail('GET /products', 200, list);
    }
    const one = getAs('alice', `/products/${productIds[round % productIds.length]}`, 'warmup');
    if (one.status !== 200) {
      fail('GET /products/{id}', 200, one);
    }
  }
}

function pick(list) {
  return list[Math.floor(Math.random() * list.length)];
}

/** Distinct random ids: one order never repeats a product (the API would merge the lines). */
function distinctIds(productIds, count) {
  const pool = productIds.slice();
  const chosen = [];
  for (let i = 0; i < count && pool.length > 0; i++) {
    chosen.push(pool.splice(Math.floor(Math.random() * pool.length), 1)[0]);
  }
  return chosen;
}

/** One iteration as alice: 3 requests (list products, create an order, read it back). */
export function orderFlow(productIds) {
  group('list products', () => {
    checkProductPage(getAs('alice', '/products?size=20', 'GET /products'));
  });

  const quantities = pick(profiles).quantities;
  const ids = distinctIds(productIds, quantities.length);
  let order = null;
  group('create order', () => {
    const items = ids.map((productId, i) => ({ productId, quantity: quantities[i] }));
    order = checkCreatedOrder(postAs('alice', '/orders', { items }, 'POST /orders'), items.length);
  });
  if (order === null) {
    return; // the failed request and checks are already recorded; nothing to read back
  }

  group('get order', () => {
    checkOrder(getAs('alice', `/orders/${order.id}`, 'GET /orders/{id}'), order.id, ids.length);
  });
}
