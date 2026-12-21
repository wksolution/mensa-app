-- How many people saw a guest photo, an anonymous photographer name, a
-- leaderboard of photographers, and the numbers for the weekly report.
--
-- Views: every install reports a photo once, the first time it shows it
-- (the app remembers which ones it already reported, so a view count is
-- roughly how many people saw it). Only the photographer gets the number
-- back, through photo_info. Bumping view_count does not touch the galleries:
-- meal_photos_refresh_paths only fires on status, path, meal_id and side_key.
--
-- Names: no accounts, so a photographer is known by a number made from their
-- install's id. The app turns it into a name like "Hungriger Knödel" in the
-- reader's language; the same install always gets the same name. The number
-- can't be turned back into the install id.

ALTER TABLE public.meal_photos
  ADD COLUMN IF NOT EXISTS view_count integer NOT NULL DEFAULT 0;

-- The same views by day (Göttingen time), for "this week". Kept 60 days.
CREATE TABLE IF NOT EXISTS public.meal_photo_views_daily (
  photo_id  uuid    NOT NULL REFERENCES public.meal_photos(id) ON DELETE CASCADE,
  day       date    NOT NULL,
  views     integer NOT NULL DEFAULT 0,
  PRIMARY KEY (photo_id, day)
);
ALTER TABLE public.meal_photo_views_daily ENABLE ROW LEVEL SECURITY;

