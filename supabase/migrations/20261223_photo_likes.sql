-- Likes on guest photos.
--
-- A dish can have several guest photos (up to 10, shared by every row of the
-- dish). Until now the newest one was the cover, so it got the views, even
-- when an older photo was better. Now anyone can like a photo, once per
-- install, and a dish's photos are ordered by likes, newest first on a tie:
-- the most liked photo is the cover. Without likes the order stays as it was.
--
-- Likes are public (everyone sees the count; views stay the photographer's
-- own), one's own photos can't be liked, and the leaderboard can rank by
-- likes instead of views. Older apps ignore the extra columns; their
-- photo_leaderboard call (without p_by) still ranks by views.

ALTER TABLE public.meal_photos
  ADD COLUMN IF NOT EXISTS like_count integer NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS public.photo_likes (
  photo_id    uuid        NOT NULL REFERENCES public.meal_photos(id) ON DELETE CASCADE,
  device_id   text        NOT NULL,
  created_at  timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (photo_id, device_id)
);
CREATE INDEX IF NOT EXISTS photo_likes_created_at ON public.photo_likes (created_at);
-- Read and written only through the functions below.
ALTER TABLE public.photo_likes ENABLE ROW LEVEL SECURITY;

-- A dish's photos: most liked first, then newest; at most 10.
CREATE OR REPLACE FUNCTION public.dish_photo_paths(p_dish text) RETURNS text[]
LANGUAGE sql STABLE SET search_path = public AS $$
  SELECT COALESCE(array_agg(path ORDER BY like_count DESC, created_at DESC), '{}')
    FROM (SELECT p.path, p.like_count, p.created_at
            FROM public.meals m
            JOIN public.meal_photos p ON p.meal_id = m.id
           WHERE public.dish_key(m.clean_title, m.title) = p_dish
             AND p.status = 'approved' AND p.path IS NOT NULL
           ORDER BY p.like_count DESC, p.created_at DESC
           LIMIT 10) best
$$;

-- The same for a side dish or dessert.
CREATE OR REPLACE FUNCTION public.latest_photo_paths(p_meal_id uuid, p_side_key text) RETURNS text[]
LANGUAGE sql STABLE SET search_path = public AS $$
  SELECT COALESCE(array_agg(path ORDER BY like_count DESC, created_at DESC), '{}')
    FROM (SELECT path, like_count, created_at FROM public.meal_photos
           WHERE status = 'approved' AND path IS NOT NULL
             AND (meal_id = p_meal_id OR side_key = p_side_key)
           ORDER BY like_count DESC, created_at DESC
           LIMIT 10) best
$$;

-- Like a photo (p_liked true) or take the like back. Returns the photo's
-- likes. Not for one's own photos. Re-orders the photo's dish or side.
CREATE OR REPLACE FUNCTION public.set_photo_like(p_path text, p_device_id text, p_liked boolean)
RETURNS integer
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  photo public.meal_photos;
  before_count integer;
  after_count integer;
  dish text;
BEGIN
  IF p_device_id IS NULL OR lower(p_device_id) !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' THEN
    RAISE EXCEPTION 'invalid device id' USING ERRCODE = '22023';
  END IF;
  SELECT * INTO photo FROM public.meal_photos
   WHERE path = p_path AND status = 'approved'
   FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'no such photo' USING ERRCODE = '22023';
  END IF;
  IF photo.device_id = lower(p_device_id) THEN
    RAISE EXCEPTION 'own photo' USING ERRCODE = '22023';
  END IF;

  IF COALESCE(p_liked, false) THEN
    INSERT INTO public.photo_likes (photo_id, device_id)
    VALUES (photo.id, lower(p_device_id))
    ON CONFLICT DO NOTHING;
  ELSE
    DELETE FROM public.photo_likes
     WHERE photo_id = photo.id AND device_id = lower(p_device_id);
  END IF;

  before_count := photo.like_count;
  SELECT count(*)::integer INTO after_count FROM public.photo_likes WHERE photo_id = photo.id;
  IF after_count = before_count THEN
    RETURN after_count;
  END IF;
  -- Not a column meal_photos_refresh_paths watches, so the order is redone here.
  UPDATE public.meal_photos SET like_count = after_count WHERE id = photo.id;

  IF photo.meal_id IS NOT NULL THEN
    SELECT public.dish_key(clean_title, title) INTO dish FROM public.meals WHERE id = photo.meal_id;
    PERFORM public.refresh_dish_photos(dish);
  ELSIF photo.side_key IS NOT NULL THEN
    UPDATE public.side_dishes
       SET photo_paths = public.latest_photo_paths(NULL, photo.side_key), updated_at = now()
     WHERE key = photo.side_key;
  END IF;
  RETURN after_count;
END $$;

-- Per photographer: photos and views (as before) and likes; all time
-- (p_days null) or the last p_days days, today included. In a period, likes
-- count when they were given.
DROP FUNCTION IF EXISTS public.photographer_totals(integer);
CREATE FUNCTION public.photographer_totals(p_days integer)
RETURNS TABLE (device_id text, photos integer, views integer, likes integer)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  WITH since AS (
    SELECT (now() AT TIME ZONE 'Europe/Berlin')::date - (p_days - 1) AS day
  ), recent AS (
    SELECT v.photo_id, sum(v.views) AS views
      FROM public.meal_photo_views_daily v, since
     WHERE p_days IS NOT NULL AND v.day >= since.day
     GROUP BY v.photo_id
  ), recent_likes AS (
    SELECT l.photo_id, count(*) AS likes
      FROM public.photo_likes l, since
     WHERE p_days IS NOT NULL AND (l.created_at AT TIME ZONE 'Europe/Berlin')::date >= since.day
     GROUP BY l.photo_id
  )
  SELECT p.device_id,
         count(*) FILTER (
           WHERE p_days IS NULL
              OR (p.created_at AT TIME ZONE 'Europe/Berlin')::date >= (SELECT day FROM since)
         )::integer,
         COALESCE(sum(CASE WHEN p_days IS NULL THEN p.view_count ELSE r.views END), 0)::integer,
         COALESCE(sum(CASE WHEN p_days IS NULL THEN p.like_count ELSE rl.likes END), 0)::integer
    FROM public.meal_photos p
    LEFT JOIN recent r ON r.photo_id = p.id
    LEFT JOIN recent_likes rl ON rl.photo_id = p.id
   WHERE p.status = 'approved'
   GROUP BY p.device_id
