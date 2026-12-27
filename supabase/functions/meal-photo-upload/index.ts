// supabase/functions/meal-photo-upload/index.ts
//
// Takes a guest's photo of a dish — or of a side dish or dessert — checks it
// with OpenAI's Decisions API and, if it passes, adds it to that dish's gallery.
//
//   POST /functions/v1/meal-photo-upload?meal_id=<uuid>&device_id=<uuid>[&meal_date_id=<uuid>]
//   POST /functions/v1/meal-photo-upload?side=<German side name>&device_id=<uuid>
//   Content-Type: image/jpeg   (body: the photo, at most 6 MB)
//
// Sides have no row of their own: `side` is the name exactly as the app's
// sides and desserts screens list it (MenuStructure.sideBoard / dessertBoard,
// mirrored by photoItemsOf), and the photo is filed under its name slug.
//
// Answers (always JSON):
//   200 { status: "approved", photo_path }       live now (meals.photo_paths / side_dishes)
//   200 { status: "rejected", reason }           ask for a new photo; reason is one of
//                                                inappropriate | not_photo | not_food |
//                                                people | unsure | wrong_dish |
//                                                unreadable | not_served |
//                                                blocked (this install may not upload)
//   429 { status: "rate_limited" }               too many tries today (this device / overall)
//   4xx/5xx { status: "error", error }
//
// Rules:
//   • only dishes served today or yesterday (Göttingen time) take photos;
//   • DEVICE_DAILY_LIMIT attempts per device and PHOTO_DAILY_CAP attempts in
//     total per 24 h — every attempt is a paid Decisions call;
//   • the photo is re-encoded (≤ 800 px, JPEG) before anything else, which
//     also strips EXIF;
//   • rejected photos are never stored, only the verdict is logged in
//     meal_photos for tuning the thresholds;
//   • an install with BAN_AFTER_HIDDEN photos taken down (reported by guests
//     or hidden by hand — not ones it withdrew itself, and not ones hidden
//     after a single "shows a person" report until someone has looked at
//     them) can't upload any more.
//
// Taking a photo down: `update meal_photos set status = 'hidden' where id = …`
// — a trigger takes it out of the gallery. Guests' reports: see report_photo
// and the photo_reports_open view in the migration.
//
// Deleting your own photo:
//
//   DELETE /functions/v1/meal-photo-upload?path=<storage path>&device_id=<uuid>
//
//   200 { status: "deleted" }   gone from the galleries and from storage (also
//                               when it was already gone)
//   403 { status: "error" }     the photo was uploaded by another install
//
// The row stays, as status 'hidden' with reason 'withdrawn': it doesn't count
// towards the upload ban. A photo already taken down after reports is left
// for review as it is — except one hidden after a single "shows a person"
// report (reason 'person_reported', see 20261227_person_report_hides_at_once):
// the uploader agreeing that it should go is the review, and the person shown
// is served best by the file being gone.
//
// Env: SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY, OPENAI_API_KEY.
// Optional: DECISION_MODEL (gpt-6-luna), DEVICE_DAILY_LIMIT (10),
// PHOTO_DAILY_CAP (300), BAN_AFTER_HIDDEN (2), PHOTO_MEAL_MIN (0.8), PHOTO_INAPPROPRIATE_MAX (0.2),
// PHOTO_PERSON_MAX (0.5), PHOTO_WRONG_DISH_MAX (0.85).

// deno-lint-ignore-file no-explicit-any
import { log, supabase } from '../_shared/supabase.ts';
import { stripAllergenParens } from '../_shared/text.ts';
import { photoItemsOf, sideImageFile } from '../_shared/menu.ts';
import {
  buildDecisionRequest,
  decide,
  DECISIONS_URL,
  DecisionResponse,
  DishContext,
  RejectReason,
  thresholdsFromEnv,
} from '../_shared/photo_check.ts';
import { recompress, toBase64 } from '../_shared/photo_image.ts';

