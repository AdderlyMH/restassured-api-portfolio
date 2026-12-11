// Authenticated HTTP helpers. Every request carries a name tag, so metrics, thresholds and the report are grouped
// by step (and /orders/{id} is one series, not one per id).
import http from 'k6/http';
import encoding from 'k6/encoding';
import { BASE_URL, USERS } from './config.js';

const authHeaders = {};
for (const [key, user] of Object.entries(USERS)) {
  authHeaders[key] = `Basic ${encoding.b64encode(`${user.username}:${user.password}`)}`;
}

function params(user, name, extra) {
  const authorization = authHeaders[user];
  if (!authorization) {
    throw new Error(`Unknown user "${user}"; expected one of ${Object.keys(authHeaders).join(', ')}`);
  }
  return {
    headers: Object.assign({ Authorization: authorization, Accept: 'application/json' }, extra),
    tags: { name },
  };
}

/** GET path as user ('admin' or 'alice'), tagged with name. */
export function getAs(user, path, name) {
  return http.get(`${BASE_URL}${path}`, params(user, name));
}

/** POST a JSON body to path as user, tagged with name. */
export function postAs(user, path, body, name) {
  return http.post(`${BASE_URL}${path}`, JSON.stringify(body),
    params(user, name, { 'Content-Type': 'application/json' }));
}

/** Parses the body as JSON; null when there is no body or it is not JSON (a check then fails, nothing throws). */
export function json(res) {
  try {
    return res.body ? JSON.parse(res.body) : null;
  } catch (_) {
    return null;
  }
}