$$;
REVOKE ALL ON FUNCTION public.photographer_totals(integer) FROM PUBLIC, anon, authenticated;

-- photo_info: + likes (everyone sees them), liked (by the caller).
DROP FUNCTION IF EXISTS public.photo_info(text[], text);
CREATE FUNCTION public.photo_info(p_paths text[], p_device_id text)
RETURNS TABLE (path text, photographer integer, mine boolean, views integer,
               total_photos integer, crown boolean, likes integer, liked boolean)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  WITH champs AS (SELECT device_id FROM public.photo_week_champions())
  SELECT p.path,
         public.photographer_seed(p.device_id),
         p.device_id = lower(p_device_id),
         CASE WHEN p.device_id = lower(p_device_id) THEN p.view_count END,
         public.photographer_level_photos(p.device_id),
         EXISTS (SELECT 1 FROM champs c WHERE c.device_id = p.device_id),
         p.like_count,
         EXISTS (SELECT 1 FROM public.photo_likes l
                  WHERE l.photo_id = p.id AND l.device_id = lower(p_device_id))
    FROM public.meal_photos p
   WHERE p.path = ANY (p_paths[1:100])
     AND p.status = 'approved'
$$;
REVOKE ALL ON FUNCTION public.photo_info(text[], text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.photo_info(text[], text) TO anon, authenticated, service_role;

-- photo_leaderboard: + likes, and p_by 'likes' ranks by them (default views).
DROP FUNCTION IF EXISTS public.photo_leaderboard(text, integer);
CREATE FUNCTION public.photo_leaderboard(p_device_id text, p_days integer DEFAULT NULL, p_by text DEFAULT 'views')
RETURNS TABLE (rank integer, photographer integer, photos integer, views integer, mine boolean,
               total_photos integer, crown boolean, likes integer)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  WITH ranked AS (
    SELECT t.device_id, t.photos, t.views, t.likes,
           CASE WHEN p_by = 'likes'
                THEN rank() OVER (ORDER BY t.likes DESC, t.views DESC, t.photos DESC)
                ELSE rank() OVER (ORDER BY t.views DESC, t.photos DESC)
           END::integer AS rank
      FROM public.photographer_totals(p_days) t
     WHERE (t.photos > 0 OR t.views > 0 OR t.likes > 0)
       AND NOT EXISTS (
         SELECT 1 FROM public.photographer_prefs pp
          WHERE pp.device_id = t.device_id AND pp.hide_from_leaderboard
       )
  ), champs AS (SELECT device_id FROM public.photo_week_champions())
  SELECT r.rank, public.photographer_seed(r.device_id), r.photos, r.views,
         r.device_id = lower(p_device_id),
         public.photographer_level_photos(r.device_id),
         EXISTS (SELECT 1 FROM champs c WHERE c.device_id = r.device_id),
         r.likes
    FROM ranked r
   WHERE r.rank <= 20 OR r.device_id = lower(p_device_id)
   ORDER BY r.rank, r.photos DESC
$$;
REVOKE ALL ON FUNCTION public.photo_leaderboard(text, integer, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.photo_leaderboard(text, integer, text) TO anon, authenticated, service_role;

-- my_photo_stats: + likes, likes_week.
DROP FUNCTION IF EXISTS public.my_photo_stats(text);
CREATE FUNCTION public.my_photo_stats(p_device_id text)
RETURNS TABLE (photographer integer, photos integer, views integer,
               photos_week integer, views_week integer, hidden boolean, crown boolean,
               likes integer, likes_week integer)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public AS $$
  WITH total AS (SELECT * FROM public.photographer_totals(NULL) t WHERE t.device_id = lower(p_device_id)),
       week  AS (SELECT * FROM public.photographer_totals(7) t WHERE t.device_id = lower(p_device_id))
  SELECT public.photographer_seed(p_device_id),
         COALESCE((SELECT t.photos FROM total t), 0),
         COALESCE((SELECT t.views  FROM total t), 0),
         COALESCE((SELECT w.photos FROM week w), 0),
         COALESCE((SELECT w.views  FROM week w), 0),
         COALESCE((SELECT pp.hide_from_leaderboard FROM public.photographer_prefs pp
                    WHERE pp.device_id = lower(p_device_id)), false),
         EXISTS (SELECT 1 FROM public.photo_week_champions() c WHERE c.device_id = lower(p_device_id)),
         COALESCE((SELECT t.likes FROM total t), 0),
         COALESCE((SELECT w.likes FROM week w), 0)
$$;
REVOKE ALL ON FUNCTION public.my_photo_stats(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.my_photo_stats(text) TO anon, authenticated, service_role;

REVOKE ALL ON FUNCTION public.set_photo_like(text, text, boolean) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.set_photo_like(text, text, boolean) TO anon, authenticated, service_role;
REVOKE ALL ON FUNCTION public.dish_photo_paths(text) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.latest_photo_paths(uuid, text) FROM PUBLIC, anon, authenticated;
