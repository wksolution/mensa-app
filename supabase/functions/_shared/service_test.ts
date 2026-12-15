// deno test supabase/functions/_shared/service_test.ts
import { assertEquals } from 'https://deno.land/std@0.224.0/assert/mod.ts';
import { berlinClock, sameDish, takenOffDuringService } from './service.ts';

Deno.test('a swapped dish under the same upstream id is a different dish', () => {
  // Zentralmensa "Vegetarisch", 2026-12-14
  assertEquals(sameDish('Zwei Valess Milchschnitzel (3,a.3,a,a.1,c,g)', 'Gefüllte Paprika mit Spinat (a,a.2,a.1,a.4,c,f,g)'), false);
  assertEquals(sameDish('Vegane Tortellini mit Gemüsefüllung (a.1,a,f,i)', 'Vegane Lasagne (a,a.1,i)'), false);
  assertEquals(sameDish('Gefüllte Paprika mit Spinat', 'Gefüllte Zucchini mit Spinat'), false);
  assertEquals(sameDish('Gebratener Fleischkäse vom Schwein (1,3)', 'Hähnchenbrust mit Currysauce'), false);
  assertEquals(sameDish('Spaghetti Bolognese', 'Spaghetti Carbonara'), false);
  // Zentralmensa "Vegan Kombi", 2026-12-14: the guest photo of the first dish ended up on the second.
  assertEquals(sameDish('Vegane Kartoffelpfanne mit Curry und Gemüse (5)', 'Vegane Falafelbällchen aus Kichererbsen (3,a.1,a)'), false);
});

Deno.test('a corrected name is still the same dish', () => {
  assertEquals(sameDish('Zwei Valess Milchschnitzel (3,a.3,a,a.1,c,g)', 'Zwei Valess Milchschnitzel (3,a.3,a,a.1,c,g,i)'), true);
  assertEquals(sameDish('Spagetti Bolognese', 'Spaghetti Bolognese (a,a.1)'), true);
  assertEquals(sameDish('Rindergulasch mit Champignons', 'Hausgemachtes Rindergulasch mit frischen Champignons (g)'), true);
  assertEquals(sameDish('Weihnachtsmenü', 'Weihnachtsmenü Knusprig gebratene Flugentenkeule'), true);
  assertEquals(sameDish('Vegane Gemüselasagne', 'Vegane Gemüse-Lasagne'), true);
  assertEquals(sameDish('Germknödel mit Vanillesauce', '4 Germknödel mit Sauerkirschfüllung und Vanillesauce'), true);
});

Deno.test('Göttingen wall clock across daylight saving', () => {
  assertEquals(berlinClock(new Date('2026-12-14T10:20:00Z')), { date: '2026-12-14', time: '11:20', weekday: 1 });
  assertEquals(berlinClock(new Date('2026-07-01T22:30:00Z')), { date: '2026-07-02', time: '00:30', weekday: 4 });
});

Deno.test('only a dish taken off after opening, with the day still served, counts as served', () => {
  const now = { date: '2026-12-14', time: '12:40' };
  assertEquals(takenOffDuringService('2026-12-14', now, '11:30:00', true), true);
  // corrected before the canteen opened
  assertEquals(takenOffDuringService('2026-12-14', { date: '2026-12-14', time: '09:30' }, '11:30:00', true), false);
  // the whole day went away: a closure, not a sold-out dish
  assertEquals(takenOffDuringService('2026-12-14', now, '11:30:00', false), false);
  // another day's plan
  assertEquals(takenOffDuringService('2026-12-15', now, '11:30:00', true), false);
  // no published hours: lunch time
  assertEquals(takenOffDuringService('2026-12-14', { date: '2026-12-14', time: '10:59' }, null, true), false);
  assertEquals(takenOffDuringService('2026-12-14', { date: '2026-12-14', time: '11:00' }, null, true), true);
});