const BUCKET = 'mensa-food';
const FOLDER = 'community';
const MAX_UPLOAD_BYTES = 6 * 1024 * 1024;
const DECISION_MODEL = Deno.env.get('DECISION_MODEL') ?? 'gpt-6-luna';
const DEVICE_DAILY_LIMIT = Number(Deno.env.get('DEVICE_DAILY_LIMIT') ?? '10');
const PHOTO_DAILY_CAP = Number(Deno.env.get('PHOTO_DAILY_CAP') ?? '300');
const BAN_AFTER_HIDDEN = Number(Deno.env.get('BAN_AFTER_HIDDEN') ?? '2');
const THRESHOLDS = thresholdsFromEnv((k) => Deno.env.get(k));
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const MAX_SIDE_NAME = 300;

const CORS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type',
  'Access-Control-Allow-Methods': 'POST, DELETE, OPTIONS',
};

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...CORS, 'Content-Type': 'application/json' },
  });
}

const fail = (status: number, error: string) => json({ status: 'error', error }, status);

/** yyyy-MM-dd in Göttingen, `daysAgo` days back. */
function berlinDate(daysAgo = 0): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Berlin' })
    .format(new Date(Date.now() - daysAgo * 86_400_000));
}

async function sha256Hex(s: string): Promise<string> {
  const buf = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(s));
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

async function attemptsSince(since: string, deviceId?: string): Promise<number> {
  let q = supabase.from('meal_photos').select('id', { count: 'exact', head: true }).gte('created_at', since);
  if (deviceId) q = q.eq('device_id', deviceId);
  const { count, error } = await q;
  if (error) throw error;
  return count ?? 0;
}

/** Hidden after one "shows a person" report and not looked at yet (report_photo). */
const PERSON_REPORTED = 'person_reported';

/**
 * This install's photos that were taken down, not counting ones it withdrew
 * itself, nor ones a single report hid until review: one guest's word must
 * not be enough to lock another out.
 */
async function takenDown(deviceId: string): Promise<number> {
  const { count, error } = await supabase
    .from('meal_photos')
    .select('id', { count: 'exact', head: true })
    .eq('device_id', deviceId)
    .eq('status', 'hidden')
    .or(`reason.is.null,reason.not.in.(withdrawn,${PERSON_REPORTED})`);
  if (error) throw error;
  return count ?? 0;
}

/** What a photo is of: the columns it's filed under, what Decisions is told, and its storage folder. */
interface Subject {
  columns: Record<string, unknown>;
  dish: DishContext;
  folder: string;
}

/** A dish on a plan today or yesterday (Göttingen), or null when it isn't. */
async function dishSubject(mealId: string, mealDateParam: string | null): Promise<Subject | null> {
  const { data: meal, error: mealErr } = await supabase
    .from('meals')
    .select('id, title, clean_title, title_en, course, sides')
    .eq('id', mealId)
    .maybeSingle();
  if (mealErr) throw mealErr;
  if (!meal) return null;

  const { data: served, error: servedErr } = await supabase
    .from('meal_dates')
    .select('id')
    .eq('meal_id', mealId)
    .gte('served_on', berlinDate(1))
    .lte('served_on', berlinDate(0));
  if (servedErr) throw servedErr;
  if (!served || served.length === 0) return null;
  const mealDateId = mealDateParam && served.some((r: any) => r.id === mealDateParam) ? mealDateParam : served[0].id;

  return {
    columns: { meal_id: mealId, meal_date_id: mealDateId },
    dish: {
      title: (meal.clean_title?.trim() || stripAllergenParens(meal.title ?? '')).trim(),
      titleEn: meal.title_en ? stripAllergenParens(meal.title_en) : null,
      course: meal.course,
      sides: meal.sides,
    },
    folder: `${FOLDER}/${mealId}`,
  };
}