-- Photographers who don't want to be on the leaderboard (setting in the app).
CREATE TABLE IF NOT EXISTS public.photographer_prefs (
  device_id              text        PRIMARY KEY,
  hide_from_leaderboard  boolean     NOT NULL DEFAULT false,
  updated_at             timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE public.photographer_prefs ENABLE ROW LEVEL SECURITY;

-- A stable, non-negative number for an install (first 31 bits of an md5).
CREATE OR REPLACE FUNCTION public.photographer_seed(p_device_id text) RETURNS integer
LANGUAGE sql IMMUTABLE AS $$
  SELECT (('x' || substr(md5('mensa-photographer:' || lower(p_device_id)), 1, 8))::bit(32)::bigint
          & 2147483647)::integer
$$;

-- Counts one view of each of these photos. Photos of the caller's own
-- install don't count, and at most 100 paths per call.
CREATE OR REPLACE FUNCTION public.record_photo_views(p_paths text[], p_device_id text)
RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
BEGIN
  IF p_device_id IS NULL OR lower(p_device_id) !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' THEN
    RAISE EXCEPTION 'invalid device id' USING ERRCODE = '22023';
  END IF;
  IF p_paths IS NULL OR cardinality(p_paths) = 0 THEN
    RETURN;
  END IF;
  WITH seen AS (
    UPDATE public.meal_photos
       SET view_count = view_count + 1
     WHERE path = ANY (p_paths[1:100])
       AND status = 'approved'
       AND device_id <> lower(p_device_id)
    RETURNING id
  )
  INSERT INTO public.meal_photo_views_daily AS d (photo_id, day, views)
  SELECT id, (now() AT TIME ZONE 'Europe/Berlin')::date, 1 FROM seen
  ON CONFLICT (photo_id, day) DO UPDATE SET views = d.views + 1;

  DELETE FROM public.meal_photo_views_daily
   WHERE day < (now() AT TIME ZONE 'Europe/Berlin')::date - 60;
END $$;

-- For photos being shown: who took them (as a name number), whether the
-- caller did, and for the caller's own photos how often they were seen.
CREATE OR REPLACE FUNCTION public.photo_info(p_paths text[], p_device_id text)
RETURNS TABLE (path text, photographer integer, mine boolean, views integer)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  SELECT p.path,
         public.photographer_seed(p.device_id),
         p.device_id = lower(p_device_id),
         CASE WHEN p.device_id = lower(p_device_id) THEN p.view_count END
    FROM public.meal_photos p
   WHERE p.path = ANY (p_paths[1:100])
     AND p.status = 'approved'
$$;

-- Views per photographer: all time (p_days null) or the last p_days days,
-- today included. Only approved photos count, deleted ones drop out.
CREATE OR REPLACE FUNCTION public.photographer_totals(p_days integer)
RETURNS TABLE (device_id text, photos integer, views integer)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  WITH since AS (
    SELECT (now() AT TIME ZONE 'Europe/Berlin')::date - (p_days - 1) AS day
  ), recent AS (
    SELECT v.photo_id, sum(v.views) AS views
      FROM public.meal_photo_views_daily v, since
     WHERE p_days IS NOT NULL AND v.day >= since.day
     GROUP BY v.photo_id
  )
  SELECT p.device_id,
         count(*) FILTER (
           WHERE p_days IS NULL
              OR (p.created_at AT TIME ZONE 'Europe/Berlin')::date >= (SELECT day FROM since)
         )::integer,
         COALESCE(sum(CASE WHEN p_days IS NULL THEN p.view_count ELSE r.views END), 0)::integer
    FROM public.meal_photos p
    LEFT JOIN recent r ON r.photo_id = p.id
   WHERE p.status = 'approved'
   GROUP BY p.device_id
$$;

-- The top 20 photographers, by how many people saw their photos, then by
-- how many they took; plus the caller's own row wherever they are. Those
-- who turned the leaderboard off aren't on it, not even for themselves.
CREATE OR REPLACE FUNCTION public.photo_leaderboard(p_device_id text, p_days integer DEFAULT NULL)
RETURNS TABLE (rank integer, photographer integer, photos integer, views integer, mine boolean)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  WITH ranked AS (
    SELECT t.device_id, t.photos, t.views,
           rank() OVER (ORDER BY t.views DESC, t.photos DESC)::integer AS rank
      FROM public.photographer_totals(p_days) t
     WHERE (t.photos > 0 OR t.views > 0)
       AND NOT EXISTS (
         SELECT 1 FROM public.photographer_prefs pp
          WHERE pp.device_id = t.device_id AND pp.hide_from_leaderboard
       )
  )
  SELECT r.rank, public.photographer_seed(r.device_id), r.photos, r.views,
         r.device_id = lower(p_device_id)
    FROM ranked r
   WHERE r.rank <= 20 OR r.device_id = lower(p_device_id)
   ORDER BY r.rank, r.photos DESC
$$;

-- The caller's own numbers: name number, photos and views all time and in
-- the last 7 days, and whether they're hidden from the leaderboard.
CREATE OR REPLACE FUNCTION public.my_photo_stats(p_device_id text)
RETURNS TABLE (photographer integer, photos integer, views integer,
               photos_week integer, views_week integer, hidden boolean)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  SELECT public.photographer_seed(p_device_id),
         COALESCE((SELECT t.photos FROM public.photographer_totals(NULL) t WHERE t.device_id = lower(p_device_id)), 0),
         COALESCE((SELECT t.views  FROM public.photographer_totals(NULL) t WHERE t.device_id = lower(p_device_id)), 0),
         COALESCE((SELECT t.photos FROM public.photographer_totals(7) t WHERE t.device_id = lower(p_device_id)), 0),
         COALESCE((SELECT t.views  FROM public.photographer_totals(7) t WHERE t.device_id = lower(p_device_id)), 0),
         COALESCE((SELECT pp.hide_from_leaderboard FROM public.photographer_prefs pp
                    WHERE pp.device_id = lower(p_device_id)), false)
$$;

-- The app's setting "Rangliste & Wochenbericht".
CREATE OR REPLACE FUNCTION public.set_leaderboard_hidden(p_device_id text, p_hidden boolean)
RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
BEGIN
  IF p_device_id IS NULL OR lower(p_device_id) !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' THEN
    RAISE EXCEPTION 'invalid device id' USING ERRCODE = '22023';
  END IF;
  INSERT INTO public.photographer_prefs AS pp (device_id, hide_from_leaderboard, updated_at)
  VALUES (lower(p_device_id), COALESCE(p_hidden, false), now())
  ON CONFLICT (device_id) DO UPDATE
    SET hide_from_leaderboard = EXCLUDED.hide_from_leaderboard, updated_at = now();
END $$;

REVOKE ALL ON FUNCTION public.photographer_totals(integer) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.photo_leaderboard(text, integer) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.my_photo_stats(text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.set_leaderboard_hidden(text, boolean) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.photo_leaderboard(text, integer) TO anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.my_photo_stats(text) TO anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.set_leaderboard_hidden(text, boolean) TO anon, authenticated, service_role;

REVOKE ALL ON FUNCTION public.record_photo_views(text[], text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.photo_info(text[], text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.record_photo_views(text[], text) TO anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.photo_info(text[], text) TO anon, authenticated, service_role;
