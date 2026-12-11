// Response checks of one flow iteration. Each returns the parsed body (or null) so the flow can go on or stop.
import { check } from 'k6';
import { json } from './http.js';

function isPositiveNumber(value) {
  return typeof value === 'number' && Number.isFinite(value) && value > 0;
}

export function checkProductPage(res) {
  const body = json(res);
  check(res, {
    'products: status 200': (r) => r.status === 200,
    'products: content is an array': () => body !== null && Array.isArray(body.content),
  });
  return body;
}

export function checkCreatedOrder(res, expectedItems) {
  const body = json(res);
  const id = body !== null ? body.id : undefined;
  const location = res.headers.Location || res.headers.location || '';
  check(res, {
    'create order: status 201': (r) => r.status === 201,
    'create order: Location points at the order': () =>
      Number.isInteger(id) && location.endsWith(`/orders/${id}`),
    'create order: id is a positive integer': () => Number.isInteger(id) && id > 0,
    'create order: status CREATED': () => body !== null && body.status === 'CREATED',
    'create order: total is a number > 0': () => body !== null && isPositiveNumber(body.total),
    'create order: items length': () =>
      body !== null && Array.isArray(body.items) && body.items.length === expectedItems,
  });
  return res.status === 201 && Number.isInteger(id) ? body : null;
}

export function checkOrder(res, expectedId, expectedItems) {
  const body = json(res);
  check(res, {
    'get order: status 200': (r) => r.status === 200,
    'get order: same id': () => body !== null && body.id === expectedId,
    'get order: status CREATED': () => body !== null && body.status === 'CREATED',
    'get order: total is a number > 0': () => body !== null && isPositiveNumber(body.total),
    'get order: items length': () =>
      body !== null && Array.isArray(body.items) && body.items.length === expectedItems,
  });
  return body;
}
