import { CurrencyPipe, DatePipe, JsonPipe } from '@angular/common';
import { HttpClient, HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { bootstrapApplication } from '@angular/platform-browser';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';

interface EventItem {
  id: number; title: string; description: string; city: string; category: string;
  venue: string; startsAt: string; availableCapacity: number; ticketPrice: number;
}
interface Booking { id: number; status: string; totalAmount: number; promotionPending: boolean; }
interface Ticket { status: string; code: string; qrPayload: string | null; }
interface Notification { id: number; subject: string; body: string; sentAt: string; }

@Component({
  selector: 'ticketflow-workspace',
  imports: [FormsModule, CurrencyPipe, DatePipe, JsonPipe],
  templateUrl: './workspace.html'
})
class Workspace {
  private readonly http = inject(HttpClient);
  readonly section = inject(ActivatedRoute).snapshot.data['section'] as string;
  readonly events = signal<EventItem[]>([]);
  readonly selected = signal<EventItem | null>(null);
  readonly booking = signal<Booking | null>(null);
  readonly ticket = signal<Ticket | null>(null);
  readonly notices = signal<Notification[]>([]);
  readonly entries = signal<unknown>(null);
  readonly answer = signal('');
  readonly message = signal('');
  readonly busy = signal(false);
  readonly failed = signal(false);
  customerId = 1;
  eventId = 1;
  bookingId = 1;
  entryId = 1;
  quantity = 1;
  promoCode = '';
  qr = '';
  question = '';
  outcome = 'APPROVED';
  bearer = '';
  private reservationKey = '';

  constructor() {
    if (this.section === 'catalogue') this.loadCatalogue();
  }

  private headers() {
    return this.bearer.trim() ? { Authorization: 'Bearer ' + this.bearer.trim() } : undefined;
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
      const result = await firstValueFrom(this.http.get<{content: EventItem[]} | EventItem[]>('/api/events'));
      this.events.set(Array.isArray(result) ? result : result.content);
    });
  }

  select(event: EventItem) {
    this.selected.set(event);
    this.eventId = event.id;
    this.booking.set(null);
    this.reservationKey = '';
  }

  reserve() {
    const event = this.selected();
    if (!event) return;
    return this.action(async () => {
      this.reservationKey ||= crypto.randomUUID();
      const value = await firstValueFrom(this.http.post<Booking>('/api/bookings', {
        eventId: event.id, customerId: this.customerId, quantity: this.quantity,
        unitPrice: event.ticketPrice, promoCode: this.promoCode.trim() || null,
        idempotencyKey: this.reservationKey
      }));
      this.booking.set(value);
      this.bookingId = value.id;
      this.message.set(value.promotionPending ? 'Remise en cours de confirmation. Réessaie avec la même réservation.' : 'Réservation créée.');
    });
  }

  pay() {
    return this.action(async () => {
      const value = await firstValueFrom(this.http.post<Booking>('/api/bookings/' + this.bookingId + '/payment', {outcome: this.outcome}));
      this.booking.set(value);
      this.message.set('Statut de la réservation : ' + value.status);
    });
  }

  lookup() {
    return this.action(async () => {
      this.ticket.set(await firstValueFrom(this.http.get<Ticket>('/api/tickets/' + this.bookingId, {headers: this.headers()})));
    });
  }

  scan() {
    return this.action(async () => {
      await firstValueFrom(this.http.post('/api/checkins', {qrPayload: this.qr}, {headers: this.headers()}));
      this.message.set('Entrée enregistrée.');
    });
  }

  waitlist(mode: 'join' | 'list' | 'withdraw') {
    return this.action(async () => {
      if (mode === 'join') {
        const entry = await firstValueFrom(this.http.post<{id: number}>('/api/waitlist', {eventId: this.eventId, customerId: this.customerId}));
        this.entryId = entry.id;
        this.entries.set(entry);
      } else if (mode === 'withdraw') {
        await firstValueFrom(this.http.delete('/api/waitlist/' + this.entryId));
        this.entries.set(null);
      } else {
        this.entries.set(await firstValueFrom(this.http.get('/api/waitlist', {params: {eventId: this.eventId}})));
      }
      this.message.set(mode === 'withdraw' ? 'Inscription retirée.' : '');
    });
  }

  notifications() {
    return this.action(async () => {
      this.notices.set(await firstValueFrom(this.http.get<Notification[]>('/api/notifications', {params: {recipient: this.customerId}})));
      if (!this.notices().length) this.message.set('Aucune notification pour ce client.');
    });
  }

  ask() {
    return this.action(async () => {
      this.answer.set((await firstValueFrom(this.http.post<{answer: string}>('/api/assistant/ask', {question: this.question}, {headers: this.headers()}))).answer);
    });
  }
}

@Component({
  imports: [RouterLink],
  template: '<section class="maintenance"><span>EN MAINTENANCE</span><h1>{{ title }}</h1><p>Cette fonctionnalité sera disponible lors d’une prochaine livraison.</p><a class="button" routerLink="/">Retour au catalogue</a></section>'
})
class Maintenance {
  readonly title = inject(ActivatedRoute).snapshot.data['title'] as string;
}

@Component({
  selector: 'ticketflow-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  template: `<header><a class="brand" routerLink="/">Ticket<span>Flow</span></a><nav aria-label="Navigation">
    @for (link of links; track link.path) {
      <a [routerLink]="link.path" routerLinkActive="current" [routerLinkActiveOptions]="{exact:true}">{{ link.label }}</a>
    }
  </nav></header><main><router-outlet /></main>`
})
class App {
  readonly links = [
    {path:'/',label:'Catalogue'}, {path:'/billets',label:'Billets'}, {path:'/controle',label:'Contrôle'},
    {path:'/attente',label:'File d’attente'}, {path:'/notifications',label:'Notifications'},
    {path:'/assistant',label:'Assistant'}, {path:'/facturation',label:'Facturation'}, {path:'/reporting',label:'Reporting'}
  ];
}

bootstrapApplication(App, {providers: [provideHttpClient(), provideRouter([
  {path:'', component:Workspace, data:{section:'catalogue'}},
  ...['billets','controle','attente','notifications','assistant'].map(path => ({path, component:Workspace, data:{section:path}})),
  {path:'facturation', component:Maintenance, data:{title:'Facturation'}},
  {path:'reporting', component:Maintenance, data:{title:'Reporting'}},
  {path:'**', redirectTo:''}
])]});
