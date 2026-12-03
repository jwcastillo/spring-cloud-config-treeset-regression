import http from 'k6/http';
import { check } from 'k6';
const files = ['shop.categories-es','shop.countries-es','shop.brands-en','shop.categories-en','shop.countries-en','shop.categories-pt','shop.brands-es','shop.countries-pt','shop.brands-pt','shop.brands-it','shop.categories-it','shop.countries-it','shop.brands-fr','shop.categories-fr','shop.countries-fr'];
export const options = { vus: 4, duration: __ENV.DUR, summaryTrendStats: ['avg','p(50)','p(95)','p(99)'] };
export default function () {
  const f = files[Math.floor(Math.random() * files.length)];
  const r = http.get(`${__ENV.BASE}/${f}.json`);
  check(r, { '200': (x) => x.status === 200, 'hit': (x) => x.headers['X-Config-Cache'] === 'HIT' });
}
