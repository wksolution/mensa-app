// deno test supabase/functions/_shared/menu_test.ts
// Fixtures are verbatim <essen2>/<essen2_eng> values from the live API.
import { assertEquals } from 'https://deno.land/std@0.224.0/assert/mod.ts';
import {
  classifyCourse,
  foldMenuLabel,
  isMenuLabel,
  isNonDishEntry,
  isRealSide,
  parseAccompaniments,
  isCombinedDish,
  photoItemsOf,
  sideImageFile,
  withoutMenuLabel,
} from './menu.ts';

Deno.test('classifyCourse maps the upstream counters', () => {
  assertEquals(classifyCourse('Stärkebeilage'), 'side');
  assertEquals(classifyCourse('Gemüsebeilage'), 'side');
  assertEquals(classifyCourse('Salat'), 'salad');
  assertEquals(classifyCourse('Extra Salat'), 'salad');
  assertEquals(classifyCourse('Dessert'), 'dessert');
  assertEquals(classifyCourse('Dessertbuffet Bistro HAWK'), 'dessert');
  assertEquals(classifyCourse('Spezial Eintopf HAWK'), 'soup');
  assertEquals(classifyCourse('Nds-Menü MaT Turm-Menü Vegetarisch Kombi'), 'main');
  // A sweet *main* (3,00 €), not a dessert.
  assertEquals(classifyCourse('Green Spezial Süß'), 'main');
});

Deno.test('isNonDishEntry catches the closed-day placeholder only', () => {
  assertEquals(isNonDishEntry('Heute leider geschlossen', ''), true);
  assertEquals(isNonDishEntry('Geschlossen', ''), true);
  assertEquals(isNonDishEntry('Veganes Schnitzel', 'Turm Vegan'), false);
});

Deno.test('main: plain comma list stays a side list', () => {
  assertEquals(
    parseAccompaniments('Sauce Cafe de Paris (a.1,a,f,g), Zitronenecke, Herzogin-Kartoffeln (3), Püree aus jungen Erbsen', 'main'),
    { sides: ['Sauce Cafe de Paris', 'Zitronenecke', 'Herzogin-Kartoffeln', 'Püree aus jungen Erbsen'], alternatives: [] },
  );
});

Deno.test('main: leading "auf" is not a side', () => {
  assertEquals(
    parseAccompaniments('auf, Curryreis mit Ananasstücken, Frühlingszwiebelröllchen', 'main'),
    { sides: ['Curryreis mit Ananasstücken', 'Frühlingszwiebelröllchen'], alternatives: [] },
  );
  assertEquals(
    parseAccompaniments('on, rice with curry and diced pineapple, spring onion', 'main', 'en'),
    { sides: ['rice with curry and diced pineapple', 'spring onion'], alternatives: [] },
  );
});

Deno.test('main: leading "mit" and sauce choices', () => {
  assertEquals(
    parseAccompaniments('mit hausgemachte Pflaumen-Pfeffersauce (3,a.1,a,f) oder hausgemachte süß-saure Sauce (1,3,a.1,a,f,k)', 'main'),
    { sides: ['hausgemachte Pflaumen-Pfeffersauce oder hausgemachte süß-saure Sauce'], alternatives: [] },
  );
  assertEquals(
    parseAccompaniments('goat cheese honey sauce (g), or, fruity tomato basil sugo, tomato  cucumber salad', 'main', 'en'),
    { sides: ['goat cheese honey sauce or fruity tomato basil sugo', 'tomato cucumber salad'], alternatives: [] },
  );
});

Deno.test('main: dressing joins the salad before it', () => {
  assertEquals(
    parseAccompaniments('Ratatouillesauce (j), Spiralnudeln bunt (a.1,a), Blattsalatmix, Frenchdressing (3,c,g,j)', 'main'),
    { sides: ['Ratatouillesauce', 'Spiralnudeln bunt', 'Blattsalatmix mit Frenchdressing'], alternatives: [] },
  );
});

