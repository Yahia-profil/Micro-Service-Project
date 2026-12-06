import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';

const base = process.env.TICKETFLOW_URL ?? 'http://127.0.0.1:4200';
const config = await readFile(new URL('./.env.ticketflow-demo', import.meta.url), 'utf8');
const adminPassword = config.match(/^DEMO_ADMIN_PASSWORD=(.+)\r?$/m)?.[1].trim();
assert.ok(adminPassword, 'Le script de démarrage doit avoir généré le compte admin.');

function browserSession() {
  let cookie = '';
  return async (method, path, body, expected = 200) => {
    const response = await fetch(base + '/api' + path, {
      method,
      headers: { ...(cookie && { cookie }), ...(body && { 'Content-Type': 'application/json' }) },
      body: body && JSON.stringify(body),
      signal: AbortSignal.timeout(10000)
    });
    const sessionCookie = response.headers.get('set-cookie');
    if (sessionCookie) cookie = sessionCookie.split(';')[0];
    const raw = await response.text();
    assert.ok([expected].flat().includes(response.status), `${method} ${path} : statut ${response.status}, attendu ${expected}`);
    return raw ? JSON.parse(raw) : null;
  };
}

async function eventually(label, check) {
  let lastError;
  for (let attempt = 0; attempt < 25; attempt++) {
    try {
      const result = await check();
      if (result) return result;
    } catch (error) {
      lastError = error;
    }
    await new Promise(resolve => setTimeout(resolve, 1000));
  }
  throw new Error(label, { cause: lastError });
}

const admin = browserSession();
const client = browserSession();
const other = browserSession();
const visitor = browserSession();
const suffix = randomUUID().slice(0, 8);
const now = new Date();
const reportDate = now.toISOString().slice(0, 10);
const reportPath = `/reports/sales?from=${reportDate}&to=${reportDate}`;
const clientCredentials = { email: `verification-${suffix}@ticketflow.test`, password: randomUUID() };

await visitor('GET', '/bookings', undefined, 401);
await client('POST', '/inscription', clientCredentials);
await other('POST', '/inscription', { email: `autre-${suffix}@ticketflow.test`, password: randomUUID() });
await admin('POST', '/session', {email: 'admin@ticketflow.test', password: adminPassword});
await client('POST', '/inscription', clientCredentials, 409);
await client('GET', reportPath, undefined, 403);
await client('GET', '/events/manage', undefined, 403);
await client('GET', '/pricing/promos', undefined, 403);
await client('PUT', '/profile', {firstName: 'Test', lastName: 'TicketFlow', phone: '+212600000000'});
await client('DELETE', '/session', undefined, 204);
await client('POST', '/session', clientCredentials);
assert.equal((await client('GET', '/profile')).firstName, 'Test');

const baseline = await eventually('Rapport de référence indisponible', () => admin('GET', reportPath));
const event = await admin('POST', '/events', {
  title: `Validation TicketFlow ${suffix}`, description: 'Événement éphémère de validation.',
  category: 'Musique', venue: 'Salle de test', city: 'Rabat',
  startsAt: new Date(now.getTime() + 86400000).toISOString(),
  endsAt: new Date(now.getTime() + 90000000).toISOString(), totalCapacity: 3, ticketPrice: 100
}, 201);
const cataloguePath = '/events?q=' + encodeURIComponent(event.title);
try {
  assert.equal((await visitor('GET', cataloguePath)).content.length, 0);
  assert.ok((await admin('GET', '/events/manage?size=100')).content.some(item => item.id === event.id));
  await admin('POST', `/events/${event.id}/publish`, {});
  assert.equal((await visitor('GET', cataloguePath)).content[0].id, event.id);
  const promo = `TEST-${suffix.toUpperCase()}`;
  await admin('POST', '/pricing/promos', {
    code: promo, percentage: 10, validFrom: new Date(now.getTime() - 60000).toISOString(),
    validTo: new Date(now.getTime() + 3600000).toISOString(), maxUses: 1
  }, 201);
  const purchase = {eventId: event.id, quantity: 2, unitPrice: 1, promoCode: promo, idempotencyKey: randomUUID()};
  const order = await client('POST', '/bookings', purchase, 201);
  assert.equal(order.totalAmount, 180, 'Le serveur doit appliquer la remise au prix catalogue.');
  const replay = await client('POST', '/bookings', purchase);
  assert.equal(replay.id, order.id);
  const orderPath = `/bookings/${order.id}`;
  await other('GET', orderPath, undefined, 404);
  const pending = await client('POST', orderPath + '/payment', {outcome: 'UNAVAILABLE'});
  assert.equal(pending.status, 'PENDING_PAYMENT');
  const paid = await client('POST', orderPath + '/payment', {outcome: 'APPROVED'});
  assert.equal(paid.status, 'CONFIRMED');
  const ticketPath = `/tickets/${order.id}`;
  await other('GET', ticketPath, undefined, 404);
  const ticket = await eventually('Billet non émis', () => client('GET', ticketPath));
  await client('POST', '/checkins', {qrPayload: ticket.qrPayload}, 403);
  await admin('POST', '/checkins', {qrPayload: ticket.qrPayload}, [200, 201]);
  await admin('POST', '/checkins', {qrPayload: ticket.qrPayload}, 409);
  const invoicesPath = `/invoices?bookingId=${order.id}`;
  const invoices = await eventually('Facture non émise', async () => {
    const list = await client('GET', invoicesPath);
    return list.length ? list : null;
  });
  assert.equal(invoices.length, 1);
  assert.equal(invoices[0].amount, 180);
  assert.deepEqual(await other('GET', invoicesPath), []);
  assert.match((await client('POST', '/assistant/ask', {question: `Statut de ma réservation nº ${order.id} ?`})).answer, /confirmée/);
  assert.match((await other('POST', '/assistant/ask', {question: `Statut de ma réservation nº ${order.id} ?`})).answer, /aucune réservation/);
  await eventually('Notification de confirmation manquante', async () => {
    const notices = await client('GET', '/notifications');
    return notices.length > 0;
  });
  const refused = await client('POST', '/bookings', {eventId: event.id, quantity: 1, idempotencyKey: randomUUID()}, 201);
  assert.equal((await client('POST', `/bookings/${refused.id}/payment`, {outcome:'DECLINED'})).status, 'PAYMENT_FAILED');
  assert.deepEqual(await client('GET', `/invoices?bookingId=${refused.id}`), []);
  const entry = await client('POST', '/waitlist', {eventId:event.id});
  assert.deepEqual(await other('GET', `/waitlist?eventId=${event.id}`), []);
  await other('DELETE', `/waitlist/${entry.id}?eventId=${event.id}`, undefined, 404);
  await client('DELETE', `/waitlist/${entry.id}?eventId=${event.id}`, undefined, 204);
  await eventually('Agrégats Kafka incomplets', async () => {
    const sales = await admin('GET', reportPath);
    const occupancy = await admin('GET', `/reports/occupancy?eventId=${event.id}`);
    return sales.revenue === baseline.revenue + 180 && sales.bookings === baseline.bookings + 1
      && occupancy.sold === 2 && occupancy.capacity === 3 && occupancy.checkins === 1;
  });
  console.log('Validation réussie : comptes, profil, rôles, catalogue, remise, reprises et refus de paiement, billets, factures, notifications, assistant, file et rapports.');
} finally {
  await admin('POST', `/events/${event.id}/close`, {});
  assert.equal((await visitor('GET', cataloguePath)).content.length, 0);
}
