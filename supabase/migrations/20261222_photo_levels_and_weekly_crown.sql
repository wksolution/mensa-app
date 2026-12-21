-- Photo levels and the weekly crown.
--
-- Levels go by how many approved photos someone has posted in total; the
-- app draws them as a ring around the avatar (bronze from 15, silver from
-- 50, gold from 150; the bars live in the app, PhotoLevel.kt). The crown
-- goes to whoever's photos were seen most in the last 7 days, from 10 views
-- up; a tie crowns everyone at the top.
--
-- So the app can draw both wherever a photographer shows up, the three
-- functions it reads get two more columns. Older apps ignore extra fields.
-- Those who turned the leaderboard off get neither: no level, no crown.

-- Who wears the crown this week.
CREATE OR REPLACE FUNCTION public.photo_week_champions()
RETURNS TABLE (device_id text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  WITH week AS (
    SELECT t.device_id, t.views
      FROM public.photographer_totals(7) t
     WHERE t.views >= 10
       AND NOT EXISTS (
         SELECT 1 FROM public.photographer_prefs pp
          WHERE pp.device_id = t.device_id AND pp.hide_from_leaderboard
       )
  )
  SELECT w.device_id FROM week w
   WHERE w.views = (SELECT max(views) FROM week)
$$;
REVOKE ALL ON FUNCTION public.photo_week_champions() FROM PUBLIC, anon, authenticated;

-- How many approved photos a device has posted in total; null when it
-- turned the leaderboard off (then it shows no level).
CREATE OR REPLACE FUNCTION public.photographer_level_photos(p_device_id text)
RETURNS integer
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  SELECT CASE
    WHEN EXISTS (SELECT 1 FROM public.photographer_prefs pp
                  WHERE pp.device_id = p_device_id AND pp.hide_from_leaderboard) THEN NULL
    ELSE (SELECT count(*)::integer FROM public.meal_photos p
           WHERE p.device_id = p_device_id AND p.status = 'approved')
  END
$$;
REVOKE ALL ON FUNCTION public.photographer_level_photos(text) FROM PUBLIC, anon, authenticated;

-- photo_info: + total_photos, crown.
DROP FUNCTION IF EXISTS public.photo_info(text[], text);
CREATE FUNCTION public.photo_info(p_paths text[], p_device_id text)
RETURNS TABLE (path text, photographer integer, mine boolean, views integer,
               total_photos integer, crown boolean)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  WITH champs AS (SELECT device_id FROM public.photo_week_champions())
  SELECT p.path,
         public.photographer_seed(p.device_id),
         p.device_id = lower(p_device_id),
         CASE WHEN p.device_id = lower(p_device_id) THEN p.view_count END,
         public.photographer_level_photos(p.device_id),
         EXISTS (SELECT 1 FROM champs c WHERE c.device_id = p.device_id)
    FROM public.meal_photos p
   WHERE p.path = ANY (p_paths[1:100])
     AND p.status = 'approved'
$$;
REVOKE ALL ON FUNCTION public.photo_info(text[], text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.photo_info(text[], text) TO anon, authenticated, service_role;

-- photo_leaderboard: + total_photos (the week view's "photos" are this
-- week's), crown.
DROP FUNCTION IF EXISTS public.photo_leaderboard(text, integer);
CREATE FUNCTION public.photo_leaderboard(p_device_id text, p_days integer DEFAULT NULL)
RETURNS TABLE (rank integer, photographer integer, photos integer, views integer, mine boolean,
               total_photos integer, crown boolean)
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
  ), champs AS (SELECT device_id FROM public.photo_week_champions())
  SELECT r.rank, public.photographer_seed(r.device_id), r.photos, r.views,
         r.device_id = lower(p_device_id),
         public.photographer_level_photos(r.device_id),
         EXISTS (SELECT 1 FROM champs c WHERE c.device_id = r.device_id)
    FROM ranked r
   WHERE r.rank <= 20 OR r.device_id = lower(p_device_id)
   ORDER BY r.rank, r.photos DESC
$$;
REVOKE ALL ON FUNCTION public.photo_leaderboard(text, integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.photo_leaderboard(text, integer) TO anon, authenticated, service_role;

-- my_photo_stats: + crown (its "photos" is already the all-time count).
DROP FUNCTION IF EXISTS public.my_photo_stats(text);
CREATE FUNCTION public.my_photo_stats(p_device_id text)
RETURNS TABLE (photographer integer, photos integer, views integer,
               photos_week integer, views_week integer, hidden boolean, crown boolean)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  SELECT public.photographer_seed(p_device_id),
         COALESCE((SELECT t.photos FROM public.photographer_totals(NULL) t WHERE t.device_id = lower(p_device_id)), 0),
         COALESCE((SELECT t.views  FROM public.photographer_totals(NULL) t WHERE t.device_id = lower(p_device_id)), 0),
         COALESCE((SELECT t.photos FROM public.photographer_totals(7) t WHERE t.device_id = lower(p_device_id)), 0),
         COALESCE((SELECT t.views  FROM public.photographer_totals(7) t WHERE t.device_id = lower(p_device_id)), 0),
         COALESCE((SELECT pp.hide_from_leaderboard FROM public.photographer_prefs pp
                    WHERE pp.device_id = lower(p_device_id)), false),
         EXISTS (SELECT 1 FROM public.photo_week_champions() c WHERE c.device_id = lower(p_device_id))
$$;
REVOKE ALL ON FUNCTION public.my_photo_stats(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.my_photo_stats(text) TO anon, authenticated, service_role;
