const normalize = text => text.toLowerCase().normalize('NFD').replace(/\p{Diacritic}/gu, '');
const money = new Intl.NumberFormat('fr-MA', { style: 'currency', currency: 'MAD' });

export async function answer(question, upstream, bookingFor) {
  const text = normalize(question);
  const reference = /(?:reservation|commande)\s*(?:n[°º]|#)?\s*(\d+)/.exec(text)?.[1];
  if (reference) {
    if (/annul|modifi|rembours/.test(text)) return 'Je peux consulter le statut de ta réservation. Pour une modification ou un remboursement, contacte l’organisateur.';
    try {
      const booking = await bookingFor(reference);
      const status = {
        CONFIRMED: 'confirmée', PENDING_PAYMENT: 'en attente de paiement',
        PAYMENT_FAILED: 'associée à un paiement refusé', CANCELLED: 'annulée', EXPIRED: 'expirée'
      }[booking.status] ?? booking.status;
      return `Ta réservation nº ${reference} est ${status}. Montant total : ${money.format(booking.totalAmount)}.`;
    } catch (error) {
      if (error.status !== 404) throw error;
      return 'Je ne trouve aucune réservation à ce numéro dans ton compte.';
    }
  }
  if (/qr|mon billet|mes billets|telecharg/.test(text)) return 'Ouvre Mes billets et sélectionne une réservation confirmée. Tu peux afficher ou télécharger son QR code pour l’entrée.';
  if (/file d.attente|liste d.attente/.test(text)) return 'Ouvre File d’attente, choisis l’événement puis clique sur S’inscrire. Tu peux consulter ta position ou te retirer depuis la même page.';
  if (/promo|reduction/.test(text)) return 'Saisis ton code dans le champ Code promo avant de réserver. La remise apparaît sur le total avant le paiement.';
  if (/statut|ma reservation|ma commande/.test(text)) return 'Indique ton numéro de réservation, par exemple « Quel est le statut de ma réservation nº 12 ? ».';
  if (/paiement|comment (payer|reserver|acheter)/.test(text)) return 'Dans le Catalogue, ouvre un événement, choisis le nombre de places et réserve. Après avoir confirmé le paiement de démonstration, ouvre Mes billets pour obtenir ton QR code.';

  const result = await upstream('/api/events?size=100');
  if (!result.ok) return 'Le catalogue est temporairement indisponible. Réessaie dans un instant.';
  const events = (await result.json()).content ?? [];
  const cities = [...new Set(events.map(event => normalize(event.city)))];
  const city = cities.find(value => text.includes(value));
  const category = [
    [/concert|musique|electro/, /musique|music/],
    [/sport|foot|futsal/, /sport/],
    [/humour|comedie|stand.up/, /humour/],
    [/expo|galerie/, /exposition/],
    [/atelier/, /atelier/]
  ].find(([pattern]) => pattern.test(text))?.[1];
  const named = events.filter(event => text.includes(normalize(event.title)));
  const budget = /(?:moins de|max(?:imum)?|budget(?: de)?)\s*(\d+)/.exec(text)?.[1];
  if (!city && !category && !budget && !named.length && !/evenement|disponib|sortie|catalogue|programme/.test(text)) {
    return 'Je peux chercher une sortie par ville, catégorie ou budget, t’aider à trouver tes billets ou vérifier une réservation. Essaie « Quels concerts à Casablanca ? ».';
  }
  const candidates = (named.length ? named : events).filter(event =>
    (!city || normalize(event.city) === city) &&
    (!category || category.test(normalize(event.category))) &&
    (!budget || Number(event.ticketPrice) <= Number(budget)) &&
    new Date(event.startsAt) > new Date());
  if (!candidates.length) return 'Je n’ai trouvé aucun événement correspondant à ces critères dans le catalogue.';
  const lines = candidates.slice(0, 6).map(event => {
    const date = new Intl.DateTimeFormat('fr-MA', { dateStyle: 'medium', timeZone: 'Africa/Casablanca' }).format(new Date(event.startsAt));
    return `• ${event.title} — ${event.city}, ${date}, ${money.format(event.ticketPrice)} · ${event.availableCapacity > 0 ? event.availableCapacity + ' places' : 'complet'}`;
  });
  return ['Événements dans le catalogue', ...lines].join('\n');
}
