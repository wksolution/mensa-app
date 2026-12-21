-- Connect devices with a code (2026-12-21).
--
-- An install is known only by its random device id. To use the same photos,
-- likes, ratings, photographer name and favourites on a second device (a new
-- phone, the website), one device shows a code and the other enters it:
--
--   create_link_code(device)  -> 'K7Q-4MZ-P2X', valid 10 minutes, once
--   redeem_link_code(code, device) -> the id both devices use from now on
--
-- The device entering the code takes over the other's id. What it had under
-- its own id (photos, likes, ratings, reports, the leaderboard setting,
-- favourites) moves over: a like or report given twice counts once, of two
-- ratings of a dish the newer stays, and likes of what are now one's own
-- photos go. Wrong codes are limited per device, and the alphabet leaves out
-- look-alikes (0/O, 1/I/L).
--
-- Favourites of connected devices are kept here (device_favorites) and the
-- app syncs them: the last change wins, both lists at once.

CREATE TABLE IF NOT EXISTS public.device_link_codes (
  code        text        PRIMARY KEY,
  device_id   text        NOT NULL,
  created_at  timestamptz NOT NULL DEFAULT now(),
  expires_at  timestamptz NOT NULL
);
CREATE INDEX IF NOT EXISTS device_link_codes_device ON public.device_link_codes (device_id);
ALTER TABLE public.device_link_codes ENABLE ROW LEVEL SECURITY;

