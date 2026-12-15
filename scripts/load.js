import http from 'k6/http';
import encoding from 'k6/encoding';
import { check, sleep } from 'k6';

const { APP_SECURITY_USER: user, APP_SECURITY_PASSWORD: password } = __ENV;
if (!user || !password) {
  throw new Error('APP_SECURITY_USER et APP_SECURITY_PASSWORD sont requis.');
}
const base = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
const headers = {
  Authorization: `Basic ${encoding.b64encode(`${user}:${password}`)}`,
  Accept: 'application/json',
};

// Deux lecteurs réguliers. Les seuils font échouer la commande si la qualité se dégrade.
export const options = {
  vus: 2,
  duration: '30s',
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<1000'],
    checks: ['rate==1'],
  },
};

export default function () {
  const response = http.get(`${base}/api/orders?page=0&size=10`, {
    headers,
    timeout: '5s',
    redirects: 0,
  });

  // Une page HTML renvoyée avec HTTP 200 ne doit jamais valider le scénario.
  check(response, {
    'HTTP 200': (res) => res.status === 200,
    'page JSON de dix commandes au maximum': (res) => {
      try {
        const orders = res.json();
        return Array.isArray(orders) && orders.length <= 10 && orders.every((o) => o.id && o.status);
      } catch {
        return false;
      }
    },
  });
  sleep(1);
}