/** A side dish or dessert offered at any canteen today or yesterday, matched by its photo slug. */
async function sideSubject(name: string): Promise<Subject | null> {
  const file = sideImageFile(name);
  const { data, error } = await supabase
    .from('meal_dates')
    .select('id, category, meals(title, clean_title, course, sides, alternatives)')
    .gte('served_on', berlinDate(1))
    .lte('served_on', berlinDate(0));
  if (error) throw error;
  for (const row of (data ?? []) as any[]) {
    if (!row.meals) continue;
    const item = photoItemsOf(row.meals, row.category).find((it) => sideImageFile(it.name) === file);
    if (!item) continue;
    const key = file.replace(/\.jpg$/, '');
    return {
      columns: { side_key: key, side_name: item.name, meal_date_id: row.id },
      dish: { title: item.name, course: item.course },
      folder: `${FOLDER}/sides/${key}`,
    };
  }
  return null;
}

async function recordRejection(row: Record<string, unknown>, reason: RejectReason | 'unreadable', verdict?: unknown) {
  const { error } = await supabase.from('meal_photos').insert({ ...row, status: 'rejected', reason, verdict });
  if (error) log('meal_photos insert (rejected) failed', error);
}

async function askDecisions(apiKey: string, body: Record<string, unknown>): Promise<DecisionResponse> {
  let lastErr: unknown;
  for (let attempt = 0; attempt < 2; attempt++) {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), 30_000);
    try {
      const res = await fetch(DECISIONS_URL, {
        method: 'POST',
        headers: { Authorization: `Bearer ${apiKey}`, 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
        signal: ctrl.signal,
      });
      if (res.ok) return await res.json();
      const text = await res.text();
      lastErr = new Error(`Decisions HTTP ${res.status}: ${text.slice(0, 500)}`);
      if (res.status !== 429 && res.status < 500) break; // bad request, auth, unknown model: retrying won't help
    } catch (e) {
      lastErr = e;
    } finally {
      clearTimeout(timer);
    }
  }
  throw lastErr;
}

/** The uploader deletes their own photo (see the header). */
async function deleteOwnPhoto(url: URL): Promise<Response> {
  const deviceId = (url.searchParams.get('device_id') ?? '').toLowerCase();
  const path = url.searchParams.get('path') ?? '';
  if (!UUID_RE.test(deviceId)) return fail(400, 'device_id must be a UUID');
  if (!path.startsWith(`${FOLDER}/`) || path.includes('..')) return fail(400, 'not a guest photo');

  const { data: photo, error } = await supabase
    .from('meal_photos')
    .select('id, device_id, status, reason')
    .eq('path', path)
    .maybeSingle();
  if (error) throw error;
  if (!photo) return json({ status: 'deleted' });
  if (photo.device_id !== deviceId) return fail(403, 'not your photo');

  if (photo.status === 'approved' || (photo.status === 'hidden' && photo.reason === PERSON_REPORTED)) {
    // The trigger takes it out of the dish's (or side's) gallery.
    const { error: upErr } = await supabase
      .from('meal_photos')
      .update({ status: 'hidden', reason: 'withdrawn' })
      .eq('id', photo.id);
    if (upErr) throw upErr;
  } else if (photo.reason !== 'withdrawn') {
    // Taken down after reports or by hand: not shown anyway, kept for review.
    return json({ status: 'deleted' });
  }
  const rm = await supabase.storage.from(BUCKET).remove([path]);
  if (rm.error) log('storage remove failed', rm.error);
  log(`🗑 ${path} withdrawn by its uploader`);
  return json({ status: 'deleted' });
}

