-- Keep a dish that was taken off the plan while it was being served.
--
-- The Studierendenwerk edits the day's plan during service: a dish sells out
-- or the kitchen swaps it for another (on 2026-12-14 the Zentralmensa's
-- "Vegetarisch" went from "Zwei Valess Milchschnitzel" to "Gefüllte Paprika
-- mit Spinat"). Until now a counter had exactly one meal_dates row per day,
-- so a swap overwrote the old dish's row: the old dish was no longer
-- "served" anywhere, its photos and ratings were refused, and it vanished
-- from the day and the archive.
--
-- 1. A counter keeps one row per dish it served that day: the unique key now
--    includes the meal, so a swap adds a row for the new dish and the sync
--    deactivates the old one instead of overwriting it.
-- 2. removed_during_service marks a row the sync deactivated after the
--    canteen opened while the rest of the day stayed on the plan. The app
--    keeps those as "Nicht mehr da" (still rateable, still in the archive);
--    rows deactivated before opening are corrections and stay hidden.

ALTER TABLE public.meal_dates
  ADD COLUMN IF NOT EXISTS removed_during_service boolean NOT NULL DEFAULT false;

-- Drop the one-row-per-counter rule under whatever name it carries
-- (meal_dates_served_on_category_canteen_key in the 2026-05 schema dump).
DO $$
DECLARE
  c record;
BEGIN
  FOR c IN
    SELECT con.conname
      FROM pg_constraint con
     WHERE con.conrelid = 'public.meal_dates'::regclass
       AND con.contype = 'u'
       AND (SELECT array_agg(att.attname::text ORDER BY att.attname::text)
              FROM unnest(con.conkey) k
              JOIN pg_attribute att ON att.attrelid = con.conrelid AND att.attnum = k)
           = ARRAY['canteen_id', 'category', 'served_on']
  LOOP
    EXECUTE format('ALTER TABLE public.meal_dates DROP CONSTRAINT %I', c.conname);
  END LOOP;
END $$;
DROP INDEX IF EXISTS public.meal_dates_served_on_category_canteen_key;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint
     WHERE conrelid = 'public.meal_dates'::regclass
       AND conname = 'meal_dates_served_on_category_canteen_meal_key'
  ) THEN
    ALTER TABLE public.meal_dates
      ADD CONSTRAINT meal_dates_served_on_category_canteen_meal_key
      UNIQUE (served_on, category, canteen_id, meal_id);
  END IF;
END $$;
