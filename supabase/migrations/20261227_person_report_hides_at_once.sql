-- A photo reported as showing a person comes down at once (2026-12-27).
--
-- Someone shown in a photo has a claim to have it taken down as soon as we
-- know of it; waiting for four more installs to agree (20261215) is not an
-- answer to that. So a single report with the reason 'privacy' ("Zeigt eine
-- Person oder persönliche Daten") hides the photo for everyone, with
--
--   status 'hidden', reason 'person_reported'
--
-- until someone has looked at it (photo_reports_open lists it):
--   • it does show a person:  leave it hidden, or delete the row and the file;
--     `update meal_photos set reason = 'reported' where id = …` makes it count
--     towards the uploader's ban like any other photo taken down;
--   • it doesn't:  `update meal_photos set status = 'approved', reason = null,
--     reviewed_at = now() where id = …` puts it back.
--
-- One report is also one troll's worth, so:
--   • 'person_reported' does not count towards the upload ban until a review
--     turns it into 'reported' (meal-photo-upload, takenDown);
--   • an install takes down at most three photos a day this way, its further
--     'privacy' reports count like any other report;
--   • a photo that was reviewed and put back (reviewed_at set) is not hidden
--     by a single report again: from then on five reports, as for the rest.
-- The uploader can still delete a photo hidden this way, which removes the
-- file (meal-photo-upload, DELETE).
--
-- Everything else stays as in 20261215_photo_takedown_after_five_reports.

CREATE OR REPLACE FUNCTION public.report_photo(p_path text, p_device_id text, p_reason text)
RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  takedown_reports constant integer := 5;
  person_takedowns_per_day constant integer := 3;
  photo public.meal_photos;
  reports integer;
  over_person_limit boolean;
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

  -- Counted before this report goes in: the photos this install took down
  -- today by saying they show a person.
  SELECT count(*) INTO reports
    FROM public.photo_reports r
    JOIN public.meal_photos p ON p.id = r.photo_id
   WHERE r.device_id = p_device_id
     AND r.reason = 'privacy'
     AND r.created_at > now() - interval '1 day'
     AND p.status = 'hidden' AND p.reason = 'person_reported';
  over_person_limit := reports >= person_takedowns_per_day;

  INSERT INTO public.photo_reports (photo_id, device_id, reason)
  VALUES (photo.id, p_device_id, p_reason)
  ON CONFLICT (photo_id, device_id) DO UPDATE SET reason = EXCLUDED.reason;

  IF photo.device_id = p_device_id THEN
    UPDATE public.meal_photos SET status = 'hidden', reason = 'withdrawn' WHERE id = photo.id;
    RETURN true;
  END IF;

  IF p_reason = 'privacy' AND photo.reviewed_at IS NULL AND NOT over_person_limit THEN
    UPDATE public.meal_photos SET status = 'hidden', reason = 'person_reported' WHERE id = photo.id;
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

-- The list of reported photos says why a photo is down, so the ones waiting
-- for a look after a single report stand out. (Dropped first: a view can't
-- get a column in the middle with CREATE OR REPLACE.)
DROP VIEW IF EXISTS public.photo_reports_open;
CREATE VIEW public.photo_reports_open WITH (security_invoker = true) AS
SELECT p.id,
       p.status,
       p.reason                                AS hidden_because,
       COALESCE(m.title, p.side_name)          AS subject,
       p.path,
       count(*)::int                           AS reports,
       array_agg(DISTINCT r.reason)            AS reasons,
       max(r.created_at)                       AS last_report,
       p.created_at                            AS uploaded_at
  FROM public.meal_photos p
  JOIN public.photo_reports r
    ON r.photo_id = p.id AND r.created_at > COALESCE(p.reviewed_at, '-infinity')
  LEFT JOIN public.meals m ON m.id = p.meal_id
 GROUP BY p.id, m.title
 ORDER BY (p.status = 'hidden' AND p.reason = 'person_reported') DESC, last_report DESC;

REVOKE ALL ON public.photo_reports_open FROM PUBLIC, anon, authenticated;