Deno.serve(async (req) => {
  if (req.method === 'OPTIONS') return new Response('ok', { headers: CORS });
  if (req.method === 'DELETE') {
    try {
      return await deleteOwnPhoto(new URL(req.url));
    } catch (e) {
      log('delete failed', e);
      return fail(500, 'server error');
    }
  }
  if (req.method !== 'POST') return fail(405, 'POST a JPEG');

  const apiKey = Deno.env.get('OPENAI_API_KEY');
  if (!apiKey) {
    log('Missing OPENAI_API_KEY');
    return fail(500, 'not configured');
  }

  const url = new URL(req.url);
  const mealId = url.searchParams.get('meal_id');
  const sideName = url.searchParams.get('side')?.trim() || null;
  const deviceId = (url.searchParams.get('device_id') ?? '').toLowerCase();
  const mealDateParam = url.searchParams.get('meal_date_id');
  if (!UUID_RE.test(deviceId)) return fail(400, 'device_id must be a UUID');
  if ((mealId === null) === (sideName === null)) return fail(400, 'give meal_id or side');
  if (mealId !== null && !UUID_RE.test(mealId)) return fail(400, 'meal_id must be a UUID');
  if (sideName !== null && sideName.length > MAX_SIDE_NAME) return fail(400, 'side name too long');

  const declared = Number(req.headers.get('content-length') ?? '0');
  if (declared > MAX_UPLOAD_BYTES) return fail(413, 'photo too large');
  const raw = new Uint8Array(await req.arrayBuffer());
  if (raw.length === 0) return fail(400, 'empty body');
  if (raw.length > MAX_UPLOAD_BYTES) return fail(413, 'photo too large');

  try {
    // ── Installs whose photos keep being taken down are out ──
    if (await takenDown(deviceId) >= BAN_AFTER_HIDDEN) {
      log(`blocked: device ${deviceId.slice(0, 8)}`);
      return json({ status: 'rejected', reason: 'blocked' });
    }

    // ── What it's a photo of, and whether that's on a plan right now ──
    const subject = mealId !== null ? await dishSubject(mealId, mealDateParam) : await sideSubject(sideName!);
    if (!subject) return json({ status: 'rejected', reason: 'not_served' });
    const dish = subject.dish;

    // ── Rate limits (counted before the paid call) ──
    const since = new Date(Date.now() - 86_400_000).toISOString();
    const [mine, total] = await Promise.all([attemptsSince(since, deviceId), attemptsSince(since)]);
    if (mine >= DEVICE_DAILY_LIMIT || total >= PHOTO_DAILY_CAP) {
      log(`rate limited: device ${deviceId.slice(0, 8)} ${mine}/${DEVICE_DAILY_LIMIT}, total ${total}/${PHOTO_DAILY_CAP}`);
      return json({ status: 'rate_limited' }, 429);
    }

    const row = { ...subject.columns, device_id: deviceId };

    // ── Re-encode: proves it's an image, shrinks it, strips EXIF ──
    const image = await recompress(raw);
    if (!image) {
      await recordRejection(row, 'unreadable');
      return json({ status: 'rejected', reason: 'unreadable' });
    }

    // ── Decisions ──
    const body = buildDecisionRequest(
      DECISION_MODEL,
      dish,
      toBase64(image.jpeg),
      (await sha256Hex(deviceId)).slice(0, 32),
    );
    let decision: DecisionResponse;
    try {
      decision = await askDecisions(apiKey, body);
    } catch (e) {
      log('Decisions call failed', e);
      return fail(502, 'check unavailable');
    }
    const verdict = decide(decision, THRESHOLDS);
    const logged = { model: decision.model ?? DECISION_MODEL, scores: verdict.scores, usage: decision.usage };

    if (!verdict.approved) {
      log(`✖ "${dish.title}" ${verdict.reason}`, JSON.stringify(verdict.scores));
      await recordRejection(row, verdict.reason, logged);
      return json({ status: 'rejected', reason: verdict.reason });
    }

    // ── Publish ──
    const photoId = crypto.randomUUID();
    const path = `${subject.folder}/${photoId}.jpg`;
    const up = await supabase.storage.from(BUCKET).upload(path, image.jpeg, {
      contentType: 'image/jpeg',
      cacheControl: '31536000', // the name is never reused
      upsert: false,
    });
    if (up.error) throw up.error;

    const { error: insErr } = await supabase.from('meal_photos').insert({
      ...row,
      id: photoId,
      status: 'approved',
      path,
      bytes: image.jpeg.length,
      verdict: logged,
    });
    if (insErr) {
      await supabase.storage.from(BUCKET).remove([path]);
      throw insErr;
    }
    log(`✔ "${dish.title}" ${image.width}×${image.height} ${(image.jpeg.length / 1024).toFixed(0)}kb`, JSON.stringify(verdict.scores));
    return json({ status: 'approved', photo_path: path });
  } catch (e) {
    log('upload failed', e);
    return fail(500, 'server error');
  }
});
