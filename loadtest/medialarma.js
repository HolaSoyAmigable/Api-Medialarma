// Prueba de carga basica de MediAlarma con k6 (https://k6.io).
//
// Uso (desde la raiz del proyecto):
//   k6 run -e BASE_URL=https://midominio.duckdns.org/api/v1 loadtest\medialarma.js
//   k6 run -e BASE_URL=https://localhost/api/v1 -e INSECURE=1 loadtest\medialarma.js     (prueba local, certificado interno)
// Variables opcionales: USERS (por defecto 40), RATE (peticiones/s, por defecto 50), DURATION (por defecto 2m).
//
// Por que tarda en empezar: /auth/* admite 10 peticiones por minuto por IP, asi que setup() crea un usuario
// cada 6.5 s (40 usuarios = unos 4.5 minutos). La carga se reparte entre todos esos usuarios porque cada uno
// admite 120 peticiones por minuto; con 40 usuarios a 50 req/s cada uno hace unas 75 por minuto.
// Los tokens de acceso duran 15 minutos: no uses DURATION mayor de 8m (y mas usuarios alargan el setup).
import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';

const BASE = __ENV.BASE_URL || 'https://localhost/api/v1';
const USERS = parseInt(__ENV.USERS || '40', 10);
const RATE = parseInt(__ENV.RATE || '50', 10);
const DURATION = __ENV.DURATION || '2m';
const JSON_HEADERS = { 'Content-Type': 'application/json' };

export const options = {
  insecureSkipTLSVerify: __ENV.INSECURE === '1',
  setupTimeout: '15m',
  scenarios: {
    carga: {
      executor: 'constant-arrival-rate',
      rate: RATE,
      timeUnit: '1s',
      duration: DURATION,
      preAllocatedVUs: 50,
      maxVUs: 200,
    },
  },
  thresholds: {
    http_req_duration: ['p(95)<300'], // objetivo 9.3: p95 < 300 ms
    http_req_failed: ['rate<0.01'], // menos de 1 % de errores (un 429 cuenta como error)
    checks: ['rate>0.99'],
    dropped_iterations: ['count==0'], // si k6 no logra sostener la tasa, aparece aqui
  },
};

function uuid() {
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
  });
}

function authHeaders(token) {
  return { headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' } };
}

function medicationBody(id, name) {
  return JSON.stringify({ id, name, dosage: '500 mg', notes: 'prueba de carga', startDate: '2026-01-01', endDate: null, active: true });
}

export function setup() {
  const runId = Date.now().toString(36);
  const users = [];
  for (let i = 0; i < USERS; i++) {
    const reg = JSON.stringify({
      email: `k6-${runId}-${i}@example.com`,
      password: 'UnaClaveSegura123',
      displayName: `k6 ${i}`,
      timezone: 'America/Mexico_City',
    });
    let res = http.post(`${BASE}/auth/register`, reg, { headers: JSON_HEADERS });
    if (res.status === 429) {
      sleep(parseInt(res.headers['Retry-After'] || '10', 10) + 1);
      res = http.post(`${BASE}/auth/register`, reg, { headers: JSON_HEADERS });
    }
    if (res.status !== 201) {
      throw new Error(`No se pudo registrar al usuario ${i}: ${res.status} ${res.body}`);
    }
    const token = res.json('tokens.accessToken');
    // Cada usuario arranca con un medicamento y un horario para que las lecturas tengan datos.
    const medId = uuid();
    const schedId = uuid();
    http.post(`${BASE}/medications`, medicationBody(medId, `Medicamento ${i}`), authHeaders(token));
    http.post(
      `${BASE}/schedules`,
      JSON.stringify({ id: schedId, medicationId: medId, timeOfDay: '08:00', daysOfWeek: [1, 2, 3, 4, 5] }),
      authHeaders(token),
    );
    users.push({ token, medId, schedId });
    sleep(6.5); // respeta el limite de 10/min de /auth/*
  }
  return { users };
}

// Cada iteracion hace UNA peticion, asi que RATE iteraciones por segundo = RATE peticiones por segundo.
// Mezcla: 50 % lista de medicamentos, 15 % horarios, 10 % tomas, 5 % estadisticas, 10 % PUT, 10 % POST de toma.
export default function (data) {
  const n = exec.scenario.iterationInTest;
  const u = data.users[n % data.users.length];
  const params = authHeaders(u.token);
  const slot = n % 20;
  let res;
  let expected = 200;

  if (slot < 10) {
    res = http.get(`${BASE}/medications?limit=50`, params);
  } else if (slot < 13) {
    res = http.get(`${BASE}/schedules?limit=50`, params);
  } else if (slot < 15) {
    res = http.get(`${BASE}/intakes?limit=50`, params);
  } else if (slot < 16) {
    res = http.get(`${BASE}/stats/adherence?from=2026-01-01T00:00:00Z&to=2026-12-31T00:00:00Z`, params);
  } else if (slot < 18) {
    res = http.put(`${BASE}/medications/${u.medId}`, medicationBody(u.medId, 'Medicamento actualizado'), params);
  } else {
    // scheduledAt unico por toma (la API rechaza dos tomas del mismo medicamento y horario).
    const scheduledAt = new Date(Date.UTC(2026, 0, 1) + n * 60000).toISOString();
    res = http.post(
      `${BASE}/intakes`,
      JSON.stringify({ id: uuid(), medicationId: u.medId, scheduleId: u.schedId, scheduledAt, status: 'TAKEN', takenAt: scheduledAt }),
      params,
    );
    expected = 201;
  }
  check(res, { [`estado ${expected}`]: (r) => r.status === expected });
}

// Borra los usuarios de prueba (y en cascada sus datos).
export function teardown(data) {
  for (const u of data.users) {
    http.del(`${BASE}/users/me`, null, authHeaders(u.token));
  }
}