Deno.test('soup: "zusätzlich" marks an optional extra', () => {
  assertEquals(
    parseAccompaniments('Mehrkornbrötchen (a.1,a,a.4,a.2,a.3,k), zusätzlich, Geflügelwürstchen  Wiener Art (1,3,i)', 'soup'),
    { sides: ['Mehrkornbrötchen', 'zusätzlich Geflügelwürstchen Wiener Art'], alternatives: [] },
  );
});

Deno.test('main: buffet "X auf Y" pairs become alternatives', () => {
  const { sides, alternatives } = parseAccompaniments(
    'auf, Harissa Minz-Couscous (1,3,a.1,a), Vegane Cauli Wings Barbecue (3,a.1,a), auf, Zartweizen mit buntem Gemüse (a.1,a), ' +
      'Veganer marinierter Tofu gebraten (a.1,a,f,k,l), auf, Gebratene Chinanudeln mit Edamame (a,a.1,f), auf, Curryreis, ' +
      'Veganes Schnitzel (3,a.1,a) mit Vegane Champignons a la creme mit Gemüsestreifen (3,f,i)',
    'main',
  );
  assertEquals(sides, ['Harissa Minz-Couscous']);
  assertEquals(alternatives, [
    'Vegane Cauli Wings Barbecue auf Zartweizen mit buntem Gemüse',
    'Veganer marinierter Tofu gebraten auf Gebratene Chinanudeln mit Edamame auf Curryreis',
    'Veganes Schnitzel mit Vegane Champignons a la creme mit Gemüsestreifen',
  ]);
});

Deno.test('side counter: every item is an option, condiments attach', () => {
  assertEquals(
    parseAccompaniments('Pommes frites (3), Tomatennudeln (a.1,a), Kräuterpüree (3,g,l)', 'side'),
    { sides: [], alternatives: ['Pommes frites', 'Tomatennudeln', 'Kräuterpüree'] },
  );
  assertEquals(
    parseAccompaniments('Country frites (3), Curryreis, Nudeln Penne Rigate (a.1,a), Kräuterpesto (4)', 'side'),
    { sides: [], alternatives: ['Country frites', 'Curryreis', 'Nudeln Penne Rigate mit Kräuterpesto'] },
  );
  assertEquals(
    parseAccompaniments('Blattsalatmix, Frenchdressing (3,c,g,j)', 'salad'),
    { sides: [], alternatives: ['Blattsalatmix mit Frenchdressing'] },
  );
});

Deno.test('dessert: topping for the headline, "oder" separates options', () => {
  assertEquals(
    parseAccompaniments(
      'mit veganer Vanillesauce (3,f) oder Hausgemachter Fruchtquark Ananas (g) mit vegane Schokoraspeln (f) oder ' +
        'Vegane Götterspeise Waldmeister (2) mit veganer Schlagcreme oder Veganer Joghurt mit Himbeeren und veganen Oreos (a,a.3,a.1,f,h.1,h)',
      'dessert',
    ),
    {
      sides: ['veganer Vanillesauce'],
      alternatives: [
        'Hausgemachter Fruchtquark Ananas mit vegane Schokoraspeln',
        'Vegane Götterspeise Waldmeister mit veganer Schlagcreme',
        'Veganer Joghurt mit Himbeeren und veganen Oreos',
      ],
    },
  );
});

Deno.test('dessert: "und" adds a topping or, before a dessert noun, a new option', () => {
  assertEquals(
    parseAccompaniments(
      'mit veganer Vanillesauce (3,f) oder Hausgemachter Fruchtquark Heidelbeer (g) mit Brombeeren, und, weiße Schokoraspeln (g) oder Vanillejoghurt (g) mit Kirschsauce',
      'dessert',
    ).alternatives,
    ['Hausgemachter Fruchtquark Heidelbeer mit Brombeeren und weiße Schokoraspeln', 'Vanillejoghurt mit Kirschsauce'],
  );
  assertEquals(
    parseAccompaniments(
      'mit frischen Johannisbeeren oder Hausgemachter Fruchtquark Aprikose (g) mit gehackten Pistazien (h.7,h), und, Kokos-Joghurt Dessert (g) mit Schokoladensauce',
      'dessert',
    ).alternatives,
    ['Hausgemachter Fruchtquark Aprikose mit gehackten Pistazien', 'Kokos-Joghurt Dessert mit Schokoladensauce'],
  );
});