-- Wrong codes entered, per device, for the limit; kept a day.
CREATE TABLE IF NOT EXISTS public.device_link_failures (
  device_id  text        NOT NULL,
  at         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS device_link_failures_device ON public.device_link_failures (device_id, at);
ALTER TABLE public.device_link_failures ENABLE ROW LEVEL SECURITY;

CREATE TABLE IF NOT EXISTS public.device_favorites (
  device_id   text        PRIMARY KEY,
  meals       text[]      NOT NULL DEFAULT '{}',
  sides       text[]      NOT NULL DEFAULT '{}',
  updated_at  timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE public.device_favorites ENABLE ROW LEVEL SECURITY;

CREATE OR REPLACE FUNCTION public.valid_device_id(p_device_id text) RETURNS boolean
LANGUAGE sql IMMUTABLE AS $$
  SELECT p_device_id IS NOT NULL
     AND lower(p_device_id) ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
$$;

-- A new code for this device; an earlier one of it stops working.
CREATE OR REPLACE FUNCTION public.create_link_code(p_device_id text)
RETURNS TABLE (code text, expires_at timestamptz)
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  alphabet constant text := 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
  dev text := lower(p_device_id);
  raw bytea;
  c text;
  i integer;
  until timestamptz := now() + interval '10 minutes';
BEGIN
  IF NOT public.valid_device_id(p_device_id) THEN
    RAISE EXCEPTION 'invalid device id' USING ERRCODE = '22023';
  END IF;
  DELETE FROM public.device_link_codes d WHERE d.expires_at < now() OR d.device_id = dev;
  LOOP
    raw := extensions.gen_random_bytes(9);
    c := '';
    FOR i IN 0..8 LOOP
      c := c || substr(alphabet, (get_byte(raw, i) % length(alphabet)) + 1, 1);
    END LOOP;
    EXIT WHEN NOT EXISTS (SELECT 1 FROM public.device_link_codes d WHERE d.code = c);
  END LOOP;
  INSERT INTO public.device_link_codes (code, device_id, expires_at) VALUES (c, dev, until);
  RETURN QUERY SELECT substr(c, 1, 3) || '-' || substr(c, 4, 3) || '-' || substr(c, 7, 3), until;
END $$;

-- Puts a photo's like count right again and re-orders its dish or side.
CREATE OR REPLACE FUNCTION public.recount_photo_likes(p_photo_id uuid) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  photo public.meal_photos;
  n integer;
  dish text;
BEGIN
  SELECT * INTO photo FROM public.meal_photos WHERE id = p_photo_id;
  IF NOT FOUND THEN RETURN; END IF;
  SELECT count(*)::integer INTO n FROM public.photo_likes WHERE photo_id = p_photo_id;
  IF n = photo.like_count THEN RETURN; END IF;
  UPDATE public.meal_photos SET like_count = n WHERE id = p_photo_id;
  IF photo.meal_id IS NOT NULL THEN
    SELECT public.dish_key(clean_title, title) INTO dish FROM public.meals WHERE id = photo.meal_id;
    PERFORM public.refresh_dish_photos(dish);
  ELSIF photo.side_key IS NOT NULL THEN
    UPDATE public.side_dishes
       SET photo_paths = public.latest_photo_paths(NULL, photo.side_key), updated_at = now()
     WHERE key = photo.side_key;
  END IF;
END $$;

-- Enters a code: returns the id this device uses from now on, after moving
-- what it had over to it. NULL for a wrong or expired code.
CREATE OR REPLACE FUNCTION public.redeem_link_code(p_code text, p_device_id text)
RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  src text := lower(p_device_id);
  dst text;
  c text := upper(regexp_replace(COALESCE(p_code, ''), '[^A-Za-z0-9]', '', 'g'));
  touched uuid[];
  pid uuid;
BEGIN
  IF NOT public.valid_device_id(p_device_id) THEN
    RAISE EXCEPTION 'invalid device id' USING ERRCODE = '22023';
  END IF;
  DELETE FROM public.device_link_failures WHERE at < now() - interval '1 day';
  IF (SELECT count(*) FROM public.device_link_failures
       WHERE device_id = src AND at > now() - interval '1 hour') >= 10 THEN
    RAISE EXCEPTION 'too many attempts' USING ERRCODE = '54000';
  END IF;

  SELECT d.device_id INTO dst FROM public.device_link_codes d
   WHERE d.code = c AND d.expires_at > now()
   FOR UPDATE;
  IF NOT FOUND THEN
    INSERT INTO public.device_link_failures (device_id) VALUES (src);
    RETURN NULL;
  END IF;
  DELETE FROM public.device_link_codes WHERE code = c;
  IF dst = src THEN
    RETURN dst;
  END IF;

  -- Photos.
  UPDATE public.meal_photos SET device_id = dst WHERE device_id = src;

  -- Likes: once per photo, and none of one's own photos.
  SELECT COALESCE(array_agg(DISTINCT l.photo_id), '{}') INTO touched
    FROM public.photo_likes l WHERE l.device_id IN (src, dst);
  DELETE FROM public.photo_likes l
   WHERE l.device_id = src
     AND EXISTS (SELECT 1 FROM public.photo_likes o WHERE o.photo_id = l.photo_id AND o.device_id = dst);
  UPDATE public.photo_likes SET device_id = dst WHERE device_id = src;
  DELETE FROM public.photo_likes l
   USING public.meal_photos m
   WHERE l.photo_id = m.id AND l.device_id = dst AND m.device_id = dst;
  FOREACH pid IN ARRAY touched LOOP
    PERFORM public.recount_photo_likes(pid);
  END LOOP;

  -- Ratings: of two, the newer one.
  DELETE FROM public.meal_ratings r
   USING public.meal_ratings o
   WHERE r.meal_id = o.meal_id
     AND ((r.device_id = src AND o.device_id = dst AND o.updated_at >= r.updated_at)
       OR (r.device_id = dst AND o.device_id = src AND o.updated_at > r.updated_at));
  UPDATE public.meal_ratings SET device_id = dst WHERE device_id = src;

  -- Reports: once per photo.
  DELETE FROM public.photo_reports r
   WHERE r.device_id = src
     AND EXISTS (SELECT 1 FROM public.photo_reports o WHERE o.photo_id = r.photo_id AND o.device_id = dst);
  UPDATE public.photo_reports SET device_id = dst WHERE device_id = src;

  -- Leaderboard setting: the shared id's, else this device's.
  INSERT INTO public.photographer_prefs (device_id, hide_from_leaderboard, updated_at)
  SELECT dst, hide_from_leaderboard, updated_at FROM public.photographer_prefs WHERE device_id = src
  ON CONFLICT (device_id) DO NOTHING;
  DELETE FROM public.photographer_prefs WHERE device_id = src;

  -- Favourites: both lists together.
  INSERT INTO public.device_favorites AS f (device_id, meals, sides, updated_at)
  SELECT dst, meals, sides, now() FROM public.device_favorites WHERE device_id = src
  ON CONFLICT (device_id) DO UPDATE
    SET meals = ARRAY(SELECT DISTINCT unnest(f.meals || EXCLUDED.meals)),
        sides = ARRAY(SELECT DISTINCT unnest(f.sides || EXCLUDED.sides)),
        updated_at = now();
  DELETE FROM public.device_favorites WHERE device_id = src;
  DELETE FROM public.device_link_codes WHERE device_id = src;

  RETURN dst;
END $$;

-- The device's favourites as last saved, or nothing.
CREATE OR REPLACE FUNCTION public.get_favorites(p_device_id text)
RETURNS TABLE (meals text[], sides text[], updated_at timestamptz)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = public AS $$
BEGIN
  IF NOT public.valid_device_id(p_device_id) THEN
    RAISE EXCEPTION 'invalid device id' USING ERRCODE = '22023';
  END IF;
  RETURN QUERY SELECT f.meals, f.sides, f.updated_at
    FROM public.device_favorites f WHERE f.device_id = lower(p_device_id);
END $$;

-- Saves both favourite lists; returns when, for the next comparison.
CREATE OR REPLACE FUNCTION public.set_favorites(p_device_id text, p_meals text[], p_sides text[])
RETURNS timestamptz
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  at timestamptz := now();
BEGIN
  IF NOT public.valid_device_id(p_device_id) THEN
    RAISE EXCEPTION 'invalid device id' USING ERRCODE = '22023';
  END IF;
  IF COALESCE(cardinality(p_meals), 0) > 1000 OR COALESCE(cardinality(p_sides), 0) > 1000
     OR EXISTS (SELECT 1 FROM unnest(COALESCE(p_meals, '{}') || COALESCE(p_sides, '{}')) t WHERE length(t) > 300) THEN
    RAISE EXCEPTION 'too many or too long favourites' USING ERRCODE = '22023';
  END IF;
  INSERT INTO public.device_favorites AS f (device_id, meals, sides, updated_at)
  VALUES (lower(p_device_id), COALESCE(p_meals, '{}'), COALESCE(p_sides, '{}'), at)
  ON CONFLICT (device_id) DO UPDATE
    SET meals = EXCLUDED.meals, sides = EXCLUDED.sides, updated_at = at;
  RETURN at;
END $$;

-- This device's ratings, to show its own stars after connecting.
CREATE OR REPLACE FUNCTION public.my_ratings(p_device_id text)
RETURNS TABLE (meal_id uuid, stars integer)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = public AS $$
BEGIN
  IF NOT public.valid_device_id(p_device_id) THEN
    RAISE EXCEPTION 'invalid device id' USING ERRCODE = '22023';
  END IF;
  RETURN QUERY SELECT r.meal_id, r.stars::integer FROM public.meal_ratings r
    WHERE r.device_id = lower(p_device_id)
    ORDER BY r.updated_at DESC LIMIT 2000;
END $$;

REVOKE ALL ON FUNCTION public.recount_photo_likes(uuid) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.create_link_code(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.create_link_code(text) TO anon, authenticated, service_role;
REVOKE ALL ON FUNCTION public.redeem_link_code(text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.redeem_link_code(text, text) TO anon, authenticated, service_role;
REVOKE ALL ON FUNCTION public.get_favorites(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.get_favorites(text) TO anon, authenticated, service_role;
REVOKE ALL ON FUNCTION public.set_favorites(text, text[], text[]) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.set_favorites(text, text[], text[]) TO anon, authenticated, service_role;
REVOKE ALL ON FUNCTION public.my_ratings(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.my_ratings(text) TO anon, authenticated, service_role;
