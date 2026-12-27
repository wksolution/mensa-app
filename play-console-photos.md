# Google Play Console: what to change for guest photos and ratings

For the release that adds meal photos, own star ratings and photo reports.
Open the app in the Play Console, then follow the paths below (left-hand
menu). Menu names were checked against Google's help pages on 2026-12-04.

**Before you start**

1. Deploy the backend: `./scripts/supabase-deploy.sh` (migration + `meal-photo-upload`).
2. Push `main`, so the new privacy policy section is online at
   <https://mensa.larskaesberg.de/datenschutz.html#fotos> before Google
   reviews the app (GitHub Pages publishes `docs/`; since 2026-12-27 the privacy
   policy is `docs/datenschutz.html`, in English `docs/privacy.html`, and
   `docs/impressum.html` is the imprint, which forwards the old anchor).

---

## 1. Privacy policy

**Path:** Monitor and improve › Policy and programs › App content › Privacy policy › Manage

| Field | Value |
|---|---|
| Privacy policy URL | `https://mensa.larskaesberg.de/datenschutz.html` (was `impressum.html` until 2026-12-27; change it once the new page is online) |

Google also wants the policy linked **inside the app**. That is now done
(Settings › Rechtliches › Datenschutzerklärung, and on the photo rules screen).

---

## 2. Data safety

**Path:** Monitor and improve › Policy and programs › App content › Data safety › Manage (or Start)

Keep everything already declared and add the following. The form has four
pages: *Data collection and security*, *Data types*, *Data usage and handling*,
*Store listing preview*.

### Page "Data collection and security"

German console labels in brackets.

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? (Werden in deiner App erforderliche Nutzerdaten erhoben oder geteilt?) | **Yes** (Ja) |
| Is all of the user data collected by your app encrypted in transit? (… bei der Übertragung verschlüsselt?) | **Yes** (Ja) |
| Which account creation methods does your app support? (Welche der folgenden Methoden zur Kontoerstellung …?) | Only **My app does not allow users to create an account** (Nutzer können in meiner App kein Konto erstellen). The random install ID is not an account (no sign-in) |
| Can users log in with accounts created outside the app? (Können sich Nutzer mit Konten anmelden, die außerhalb der App erstellt wurden?) | **No** (Nein) |
| Do you provide a way for users to request that their data is deleted? (Können Nutzer bei dir anfordern, dass ihre Daten gelöscht werden?) | **Yes** (Ja). Sections 5 and 14 of the privacy policy explain how: "Löschen" below your own photo, or email. If it asks for a link: `https://mensa.larskaesberg.de/datenschutz.html#fotos` |
| Additional badges (Zusätzliche Logos) | Skip both (independent security review, UPI) |

### Page "Data types": tick these

| Category › Data type | What it is in the app |
|---|---|
| **Photos and videos › Photos** | guests' meal photos |
| **App activity › Other actions** | star ratings and photo reports (Google lists "likes" here) |
| **Device or other IDs › Device or other IDs** | the random installation ID |

### Page "Data usage and handling": answers per type

Use the same answers for all three types; only the purposes differ.

| Question | Answer |
|---|---|
| Is this data collected, shared, or both? | **Collected** only. Supabase (hosting) and OpenAI (photo check) process it on your instructions, and Google says transfers to such a service provider are not "sharing" |
| Is this data processed ephemerally? | **No** |
| Is this data required for your app, or can users choose whether it's collected? | **Users can choose whether this data is collected** (nothing is sent unless someone uploads, rates or reports) |

| Data type | Why is this user data collected? |
|---|---|
| Photos | **App functionality** |
| Other actions | **App functionality** |
| Device or other IDs | **App functionality**, **Fraud prevention, security, and compliance** |

Click **Next** until you reach *Store listing preview*, check it, and click **Save**.

---

## 3. Content rating

**Path:** Monitor and improve › Policy and programs › App content › Content rating › Start new questionnaire

- Email address: the same as last time.
- Category: **the same as before**. Do **not** switch to "Social Networking,
  Forums, and UGC Sharing": that category is for apps whose main purpose is a
  social network.
- Copy the earlier answers, except for the question on **users interacting or
  exchanging content** (sharing images with other users): answer **Yes**,
  because guest photos are shown to everyone.
- Location sharing with other users: **No**. Digital purchases: **No**.
- **Save draft › Submit.** The age rating should stay the same; the listing
  may add a note that users interact.

---

## 4. Target audience and content

**Path:** Monitor and improve › Policy and programs › App content › Target audience and content › Manage

- Target age: tick **only 13 and older**, or older groups. If any under-13
  group is ticked, the Families policy applies, with extra rules for social
  features. No change if under-13 groups are already unticked.

---

## 5. Nothing to change here

- **Camera permission:** no declaration form. CAMERA is not on Google's list
  of permissions that need one. The app takes photos only with its own camera
  screen and doesn't read the photo library, so no READ_MEDIA_IMAGES form is
  needed either.
- **Sign-in details** (formerly "App access"): still no login, so all
  features are available to reviewers.
- **Ads:** unchanged.
- **User-generated content:** there is no form. The policy is met inside the
  app:
  - rules that define what's not allowed, accepted before the first upload;
  - an automatic check before a photo goes live;
  - a "Melden"/"Report" button on every guest photo;
  - automatic removal after five reports, and a review list for you
    (`photo_reports_open` in Supabase);
  - no more uploads for installs whose photos were taken down twice.

---

## 6. Store listing (optional, recommended)

**Path:** Grow users › Store presence › Main store listing (shown as "Store listings" in some places) › Full description

Add this paragraph to the German full description:

```
NEU: Fotos von Gästen und eigene Bewertungen
Sieh, wie ein Gericht wirklich aussieht: Gäste fotografieren ihr Essen direkt in der App, auch Beilagen und Desserts. Jedes Foto wird vor dem Erscheinen automatisch geprüft, und unpassende Fotos kannst du melden. Bewerte Gerichte mit 1 bis 5 Sternen – die Durchschnittsnote siehst du direkt beim Gericht.
```

And this one to the English listing, if you have one:

```
NEW: Photos by guests and our own ratings
See what a dish really looks like: guests photograph their food right in the app, including sides and desserts. Every photo is checked automatically before it appears, and you can report photos that don't belong. Rate dishes from 1 to 5 stars and see the average right next to the dish.
```

A new screenshot of a dish with its photo gallery would help too.

---

## 7. Release notes

**Path:** Test and release › Production › Create new release › "What's new in this release?"

Up to 500 characters per language. Use the language tags your listing already has:

```
<de-DE>
Neu: Fotografiere dein Essen und teile es mit anderen – für Gerichte, Beilagen und Desserts. Wische durch die Fotos von Gästen und das KI-Bild. Bewerte Gerichte mit 1 bis 5 Sternen. Unpassende Fotos kannst du melden.
</de-DE>
<en-US>
New: photograph your food and share it – for dishes, sides and desserts. Swipe through guests' photos and the AI image. Rate dishes from 1 to 5 stars. Report photos that don't belong.
</en-US>
```

---

## Checklist

- [ ] Backend deployed; privacy page with section 14 online
- [ ] Data safety: Photos, Other actions, Device or other IDs
- [ ] Content rating: new questionnaire submitted
- [ ] Target audience: no under-13 groups
- [ ] Store listing text (optional) and release notes
- [ ] Publishing overview › Send changes for review

Sources (Google help pages): App content 9859455 · Data safety 10787469 ·
Content rating 188189 / 6161115 · Target audience 9867159 · UGC policy 9876937 ·
Permissions policy 9888170 · Release notes 9859348.