Deno.test('dessert: English variant with comma-separated connectors', () => {
  assertEquals(
    parseAccompaniments(
      'or, vegan chocolat pudding (a.3,a), with, vegan vanilla sauce (3,f), flaked almonds (h.1,h), or, homemade fruit quark with mixed berries (g), with, chocolate rolls (g)',
      'dessert',
      'en',
    ),
    {
      sides: [],
      alternatives: [
        'vegan chocolat pudding with vegan vanilla sauce, flaked almonds',
        'homemade fruit quark with mixed berries with chocolate rolls',
      ],
    },
  );
});

Deno.test('dessert without "oder" is just toppings', () => {
  assertEquals(parseAccompaniments('mit Kirschtopping', 'dessert'), { sides: ['Kirschtopping'], alternatives: [] });
});

Deno.test('empty input', () => {
  assertEquals(parseAccompaniments('', 'main'), { sides: [], alternatives: [] });
  assertEquals(parseAccompaniments(null, 'side'), { sides: [], alternatives: [] });
});

Deno.test('isRealSide keeps sides, drops sauces, dips, garnish, bread and extras', () => {
  for (const side of [
    'Butterkartoffeln', 'Pestokartoffeln', 'Senf-Kartoffeln', 'Pommes frites', 'Spätzle', 'Naturreis',
    'Koriander Wildreismischung', 'Fingermöhren', 'Rosenkohlröschen mit Speck', 'Kartoffelsalat mit Mayonnaise',
    'Blattsalatmix mit Frenchdressing', 'Gurkensalat in Sauerrahm', 'Green Fusion Slaw',
  ]) assertEquals(isRealSide(side), true, side);
  for (const notSide of [
    'Remouladensauce', 'vegane Remouladensauce', 'Mediterrane Gemüsesauce', 'Tomatensauce Parmerosa',
    'Kräuterquark Dip', 'Hausgemachter Kräuterquark', 'Mango-Curryketchup', 'Pfeffer Hollandaise', 'Portion Senf',
    'Zitronenecke', 'frische Petersilie', 'Frühlingszwiebelröllchen', 'Tagesdessert', 'Ciabattabrot',
    'zusätzlich Geflügelwürstchen Wiener Art', 'Ziegenkäse-Honig-Sauce oder fruchtige Tomaten-Basilikum-Sugo',
  ]) assertEquals(isRealSide(notSide), false, notSide);
});

Deno.test('photoItemsOf: counter options, real sides of a main, dessert options', () => {
  assertEquals(
    photoItemsOf({ course: 'side', clean_title: 'Senf-Kartoffeln', title: 'Senf-Kartoffeln (j)', sides: [], alternatives: ['Pommes frites'] }),
    [{ name: 'Senf-Kartoffeln', course: 'side' }, { name: 'Pommes frites', course: 'side' }],
  );
  assertEquals(
    photoItemsOf({ course: 'main', clean_title: 'Kibbelinge', title: 'Kibbelinge', sides: ['Remouladensauce', 'Zitronenecke', 'Butterkartoffeln', 'Tomatensalat'], alternatives: [] }),
    [{ name: 'Butterkartoffeln', course: 'side' }, { name: 'Tomatensalat', course: 'salad' }],
  );
  // Named like the app's counterOptions(…, De): "<title> mit <topping>", then the others.
  assertEquals(
    photoItemsOf({ course: 'dessert', clean_title: 'Rote Grütze', title: 'x', sides: ['veganer Vanillesauce'], alternatives: ['Fruchtquark Ananas'] }),
    [{ name: 'Rote Grütze mit veganer Vanillesauce', course: 'dessert' }, { name: 'Fruchtquark Ananas', course: 'dessert' }],
  );
  assertEquals(sideImageFile('Senf-Kartoffeln'), 'senf_kartoffeln.jpg');
  // The Pastabuffet's pastas and sauces are buffet items, not sides.
  assertEquals(
    photoItemsOf({ course: 'main', clean_title: 'Pastabuffet', title: 'Pastabuffet', sides: ['Spaghetti', 'Spinatnudeln'], alternatives: [] }),
    [],
  );
  // A Frittenchef plate's topping is part of the dish (Zentralmensa, 2027-01-11).
  const fritten = {
    course: 'main', clean_title: 'Pommes Cajunstyle', title: 'Pommes Cajunstyle (3)', alternatives: [],
    sides: ['Pulled Pork mit Sauce Hollandaise und gebratenem Blumenkohl oder veganer Sojabolognese und veganem Gouda'],
  };
  assertEquals(photoItemsOf(fritten, 'Frittenchef ZM'), []);
  assertEquals(isCombinedDish('Frittenchef ZM'), true);
  assertEquals(isCombinedDish('Menü'), false);
});

