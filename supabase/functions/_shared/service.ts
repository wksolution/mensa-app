// How the menu sync treats a plan that changes during the day.
//
// The Studierendenwerk edits the day's plan while it is being served: a dish
// sells out and leaves the plan, or the kitchen swaps it for another one. A
// swap often keeps the upstream <speise id> and only changes its text (on
// 2026-12-14 "Zwei Valess Milchschnitzel" became "Gefüllte Paprika mit
// Spinat" under the same id). Two rules keep guests' photos and ratings with
// the food they were given for:
//
//   • sameDish() tells a corrected name (allergen codes, a typo, a word added)
//     from a different dish. A different dish gets its own `meals` row instead
//     of renaming the old one, which keeps the old dish's photos and ratings.
//   • takenOffDuringService() marks a dish that left the plan after the
//     canteen opened, so the app keeps it as "Nicht mehr da" (it was served,
//     people can still rate it) instead of dropping it like a correction made
//     before opening.
import { stripAllergenParens } from './text.ts';

// Words that say nothing about which dish it is.
const FILLER = new Set([
  'mit', 'und', 'oder', 'an', 'auf', 'aus', 'vom', 'von', 'der', 'die', 'das', 'dem', 'den',
  'des', 'dazu', 'in', 'im', 'am', 'zum', 'zur', 'nach', 'art', 'ein', 'eine', 'einer',
  'zwei', 'drei', 'vier', 'fünf', 'sechs', 'with', 'and', 'or', 'of', 'the', 'on', 'style',
]);

// Word starts shared by many different dishes ("Vegane Tortellini" and
// "Vegane Lasagne" are not one dish). Left out of the comparison.
const DESCRIPTOR_STARTS = [
  'vegan', 'vegetar', 'hausgemacht', 'frisch', 'gebraten', 'gebacken', 'knusprig', 'gegrillt',
  'geschmort', 'gefüllt', 'überbacken', 'bio', 'regional', 'mini', 'groß', 'klein', 'zart',
  'saftig', 'würzig', 'pikant', 'cremig', 'hell', 'dunkel', 'italienisch', 'asiatisch',
  'thailändisch', 'indisch', 'mediterran', 'orientalisch', 'herzhaft', 'süß',
];

function words(title: string): string[] {
  return stripAllergenParens(title).toLowerCase().normalize('NFC')
    .split(/[^\p{L}\p{N}]+/u)
    .filter((w) => w.length >= 3 && !FILLER.has(w));
}

function levenshtein(a: string, b: string): number {
  const row = Array.from({ length: b.length + 1 }, (_, i) => i);
  for (let i = 1; i <= a.length; i++) {
    let prev = row[0];
    row[0] = i;
    for (let j = 1; j <= b.length; j++) {
      const cur = row[j];
      row[j] = Math.min(row[j] + 1, row[j - 1] + 1, prev + (a[i - 1] === b[j - 1] ? 0 : 1));
      prev = cur;
    }
  }
  return row[b.length];
}

/** One word spelled two ways: equal, one a longer form of the other, or a typo. */
function sameWord(a: string, b: string): boolean {
  if (a === b) return true;
  if (a.length >= 5 && b.length >= 5 && (a.startsWith(b) || b.startsWith(a))) return true;
  const shorter = Math.min(a.length, b.length);
  return shorter >= 6 && levenshtein(a, b) <= (shorter >= 10 ? 2 : 1);
}

/**
 * Whether two titles of one upstream entry name the same dish. More than half
 * of the shorter title's telling words must appear in the other: a corrected
 * name passes, a swapped dish does not.
 */
export function sameDish(a: string, b: string): boolean {
  const all = [words(a), words(b)];
  const telling = all.map((ws) => ws.filter((w) => !DESCRIPTOR_STARTS.some((d) => w.startsWith(d))));
  const [wa, wb] = telling[0].length && telling[1].length ? telling : all;
  if (!wa.length || !wb.length) {
    return stripAllergenParens(a).toLowerCase() === stripAllergenParens(b).toLowerCase();
  }
  const [small, large] = wa.length <= wb.length ? [wa, wb] : [wb, wa];
  const shared = small.filter((w) => large.some((v) => sameWord(w, v))).length;
  return shared * 2 > small.length;
}

/** Göttingen's wall clock: the date (YYYY-MM-DD), the time (HH:MM) and the ISO weekday (Mon = 1). */
export function berlinClock(at: Date): { date: string; time: string; weekday: number } {
  const parts = Object.fromEntries(
    new Intl.DateTimeFormat('en-GB', {
      timeZone: 'Europe/Berlin',
      year: 'numeric', month: '2-digit', day: '2-digit',
      hour: '2-digit', minute: '2-digit', hourCycle: 'h23', weekday: 'short',
    }).formatToParts(at).map((p) => [p.type, p.value]),
  );
  const weekday = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'].indexOf(parts.weekday) + 1;
  return { date: `${parts.year}-${parts.month}-${parts.day}`, time: `${parts.hour}:${parts.minute}`, weekday };
}

/** When a canteen has no published hours: most counters open for lunch by then. */
export const DEFAULT_OPENING = '11:00';

/**
 * Whether a dish leaving the plan now was taken off while being served: it is
 * today's, the canteen has opened (`openTime` "HH:MM[:SS]", null when unknown)
 * and the rest of that canteen's day is still on the plan. A whole day
 * disappearing is a closure, and anything earlier is a correction of the plan.
 */
export function takenOffDuringService(
  servedOn: string,
  now: { date: string; time: string },
  openTime: string | null,
  restOfDayStillServed: boolean,
): boolean {
  if (servedOn !== now.date || !restOfDayStillServed) return false;
  return now.time >= (openTime ?? DEFAULT_OPENING).slice(0, 5);
}
