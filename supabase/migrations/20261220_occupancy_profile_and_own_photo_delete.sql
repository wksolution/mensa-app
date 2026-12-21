-- How busy a canteen usually is, and deleting your own photo (2026-12-20).
--
-- ───── canteen_occupancy_profile ─────
--
-- canteen_occupancy holds a snapshot of /api/frequenz every five minutes
-- (sales_current = till sales in those five minutes). Single snapshots are too
-- noisy to show, and the upstream's own "usually" (sales_avg_weekday) drops to
-- 0 on every full hour. With weeks of snapshots the app can show the usual day
-- instead: sales per quarter hour, per canteen and weekday, averaged over the
-- days of the last six weeks it was open.
--
--   slot_minute  start of the quarter hour, minutes after midnight Göttingen
--                time (720 = 12:00–12:15)
--   avg_sales    till sales in that quarter hour on an average such day
--   days         how many days went into it
--
-- "Last six weeks" counts back from the canteen's newest snapshot, not from
-- now, so the profile doesn't thin out when the sync pauses. Days without a
-- single sale (holidays, closed Saturdays) are left out. A few hundred rows in
-- all; the app loads them twice a day.

CREATE OR REPLACE VIEW public.canteen_occupancy_profile WITH (security_invoker = true) AS
WITH recent AS (
  SELECT o.canteen_id,
         o.observed_at AT TIME ZONE 'Europe/Berlin' AS local_ts,
         COALESCE(o.sales_current, 0)                 AS sales
    FROM public.canteen_occupancy o
    JOIN (SELECT canteen_id, max(observed_at) AS newest
            FROM public.canteen_occupancy
           GROUP BY canteen_id) n USING (canteen_id)
   WHERE o.observed_at > n.newest - interval '42 days'
),
open_days AS (
  SELECT canteen_id, local_ts::date AS day
    FROM recent
   GROUP BY 1, 2
  HAVING sum(sales) > 0
),
quarters AS (
  -- One value per day and quarter hour: the mean of its snapshots, scaled
  -- from five minutes to fifteen (a missed snapshot doesn't pull it down).
  SELECT r.canteen_id,
         r.local_ts::date                                        AS day,
         extract(isodow FROM r.local_ts)::int                    AS day_of_week,
         (extract(hour FROM r.local_ts) * 60
          + floor(extract(minute FROM r.local_ts) / 15) * 15)::int AS slot_minute,
         avg(r.sales) * 3                                        AS sales
    FROM recent r
    JOIN open_days d ON d.canteen_id = r.canteen_id AND d.day = r.local_ts::date
   GROUP BY 1, 2, 3, 4
)
SELECT canteen_id,
       day_of_week,
       slot_minute,
       round(avg(sales), 1)::real AS avg_sales,
       count(*)::int              AS days
  FROM quarters
 GROUP BY canteen_id, day_of_week, slot_minute;

GRANT SELECT ON public.canteen_occupancy_profile TO anon, authenticated;

-- ───── Your own photos ─────
--
-- The uploader can delete a photo of theirs from the app. Uploads carry the
-- install's random device id (see 20261203_community_photos_ratings), which
-- is never readable through the API, so knowing a photo's path is not enough
-- to delete it. Deleting goes through the meal-photo-upload edge function
-- (DELETE), which also removes the image from storage; the row stays as
-- status 'hidden', reason 'withdrawn' (which doesn't count towards the upload
-- ban).
--
-- my_photo_paths() tells the app which of the photos it shows are its own,
-- including ones uploaded before it kept a list of them.

CREATE OR REPLACE FUNCTION public.my_photo_paths(p_device_id text)
RETURNS text[]
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  SELECT COALESCE(array_agg(path ORDER BY created_at DESC), '{}')
    FROM (SELECT path, created_at
            FROM public.meal_photos
           WHERE device_id = lower(p_device_id)
             AND status = 'approved'
             AND path IS NOT NULL
           ORDER BY created_at DESC
           LIMIT 200) mine
$$;

REVOKE ALL ON FUNCTION public.my_photo_paths(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.my_photo_paths(text) TO anon, authenticated, service_role;
