import { createServer } from 'node:http';
import { randomBytes, createHash, timingSafeEqual, scrypt as deriveKey } from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import { promisify } from 'node:util';
import { answer } from './assistant.mjs';

const gateway = 'http://api-gateway:8080';
const accounts = [
  { email: 'client@ticketflow.test', role: 'client', customerId: 42001, password: process.env.DEMO_CLIENT_PASSWORD },
  { email: 'admin@ticketflow.test', role: 'admin', password: process.env.DEMO_ADMIN_PASSWORD }
];
if (accounts.some(account => !account.password || account.password.length < 12)) {
  throw new Error('Configure both demo passwords (at least 12 characters).');
}

const db = new DatabaseSync(process.env.ACCOUNT_DATABASE ?? ':memory:');
db.exec(`CREATE TABLE IF NOT EXISTS clients (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  email TEXT NOT NULL UNIQUE,
  salt TEXT NOT NULL,
  password_hash TEXT NOT NULL
)`);
const findClient = db.prepare('SELECT * FROM clients WHERE email = ?');
const insertClient = db.prepare('INSERT INTO clients (email, salt, password_hash) VALUES (?, ?, ?)');
db.exec(`CREATE TABLE IF NOT EXISTS client_profiles (
  customer_id INTEGER PRIMARY KEY,
  first_name TEXT NOT NULL,
  last_name TEXT NOT NULL,
  phone TEXT NOT NULL
)`);
const findProfile = db.prepare('SELECT first_name AS firstName, last_name AS lastName, phone FROM client_profiles WHERE customer_id = ?');
const saveProfile = db.prepare(`INSERT INTO client_profiles (customer_id, first_name, last_name, phone) VALUES (?, ?, ?, ?)
  ON CONFLICT(customer_id) DO UPDATE SET first_name=excluded.first_name, last_name=excluded.last_name, phone=excluded.phone`);
const scrypt = promisify(deriveKey);
const clientAccount = row => ({ email: row.email, role: 'client', customerId: 1000000 + Number(row.id) });

const sessions = new Map();
const attempts = new Map();
const sessionDuration = 8 * 60 * 60 * 1000;
const cookie = 'ticketflow_session';
const digest = value => createHash('sha256').update(value).digest();

function openSession(res, account, oldKey) {
  const now = Date.now();
  for (const [key, value] of sessions) if (value.expires <= now) sessions.delete(key);
  sessions.delete(oldKey);
  const key = randomBytes(32).toString('hex');
  sessions.set(key, { account, expires: now + sessionDuration });
  res.setHeader('Set-Cookie', `${cookie}=${key}; Path=/; HttpOnly; SameSite=Strict; Max-Age=${sessionDuration / 1000}`);
  return send(res, 200, { email: account.email, role: account.role });
}

function fail(status, detail) {
  throw Object.assign(new Error(detail), { status });
}

async function jsonBody(req) {
  let bytes = 0;
  const chunks = [];
  for await (const chunk of req) {
    bytes += chunk.length;
    if (bytes > 16_384) fail(413, 'Requête trop volumineuse.');
    chunks.push(chunk);
  }
  try {
    const value = JSON.parse(Buffer.concat(chunks).toString());
    if (!value || typeof value !== 'object' || Array.isArray(value)) throw new Error();
    return value;
  } catch {
    fail(400, 'Corps de requête invalide.');
  }
}

function send(res, status, data) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8' });
  res.end(data === undefined ? undefined : JSON.stringify(data));
}

const upstream = (path, method = 'GET', body, headers) => fetch(gateway + path, {
  method, redirect: 'manual', signal: AbortSignal.timeout(10000),
  headers: { ...(body && { 'Content-Type': 'application/json' }), ...headers },
  body: body ? JSON.stringify(body) : undefined
});

async function bookingFor(account, id) {
  const result = await upstream('/api/bookings/' + id);
  if (result.status === 404) fail(404, 'Réservation introuvable.');
  if (!result.ok) fail(503, 'Service de réservation indisponible.');
  const booking = await result.json();
  if (booking.customerId !== account.customerId) fail(404, 'Réservation introuvable.');
  return booking;
}

async function relay(res, result) {
  if (result.status === 204) return send(res, 204);
  const data = await result.json().catch(() => ({ detail: 'Réponse du service indisponible.' }));
  return send(res, result.status, data);
}