// Cases seen on 2026-11-26.
Deno.test('salad counter: a sauce right after the headline belongs to it', () => {
  assertEquals(
    parseAccompaniments('vegane Remouladensauce (3,9,f,j), Bohnensalat (9)', 'salad'),
    { sides: ['vegane Remouladensauce'], alternatives: ['Bohnensalat'] },
  );
});

Deno.test('side counter: a comma inside one description is not a new option', () => {
  assertEquals(
    parseAccompaniments(
      'Veganer würziger grüner Spargel mit Cocktailtomaten, Orangen und Cashew-Kernen (1,h,h.4,j,k), Broccoligemüse mit veganer Sauce Hollandaise',
      'side',
    ).alternatives,
    ['Veganer würziger grüner Spargel mit Cocktailtomaten, Orangen und Cashew-Kernen', 'Broccoligemüse mit veganer Sauce Hollandaise'],
  );
});

Deno.test('dessert: desserts listed without "oder" are still separate options', () => {
  assertEquals(
    parseAccompaniments(
      'mit, frischen Johannisbeeren, Hausgemachter Fruchtquark Waldbeeren (g), mit, vegane Schokoraspeln (f), Haselnussjoghurt (g,h.2,h), mit, Oreo (a,a.1,f)',
      'dessert',
    ),
    {
      sides: ['frischen Johannisbeeren'],
      alternatives: ['Hausgemachter Fruchtquark Waldbeeren mit vegane Schokoraspeln', 'Haselnussjoghurt mit Oreo'],
    },
  );
  assertEquals(
    parseAccompaniments('mit, veganer Schlagcreme, veganes Schokomousse (a.3,a), mit (a.1,a), Mangoragout (3)', 'dessert'),
    { sides: ['veganer Schlagcreme'], alternatives: ['veganes Schokomousse mit Mangoragout'] },
  );
});

Deno.test('isRealSide: dish-name continuations and meat add-ons are not sides', () => {
  assertEquals(isRealSide('Utrechter Art mit Champignons Tomaten und Gouda überbacken mit cremiger Kräutersauce'), false);
  assertEquals(isRealSide('Hähnchen mit Mangochutney mit Koriander'), false);
  assertEquals(isRealSide('Rosenkohlröschen mit Speck'), true);
});

Deno.test('photoItemsOf: "A oder B" in a dish offers two sides; sauces at a counter are dropped', () => {
  assertEquals(
    photoItemsOf({ course: 'main', clean_title: 'Knusperstäbchen', title: 'x', alternatives: [],
      sides: ['Gemüse Kräutersauce', 'Kartoffelpüree mit Röstzwiebeln oder Bulgur mit Quinoa und Minze', 'Selleriesalat mit Schmand'] })
      .map((i) => i.name),
    ['Kartoffelpüree mit Röstzwiebeln', 'Bulgur mit Quinoa und Minze', 'Selleriesalat mit Schmand'],
  );
  assertEquals(
    photoItemsOf({ course: 'side', clean_title: 'Pommes frites', title: 'x', sides: [], alternatives: ['vegane Remouladensauce', 'Reis'] })
      .map((i) => i.name),
    ['Pommes frites', 'Reis'],
  );
});

