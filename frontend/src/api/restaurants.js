const BASE_URL = '/api/v1/restaurants';

async function requestJson(url, options = {}) {
  let response;
  try {
    response = await fetch(url, options);
  } catch {
    throw new Error('Unable to reach the backend server. Please verify the API is running.');
  }

  let body = null;
  const contentType = response.headers.get('content-type') || '';
  if (contentType.includes('application/json')) {
    body = await response.json().catch(() => null);
  }

  if (!response.ok) {
    const message = body?.message || body?.error || `Request failed with status ${response.status}`;
    const err = new Error(message);
    err.status = response.status;
    err.fieldErrors = body?.fieldErrors || null;
    throw err;
  }

  return body;
}

function buildParams(obj) {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(obj)) {
    if (value !== null && value !== undefined && value !== '') {
      params.set(key, String(value));
    }
  }
  return params.toString();
}

export function searchRestaurants(filters) {
  const qs = buildParams(filters);
  return requestJson(`${BASE_URL}?${qs}`);
}

export function naturalLanguageSearch({ q, latitude, longitude, page = 0, limit = 20 }) {
  const qs = buildParams({ q, latitude, longitude, page, limit });
  return requestJson(`${BASE_URL}/search?${qs}`);
}

export function getRestaurantById(id) {
  return requestJson(`${BASE_URL}/${encodeURIComponent(id)}`);
}

export function createRestaurant(payload) {
  return requestJson(BASE_URL, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  });
}