async function handle(req, res) {
  res.setHeader('Cache-Control', 'no-store');
  const url = new URL(req.url, 'http://localhost');
  const path = url.pathname;
  const method = req.method;
  const sessionId = /(?:^|;\s*)ticketflow_session=([a-f0-9]{64})(?:;|$)/.exec(req.headers.cookie ?? '')?.[1];
  const session = sessions.get(sessionId);
  const account = session?.expires > Date.now() ? session.account : undefined;
  if (method !== 'GET' && (req.headers['sec-fetch-site'] === 'cross-site'
    || (req.headers.origin && new URL(req.headers.origin).host !== req.headers.host))) {
    fail(403, 'Origine de la requête refusée.');
  }

  if (path === '/api/session' && method === 'GET') {
    return send(res, 200, account ? { email: account.email, role: account.role } : null);
  }
  if (path === '/api/session' && method === 'POST') {
    const now = Date.now();
    const ip = req.socket.remoteAddress;
    const recent = (attempts.get(ip) ?? []).filter(time => time > now - 60000);
    if (recent.length >= 10) fail(429, 'Trop de tentatives. Réessaie dans une minute.');
    const { email, password } = await jsonBody(req);
    const address = typeof email === 'string' ? email.trim().toLowerCase() : '';
    const demo = accounts.find(item => item.email === address);
    const client = findClient.get(address);
    let user;
    if (typeof password === 'string' && password.length <= 128) {
      const candidate = await scrypt(password, client?.salt ?? 'ticketflow-login', 32);
      if (client && timingSafeEqual(candidate, Buffer.from(client.password_hash, 'hex'))) user = clientAccount(client);
      if (demo && timingSafeEqual(digest(password), digest(demo.password))) user = demo;
    }
    if (!user) {
      attempts.set(ip, [...recent, now]);
      fail(401, 'Adresse e-mail ou mot de passe incorrect.');
    }
    attempts.delete(ip);
    return openSession(res, user, sessionId);
  }
  if (path === '/api/inscription' && method === 'POST') {
    const { email, password } = await jsonBody(req);
    const address = typeof email === 'string' ? email.trim().toLowerCase() : '';
    if (address.length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(address)) fail(400, 'Saisis une adresse e-mail valide.');
    if (typeof password !== 'string' || password.length < 12 || password.length > 128) {
      fail(400, 'Choisis un mot de passe de 12 à 128 caractères.');
    }
    if (accounts.some(item => item.email === address) || findClient.get(address)) {
      fail(409, 'Cette adresse est déjà utilisée.');
    }
    const salt = randomBytes(16).toString('hex');
    const hash = await scrypt(password, salt, 32);
    // Recheck after hashing so simultaneous attempts receive the same response.
    if (findClient.get(address)) fail(409, 'Cette adresse est déjà utilisée.');
    const created = insertClient.run(address, salt, hash.toString('hex'));
    return openSession(res, clientAccount({ email: address, id: created.lastInsertRowid }), sessionId);
  }
  if (path === '/api/session' && method === 'DELETE') {
    sessions.delete(sessionId);
    res.setHeader('Set-Cookie', `${cookie}=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0`);
    return send(res, 204);
  }

  if (method === 'GET' && path === '/api/events') return relay(res, await upstream(path + url.search));
  if (!account) fail(401, 'Connecte-toi pour continuer.');

  if (account.role === 'admin') {
    if (path === '/api/pricing/promos' && ['GET', 'POST'].includes(method)) {
      return relay(res, await upstream(path, method, method === 'POST' ? await jsonBody(req) : undefined, {
        'X-Pricing-Admin-Token': process.env.PRICING_ADMIN_TOKEN ?? ''
      }));
    }
    if (method === 'GET' && path === '/api/events/manage') {
      return relay(res, await upstream(path + url.search, method, undefined, {
        'X-Event-Admin-Token': process.env.TICKETFLOW_EVENT_ADMIN_TOKEN ?? ''
      }));
    }
    if (method === 'PUT' && /^\/api\/events\/\d+$/.test(path)) {
      return relay(res, await upstream(path, method, await jsonBody(req)));
    }
    if (method === 'GET' && (path === '/api/invoices' || /^\/api\/invoices\/\d+$/.test(path)
      || path === '/api/reports/sales' || path === '/api/reports/occupancy')) {
      return relay(res, await upstream(path + url.search));
    }
    if (method === 'POST' && (path === '/api/events' || /^\/api\/events\/\d+\/(publish|close|archive)$/.test(path)
      || path === '/api/checkins')) {
      return relay(res, await upstream(path, method, await jsonBody(req)));
    }
    fail(403, 'Cette action est réservée à l’espace client ou indisponible.');
  }

  if (path === '/api/profile' && method === 'GET') {
    const profile = findProfile.get(account.customerId) ?? {firstName: '', lastName: '', phone: ''};
    return send(res, 200, {...profile, email: account.email});
  }
  if (path === '/api/profile' && method === 'PUT') {
    const body = await jsonBody(req);
    const fields = ['firstName', 'lastName', 'phone'].map(key => typeof body[key] === 'string' ? body[key].trim() : '');
    if (!fields[0] || !fields[1] || fields[0].length > 80 || fields[1].length > 80 || fields[2].length > 32) {
      fail(400, 'Renseigne ton prénom et ton nom (80 caractères maximum chacun).');
    }
    saveProfile.run(account.customerId, ...fields);
    return send(res, 200, {...findProfile.get(account.customerId), email: account.email});
  }

  if (method === 'POST' && path === '/api/assistant/ask') {
    const { question } = await jsonBody(req);
    if (typeof question !== 'string' || !question.trim() || question.length > 500) fail(400, 'Saisis une question de 500 caractères maximum.');
    return send(res, 200, { answer: await answer(question, upstream, id => bookingFor(account, id)) });
  }
  if (path === '/api/bookings' && method === 'POST') {
    const body = await jsonBody(req);
    if (!Number.isSafeInteger(body.eventId) || body.eventId < 1) fail(400, 'Événement invalide.');
    const catalogueEntry = await upstream('/api/events/' + body.eventId);
    if (!catalogueEntry.ok) return relay(res, catalogueEntry);
    const event = await catalogueEntry.json();
    if (event.status !== 'PUBLISHED') fail(409, 'Cet événement est indisponible à la réservation.');
    return relay(res, await upstream(path, method, {
      ...body, customerId: account.customerId, unitPrice: event.ticketPrice
    }));
  }
  if (path === '/api/bookings' && method === 'GET') {
    return relay(res, await upstream(path + '?customerId=' + account.customerId));
  }
  if (path === '/api/invoices' && method === 'GET') {
    const filters = new URLSearchParams({customerId: String(account.customerId)});
    if (url.searchParams.has('bookingId')) filters.set('bookingId', url.searchParams.get('bookingId'));
    return relay(res, await upstream(path + '?' + filters));
  }
  const bookingId = /^\/api\/(?:bookings|tickets)\/(\d+)(?:\/payment)?$/.exec(path)?.[1];
  if (bookingId && (/^\/api\/(?:bookings|tickets)\/\d+$/.test(path) && method === 'GET'
      || /^\/api\/bookings\/\d+\/payment$/.test(path) && method === 'POST')) {
    await bookingFor(account, bookingId);
    return relay(res, await upstream(path, method, method === 'POST' ? await jsonBody(req) : undefined));
  }
  if (path === '/api/notifications' && method === 'GET') {
    return relay(res, await upstream(path + '?recipient=' + account.customerId));
  }
  if (path === '/api/waitlist' && method === 'POST') {
    return relay(res, await upstream(path, method, { eventId: (await jsonBody(req)).eventId, customerId: account.customerId }));
  }
  if ((path === '/api/waitlist' && method === 'GET') || (/^\/api\/waitlist\/\d+$/.test(path) && method === 'DELETE')) {
    const eventId = url.searchParams.get('eventId') ?? '';
    if (!/^\d+$/.test(eventId)) fail(400, 'Choisis un événement.');
    const result = await upstream('/api/waitlist?eventId=' + eventId);
    if (!result.ok) return relay(res, result);
    const entries = (await result.json()).filter(entry => entry.customerId === account.customerId);
    if (method === 'GET') return send(res, 200, entries);
    if (!entries.some(entry => path.endsWith('/' + entry.id))) fail(404, 'Inscription introuvable.');
    return relay(res, await upstream(path, method));
  }
  fail(403, 'Cette action est réservée à l’administration ou indisponible.');
}

createServer((req, res) => {
  handle(req, res).catch(error => {
    if (!error.status) console.error(error);
    send(res, error.status ?? 503, { detail: error.status ? error.message : 'Service temporairement indisponible.' });
  });
}).listen(3000, '0.0.0.0');
