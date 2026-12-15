-- A photo comes down after reports from five installs instead of two
-- (2026-12-14). Two reports took good photos down: the Krautsalat of
-- 2026-12-08 and the Bulgurpfanne of 2026-12-05 were both plain shots of the
-- dish. Everything else stays as in 20261204_photo_reports:
--   • a report by the install that uploaded the photo takes it down at once
--     (that's how you remove your own photo);
--   • only reports after reviewed_at count, so a photo you put back starts
--     from zero;
--   • the reporter no longer sees the photo either way (the app hides it).
-- Photos already taken down stay down; put back the ones you've looked at
-- with `update meal_photos set status = 'approved', reason = null,
-- reviewed_at = now() where id = …`.

CREATE OR REPLACE FUNCTION public.report_photo(p_path text, p_device_id text, p_reason text)
RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  takedown_reports constant integer := 5;
  photo public.meal_photos;
  reports integer;
BEGIN
  IF p_device_id IS NULL OR p_device_id !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' THEN
    RAISE EXCEPTION 'invalid device id' USING ERRCODE = '22023';
  END IF;
  IF p_reason IS NULL OR p_reason NOT IN ('inappropriate', 'not_food', 'privacy', 'other') THEN
    RAISE EXCEPTION 'invalid reason' USING ERRCODE = '22023';
  END IF;
  -- Enough for anyone going through a day's photos; stops a script.
  IF (SELECT count(*) FROM public.photo_reports
       WHERE device_id = p_device_id AND created_at > now() - interval '1 day') >= 30 THEN
    RAISE EXCEPTION 'too many reports' USING ERRCODE = '22023';
  END IF;

  SELECT * INTO photo FROM public.meal_photos WHERE path = p_path AND status = 'approved';
  IF NOT FOUND THEN
    RETURN true; -- already down (or never was a photo)
  END IF;

  INSERT INTO public.photo_reports (photo_id, device_id, reason)
  VALUES (photo.id, p_device_id, p_reason)
  ON CONFLICT (photo_id, device_id) DO UPDATE SET reason = EXCLUDED.reason;

  IF photo.device_id = p_device_id THEN
    UPDATE public.meal_photos SET status = 'hidden', reason = 'withdrawn' WHERE id = photo.id;
    RETURN true;
  END IF;

  SELECT count(*) INTO reports FROM public.photo_reports
   WHERE photo_id = photo.id AND created_at > COALESCE(photo.reviewed_at, '-infinity');
  IF reports >= takedown_reports THEN
    UPDATE public.meal_photos SET status = 'hidden', reason = 'reported' WHERE id = photo.id;
    RETURN true;
  END IF;
  RETURN false;
END $$;

REVOKE ALL ON FUNCTION public.report_photo(text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.report_photo(text, text, text) TO anon, authenticated, service_role;
