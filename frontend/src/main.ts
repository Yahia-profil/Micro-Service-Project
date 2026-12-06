import { CurrencyPipe, DatePipe, registerLocaleData } from '@angular/common';
import localeFr from '@angular/common/locales/fr';
import { HttpClient, HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { Component, LOCALE_ID, Injectable, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { bootstrapApplication } from '@angular/platform-browser';
import { ActivatedRoute, CanActivateFn, Router, RouterLink, RouterLinkActive, RouterOutlet, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { toDataURL } from 'qrcode';
import jsQR from 'jsqr';

interface EventItem {
  id: number; title: string; description: string; city: string; category: string;
  venue: string; startsAt: string; availableCapacity: number; ticketPrice: number;
}
interface ManagedEvent extends EventItem { endsAt: string; totalCapacity: number; status: string; }
interface EventForm {
  title: string; description: string; city: string; category: string; venue: string;
  startsAt: string; endsAt: string; totalCapacity: number; ticketPrice: number;
}
interface Profile { firstName: string; lastName: string; phone: string; email: string; }

function localDateTime(iso: string) {
  const date = new Date(iso);
  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
}
interface Booking { id: number; eventId: number; status: string; totalAmount: number; promotionPending: boolean; expiresAt: string; }
interface Promo { id: number; code: string; percentage: number; validFrom: string; validTo: string; maxUses: number; usedCount: number; }
interface Ticket { status: string; code: string; qrPayload: string | null; }
interface Notification { id: number; subject: string; body: string; sentAt: string; }
interface WaitlistEntry { id: number; customerId: number; position: number; status: string; offerExpiresAt: string | null; }
interface Admission { ticketCode: string; eventId: number; checkedInAt: string; }
interface Exchange { question: string; answer: string; }
interface Invoice {
  id: number; bookingId: number; paymentId: number; number: string; amount: number; issuedAt: string;
}
interface DaySales { date: string; bookings: number; revenue: number; ticketsIssued: number; checkins: number; }
interface Sales extends Omit<DaySales, 'date'> { days: DaySales[]; }
interface Occupancy { eventId: number; sold: number; capacity: number; checkins: number; }

interface Account { email: string; role: 'client' | 'admin'; }

@Injectable({providedIn: 'root'})
class Session {
  private readonly http = inject(HttpClient);
  readonly account = signal<Account | null>(null);
  readonly ready = firstValueFrom(this.http.get<Account | null>('/api/session'))
    .then(account => this.account.set(account)).catch(() => this.account.set(null));

  async login(email: string, password: string) {
    const account = await firstValueFrom(this.http.post<Account>('/api/session', {email, password}));
    this.account.set(account);
    return account;
  }

  async register(email: string, password: string) {
    const account = await firstValueFrom(this.http.post<Account>('/api/inscription', {email, password}));
    this.account.set(account);
    return account;
  }

  async logout() {
    await firstValueFrom(this.http.delete('/api/session'));
    this.account.set(null);
  }
}

const access = (role: Account['role']): CanActivateFn => async () => {
  const session = inject(Session);
  const router = inject(Router);
  await session.ready;
  const account = session.account();
  return account?.role === role || router.createUrlTree([account ? (account.role === 'admin' ? '/controle' : '/') : '/connexion']);
};

@Component({
  selector: 'ticket-art',
  template: `<div class="ticket-stage" aria-hidden="true"><i class="orb orb-one"></i><i class="orb orb-two"></i>
    <div class="ticket-stack">
      <div class="art-ticket ticket-back"></div>
      <div class="art-ticket ticket-middle"></div>
      <div class="art-ticket ticket-front">
        <div class="ticket-print"><small>TICKETFLOW</small><strong>LIVE<br>PASS</strong><i class="ticket-mark"></i></div>
        <div class="ticket-stub"><i></i></div>
      </div>
    </div>
  </div>`
})
class TicketArt {}

@Component({
  imports: [FormsModule, RouterLink, TicketArt],
  template: `<section class="auth-layout">
    <div class="auth-visual"><ticket-art /><p>La sortie commence ici.</p></div>
    <form class="panel form-panel auth-form" (ngSubmit)="connect()">
    <h1>{{registering ? 'Créer un compte' : 'Connexion'}}</h1>
    <p>{{registering ? 'Crée ton espace client pour réserver et retrouver tes billets.' : 'Retrouve tes billets et prépare ta prochaine sortie.'}}</p>
    <label>Adresse e-mail<input type="email" name="email" autocomplete="username" required [(ngModel)]="email"></label>
    <label>Mot de passe<input type="password" name="password" [attr.autocomplete]="registering ? 'new-password' : 'current-password'" required maxlength="128" [(ngModel)]="password"></label>
    @if (registering) {
      <p class="field-hint">12 caractères minimum.</p>
      <label>Confirmer le mot de passe<input type="password" name="confirmation" autocomplete="new-password" required maxlength="128" [(ngModel)]="confirmation"></label>
    }
    <button [disabled]="pending || !email || !password">{{registering ? 'Créer mon compte' : 'Se connecter'}}</button>
    @if (error) { <p class="feedback error" role="alert">{{error}}</p> }
    <p class="auth-switch">
      @if (registering) { Déjà inscrit ? <a routerLink="/connexion">Se connecter</a> }
      @else { Nouveau sur TicketFlow ? <a routerLink="/inscription">Créer un compte</a> }
    </p>
  </form></section>`
})
class Login {
  private readonly session = inject(Session);
  private readonly router = inject(Router);
  readonly registering = inject(ActivatedRoute).snapshot.data['register'] === true;
  email = '';
  password = '';
  confirmation = '';
  error = '';
  pending = false;

  async connect() {
    if (this.registering && this.password.length < 12) {
      this.error = 'Choisis un mot de passe d’au moins 12 caractères.';
      return;
    }
    if (this.registering && this.password !== this.confirmation) {
      this.error = 'Les deux mots de passe doivent être identiques.';
      return;
    }
    this.pending = true;
    this.error = '';
    try {
      await this.session.ready;
      const account = await (this.registering
        ? this.session.register(this.email, this.password)
        : this.session.login(this.email, this.password));
      await this.router.navigate([account.role === 'admin' ? '/controle' : '/']);
    } catch (e) {
      this.error = e instanceof HttpErrorResponse && e.error?.detail
        ? e.error.detail : 'La connexion est temporairement indisponible.';
    } finally {
      this.password = '';
      this.confirmation = '';
      this.pending = false;
    }
  }
}
@Component({
  selector: 'ticketflow-workspace',
  imports: [FormsModule, CurrencyPipe, DatePipe, RouterLink, TicketArt],
  templateUrl: './workspace.html'
})
class Workspace {
  private readonly http = inject(HttpClient);
  private readonly route = inject(ActivatedRoute).snapshot;
  private readonly router = inject(Router);
  readonly section = this.route.data['section'] as string;
  readonly account = inject(Session).account;
  readonly reservations = signal<Booking[]>([]);
  readonly events = signal<EventItem[]>([]);
  readonly search = signal('');
  readonly city = signal('');
  readonly category = signal('');
  readonly cities = computed(() => [...new Set(this.events().map(event => event.city))].sort());
  readonly categories = computed(() => [...new Set(this.events().map(event => event.category))].sort());
  readonly visibleEvents = computed(() => {
    const search = this.search().trim().toLocaleLowerCase('fr');
    return this.events().filter(event =>
      (!this.city() || event.city === this.city()) &&
      (!this.category() || event.category === this.category()) &&
      (!search || [event.title, event.city, event.venue, event.category]
        .some(value => value.toLocaleLowerCase('fr').includes(search))));
  });
  readonly selected = signal<EventItem | null>(null);
  readonly booking = signal<Booking | null>(null);
  readonly ticket = signal<Ticket | null>(null);
  readonly notices = signal<Notification[]>([]);
  readonly entries = signal<WaitlistEntry[] | null>(null);
  readonly ticketImage = signal('');
  readonly admission = signal<Admission | null>(null);
  readonly conversation = signal<Exchange[]>([]);
  readonly invoices = signal<Invoice[] | null>(null);
  readonly sales = signal<Sales | null>(null);
  readonly occupancy = signal<Occupancy | null>(null);
  readonly managedEvents = signal<ManagedEvent[]>([]);
  readonly promos = signal<Promo[]>([]);
  resumeId: number | null = null;
  promo = {code: '', percentage: 10, validFrom: '', validTo: '', maxUses: 100};
  readonly statuses: Partial<Record<string, string>> = {
    PENDING_PAYMENT: 'En attente de paiement', CONFIRMED: 'Confirmée', PAYMENT_FAILED: 'Paiement refusé',
    CANCELLED: 'Annulée', VALID: 'Valide', REVOKED: 'Révoqué', WAITING: 'En attente',
    OFFERED: 'Place proposée', EXPIRED: 'Expirée', CONVERTED: 'Réservation confirmée',
    DRAFT: 'Brouillon', PUBLISHED: 'Publié', CLOSED: 'Clôturé', ARCHIVED: 'Archivé'
  };
  readonly message = signal('');
  readonly busy = signal(false);
  readonly failed = signal(false);

  eventId = Number(this.route.queryParamMap.get('evenement')) || 0;
  bookingId = Number(this.route.queryParamMap.get('reservation')) || 0;
  invoiceBookingId = Number(this.route.queryParamMap.get('reservation')) || null;
  invoiceCustomerId: number | null = null;
  reportFrom = new Date(Date.now() - 30 * 86400000).toISOString().slice(0, 10);
  reportTo = new Date().toISOString().slice(0, 10);
  profile: Profile = {firstName: '', lastName: '', phone: '', email: ''};
  managedId: number | null = null;
  eventForm: EventForm = this.emptyEvent();
  quantity = 1;
  promoCode = '';
  qr = '';
  question = '';
  outcome = 'APPROVED';

  private reservationKey = '';

  constructor() {
    if (['catalogue', 'attente', 'reporting'].includes(this.section)) this.loadCatalogue();
    if (this.section === 'billets') { this.loadReservations(); if (this.bookingId > 0) this.lookup(); }
    if (this.section === 'notifications') this.notifications();
    if (this.section === 'factures') this.loadInvoices();
    if (this.section === 'profil') this.action(async () => {
      this.profile = await firstValueFrom(this.http.get<Profile>('/api/profile'));
    });
    if (this.section === 'gestion') this.action(() => this.refreshManagedEvents());
    if (this.section === 'promotions') this.action(() => this.loadPromos());
    if (this.section === 'controle') this.qr = this.router.currentNavigation()?.extras.state?.['qr'] ?? '';
  }

  private async loadReservations() {
    try {
      this.reservations.set(await firstValueFrom(this.http.get<Booking[]>('/api/bookings')));
    } catch {
      this.failed.set(true);
      this.message.set('Impossible de charger tes réservations.');
    }
  }

  private async action(work: () => Promise<void>) {
    if (this.busy()) return;
    this.busy.set(true);
    this.message.set('');
    this.failed.set(false);
    try { await work(); }
    catch (e) {
      this.failed.set(true);
      this.message.set(e instanceof HttpErrorResponse
        ? e.error?.detail || (e.status === 0 || e.status === 503 ? 'Service temporairement indisponible.' : 'Opération refusée (' + e.status + ').')
        : 'Une erreur est survenue.');
    }
    finally { this.busy.set(false); }
  }

  loadCatalogue() {
    return this.action(async () => {
      const result = await firstValueFrom(this.http.get<{content: EventItem[]} | EventItem[]>('/api/events', {params:{size:100}}));
      this.events.set(Array.isArray(result) ? result : result.content);
    });
  }

  select(event: EventItem) {
    this.selected.set(event);
    this.eventId = event.id;
    this.booking.set(null);
    this.reservationKey = '';
    requestAnimationFrame(() => document.getElementById('reservation')?.scrollIntoView({block: 'nearest'}));
  }

  eventImage(event: EventItem) {
    const kind = event.category.toLowerCase();
    if (/sport|foot|basket/.test(kind)) return '/visuels/sport.jpg';
    if (/théâtre|theatre|humour|comédie/.test(kind)) return '/visuels/scene.jpg';
    if (/expo|culture|atelier/.test(kind)) return '/visuels/culture.jpg';
    return '/visuels/concert.jpg';
  }

  reserve() {
    const event = this.selected();
    if (!event) return;
    return this.action(async () => {
      this.reservationKey ||= crypto.randomUUID();
      const value = await firstValueFrom(this.http.post<Booking>('/api/bookings', {
        eventId: event.id, quantity: this.quantity,
        unitPrice: event.ticketPrice, promoCode: this.promoCode.trim() || null,
        idempotencyKey: this.reservationKey
      }));
      this.booking.set(value);
      this.bookingId = value.id;
      this.message.set(value.promotionPending ? 'Remise en cours de confirmation. Réessaie avec la même réservation.' : 'Réservation créée.');
    });
  }

  pay(id = this.bookingId) {
    return this.action(async () => {
      const value = await firstValueFrom(this.http.post<Booking>('/api/bookings/' + id + '/payment', {outcome: this.outcome}));
      if (this.section === 'catalogue') this.booking.set(value);
      if (this.section === 'billets') {
        this.reservations.update(orders => orders.map(order => order.id === id ? value : order));
        this.resumeId = value.status === 'PENDING_PAYMENT' ? id : null;
      }
      this.message.set(value.status === 'PENDING_PAYMENT'
        ? 'Le paiement reste en attente. Tu peux réessayer avant l’expiration.'
        : 'Statut de la réservation : ' + (this.statuses[value.status] ?? value.status));
    });
  }

  private async loadPromos() {
    this.promos.set(await firstValueFrom(this.http.get<Promo[]>('/api/pricing/promos')));
  }

  createPromo() {
    return this.action(async () => {
      const from = new Date(this.promo.validFrom);
      const to = new Date(this.promo.validTo);
      if (!(to > from)) {
        this.failed.set(true);
        this.message.set('La fin doit être postérieure au début.');
        return;
      }
      const created = await firstValueFrom(this.http.post<Promo>('/api/pricing/promos', {
        ...this.promo, code: this.promo.code.trim().toUpperCase(), validFrom: from.toISOString(), validTo: to.toISOString()
      }));
      this.promos.update(promos => [...promos, created]);
      this.promo.code = '';
      this.message.set('Code promo créé.');
    });
  }

  lookup() {
    return this.action(async () => {
      this.ticket.set(null);
      this.ticketImage.set('');
      for (let attempt = 0; ; attempt++) {
        try {
          const ticket = await firstValueFrom(this.http.get<Ticket>('/api/tickets/' + this.bookingId));
          if (ticket.qrPayload) this.ticketImage.set(await toDataURL(ticket.qrPayload, {width: 240, margin: 2}));
          this.ticket.set(ticket);
          return;
        } catch (error) {
          if (!(error instanceof HttpErrorResponse) || error.status !== 404) throw error;
          if (attempt >= 5) {
            this.message.set('Billet introuvable. Vérifie le numéro de réservation et que le paiement a été confirmé.');
            return;
          }
          await new Promise(resolve => setTimeout(resolve, 900));
        }
      }
    });
  }

  scan() {
    return this.action(async () => {
      this.admission.set(null);
      this.admission.set(await firstValueFrom(this.http.post<Admission>('/api/checkins', {qrPayload: this.qr.trim()})));
      this.message.set('Entrée enregistrée.');
    });
  }

  readQr(file: File | undefined) {
    if (!file) return;
    this.qr = '';
    this.admission.set(null);
    return this.action(async () => {
      const bitmap = await createImageBitmap(file);
      try {
        const scale = Math.min(1, 1600 / Math.max(bitmap.width, bitmap.height));
        const canvas = document.createElement('canvas');
        canvas.width = Math.max(1, Math.round(bitmap.width * scale));
        canvas.height = Math.max(1, Math.round(bitmap.height * scale));
        const context = canvas.getContext('2d');
        if (!context) return;
        context.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
        const pixels = context.getImageData(0, 0, canvas.width, canvas.height);
        const code = jsQR(pixels.data, pixels.width, pixels.height);
        if (code) {
          this.qr = code.data;
          this.message.set('QR lu. Tu peux valider l’entrée.');
        } else {
          this.failed.set(true);
          this.message.set('Aucun QR lisible. Utilise une image nette du billet.');
        }
      } finally {
        bitmap.close();
      }
    });
  }

  waitlist(mode: 'join' | 'list' | 'withdraw', entryId?: number) {
    return this.action(async () => {
      if (mode === 'join') {
        await firstValueFrom(this.http.post<WaitlistEntry>('/api/waitlist', {eventId: this.eventId}));
      } else if (mode === 'withdraw') {
        await firstValueFrom(this.http.delete('/api/waitlist/' + entryId, {params: {eventId: this.eventId}}));
      }
      this.entries.set(await firstValueFrom(this.http.get<WaitlistEntry[]>('/api/waitlist', {params: {eventId: this.eventId}})));
      this.message.set(mode === 'withdraw' ? 'Inscription retirée.' : mode === 'join' ? 'Inscription enregistrée.' : '');
    });
  }

  notifications() {
    return this.action(async () => {
      this.notices.set(await firstValueFrom(this.http.get<Notification[]>('/api/notifications')));
      if (!this.notices().length) this.message.set('Aucune notification pour ce client.');
    });
  }

  loadInvoices() {
    return this.action(async () => {
      this.invoices.set(null);
      const params: Record<string, number> = {};
      if (this.invoiceBookingId) params['bookingId'] = this.invoiceBookingId;
      if (this.invoiceCustomerId && this.account()?.role === 'admin') params['customerId'] = this.invoiceCustomerId;
      this.invoices.set(await firstValueFrom(this.http.get<Invoice[]>('/api/invoices', {params})));
    });
  }

  loadSales() {
    return this.action(async () => {
      this.sales.set(null);
      this.sales.set(await firstValueFrom(this.http.get<Sales>('/api/reports/sales', {
        params: {from: this.reportFrom, to: this.reportTo}
      })));
    });
  }

  loadOccupancy() {
    return this.action(async () => {
      this.occupancy.set(null);
      this.occupancy.set(await firstValueFrom(this.http.get<Occupancy>('/api/reports/occupancy', {
        params: {eventId: this.eventId}
      })));
    });
  }

  saveProfile() {
    return this.action(async () => {
      this.profile = await firstValueFrom(this.http.put<Profile>('/api/profile', this.profile));
      this.message.set('Profil enregistré.');
    });
  }

  private emptyEvent(): EventForm {
    return {title: '', description: '', city: '', category: '', venue: '', startsAt: '', endsAt: '',
      totalCapacity: 30, ticketPrice: 100};
  }

  editEvent(event?: ManagedEvent) {
    this.managedId = event?.id ?? null;
    this.eventForm = event
      ? {...event, startsAt: localDateTime(event.startsAt), endsAt: localDateTime(event.endsAt)}
      : this.emptyEvent();
    this.message.set('');
    requestAnimationFrame(() => document.getElementById('evenement-form')?.scrollIntoView({block: 'nearest'}));
  }

  private async refreshManagedEvents() {
    const page = await firstValueFrom(this.http.get<{content: ManagedEvent[]}>('/api/events/manage', {
      params: {size: 100}
    }));
    this.managedEvents.set(page.content);
  }

  saveEvent() {
    return this.action(async () => {
      const form = this.eventForm;
      const startsAt = new Date(form.startsAt);
      const endsAt = new Date(form.endsAt);
      if (!(endsAt > startsAt)) {
        this.failed.set(true);
        this.message.set('La fin doit être postérieure au début.');
        return;
      }
      const body = {...form, startsAt: startsAt.toISOString(), endsAt: endsAt.toISOString()};
      const event = await firstValueFrom(this.managedId
        ? this.http.put<ManagedEvent>('/api/events/' + this.managedId, body)
        : this.http.post<ManagedEvent>('/api/events', body));
      this.editEvent(event);
      await this.refreshManagedEvents();
      this.message.set('Événement enregistré.');
    });
  }

  setEventStatus(event: ManagedEvent, action: 'publish' | 'close') {
    return this.action(async () => {
      await firstValueFrom(this.http.post('/api/events/' + event.id + '/' + action, {}));
      await this.refreshManagedEvents();
      this.message.set(action === 'publish' ? 'Événement publié.' : 'Événement clôturé.');
    });
  }

  ask() {
    return this.action(async () => {
      const question = this.question.trim();
      const {answer} = await firstValueFrom(this.http.post<{answer: string}>('/api/assistant/ask', {question}));
      this.conversation.update(history => [...history, {question, answer}]);
      this.question = '';
    });
  }
}

@Component({
  selector: 'ticketflow-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  template: `<header><a class="brand" routerLink="/">Ticket<span>Flow</span></a><nav aria-label="Navigation">
    @for (link of links(); track link.path) {
      <a [routerLink]="link.path" routerLinkActive="current" [routerLinkActiveOptions]="{exact:true}">{{ link.label }}</a>
    }
  </nav>@if (session.account(); as account) { <div class="identity"><span>{{account.role === "admin" ? "Administration" : "Espace client"}}</span><button class="secondary" (click)="logout()">Déconnexion</button></div> } @else { <a class="button" routerLink="/connexion">Connexion</a> }</header><main><router-outlet /></main>`
})
class App {
  readonly session = inject(Session);
  private readonly router = inject(Router);
  async logout() { await this.session.logout(); await this.router.navigate(['/']); }
  readonly links = computed(() => {
    const role = this.session.account()?.role;
    return [
    {path:'/',label:'Catalogue'}, {path:'/billets',label:'Mes billets',role:'client'}, {path:'/controle',label:'Contrôle',role:'admin'},
    {path:'/attente',label:'File d’attente',role:'client'}, {path:'/notifications',label:'Notifications',role:'client'},
    {path:'/assistant',label:'Assistant',role:'client'}, {path:'/mes-factures',label:'Mes factures',role:'client'},
    {path:'/profil',label:'Profil',role:'client'}, {path:'/gestion',label:'Événements',role:'admin'},
    {path:'/facturation',label:'Facturation',role:'admin'}, {path:'/reporting',label:'Reporting',role:'admin'},
    {path:'/promotions',label:'Promotions',role:'admin'}
    ].filter(link => !link.role || link.role === role);
  });
}

registerLocaleData(localeFr);
bootstrapApplication(App, {providers: [{provide: LOCALE_ID, useValue: 'fr'}, provideHttpClient(), provideRouter([
  {path:'', component:Workspace, data:{section:'catalogue'}},
  {path:'connexion', component:Login},
  {path:'inscription', component:Login, data:{register:true}},
  {path:'controle', component:Workspace, canActivate:[access('admin')], data:{section:'controle'}},
  ...['billets','attente','notifications','assistant','profil'].map(path => ({path, component:Workspace, canActivate:[access('client')], data:{section:path}})),
  {path:'gestion', component:Workspace, canActivate:[access('admin')], data:{section:'gestion'}},
  {path:'promotions', component:Workspace, canActivate:[access('admin')], data:{section:'promotions'}},
  {path:'mes-factures', component:Workspace, canActivate:[access('client')], data:{section:'factures'}},
  {path:'facturation', component:Workspace, canActivate:[access('admin')], data:{section:'facturation'}},
  {path:'reporting', component:Workspace, canActivate:[access('admin')], data:{section:'reporting'}},
  {path:'**', redirectTo:''}
])]});