Deno.test('main: "Gurken-, Fenchel-, Apfelsalat" is one salad, not three items', () => {
  assertEquals(
    parseAccompaniments('Aioli-Knoblauch Dip (3,c,g,j), Mini Hash Browns (3), Gurken-, Fenchel-, Apfelsalat (3,g)', 'main'),
    { sides: ['Aioli-Knoblauch Dip', 'Mini Hash Browns', 'Gurken-, Fenchel-, Apfelsalat'], alternatives: [] },
  );
  assertEquals(sideImageFile('Gurken-, Fenchel-, Apfelsalat'), 'gurken_fenchel_apfelsalat.jpg');
  // A hyphen inside a word is no cut: "Rosmarin-Kartoffeln" stays apart from the next item.
  assertEquals(
    parseAccompaniments('Rosmarin-Kartoffeln (5), Apfelsalat (3,g)', 'main').sides,
    ['Rosmarin-Kartoffeln', 'Apfelsalat'],
  );
});

Deno.test('"Weihnachtsmenü" alone is a label: the dish moves from essen2 into the title', () => {
  // Verbatim from 2026-12-09: the title said only "Weihnachtsmenü" for every Christmas dish.
  assertEquals(
    foldMenuLabel(
      'Weihnachtsmenü',
      'Knusprig gebratene Flugentenkeule, Orangensauce (g), Salzkartoffeln (5), hausgemachter Grünkohl (5,a.3,a,j)',
    ),
    {
      title: 'Weihnachtsmenü Knusprig gebratene Flugentenkeule',
      description: 'Orangensauce (g), Salzkartoffeln (5), hausgemachter Grünkohl (5,a.3,a,j)',
    },
  );
  // Codes with commas stay with their item, and the result is the title another
  // canteen already uses for the same dish, so both share one image.
  assertEquals(
    foldMenuLabel('Weihnachtsmenü', 'Veganes Schnitzel (3,a.1,a), Soja-Rahmsauce mit Preiselbeeren (3,f)'),
    { title: 'Weihnachtsmenü Veganes Schnitzel (3,a.1,a)', description: 'Soja-Rahmsauce mit Preiselbeeren (3,f)' },
  );
  assertEquals(
    foldMenuLabel('Christmas menu', 'fried canard, orange sauce (g)', ': ', true),
    { title: 'Christmas menu: fried canard', description: 'orange sauce (g)' },
  );
  // A real dish keeps its title and description.
  const schnitzel = { title: 'Weihnachtsmenü Veganes Schnitzel (3,a.1,a)', description: 'Soja-Rahmsauce (3,f)' };
  assertEquals(foldMenuLabel(schnitzel.title, schnitzel.description), schnitzel);
  assertEquals(foldMenuLabel('Gemüselasagne', 'Tomatensauce'), { title: 'Gemüselasagne', description: 'Tomatensauce' });
  assertEquals(foldMenuLabel('Weihnachtsmenü', ''), { title: 'Weihnachtsmenü', description: '' });
  assertEquals(isMenuLabel('Ostermenü'), true);
  assertEquals(isMenuLabel('Gemüse'), false);
});

Deno.test('withoutMenuLabel leaves the dish', () => {
  assertEquals(withoutMenuLabel('Weihnachtsmenü Knusprig gebratene Flugentenkeule'), 'Knusprig gebratene Flugentenkeule');
  assertEquals(withoutMenuLabel('Christmas menu: fried canard'), 'fried canard');
  assertEquals(withoutMenuLabel('Weihnachtsmenü'), 'Weihnachtsmenü');
  assertEquals(withoutMenuLabel('Gemüselasagne aus dem Ofen'), 'Gemüselasagne aus dem Ofen');
  assertEquals(withoutMenuLabel('Menu of the day'), 'Menu of the day');
});
