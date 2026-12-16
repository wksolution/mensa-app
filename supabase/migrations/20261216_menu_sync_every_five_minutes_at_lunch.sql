-- The menu sync at lunch: every five minutes instead of every half hour.
--
-- The Studierendenwerk edits the day's plan while lunch is served (a dish
-- sells out, another takes its place). A guest in the queue should see that
-- within minutes, not at the next half hour.
--
-- The existing "today" job keeps its schedule and covers the rest of the day.
-- This adds a second job with the same command for the lunch hours:
--
--   2-57/5 9-13 * * 1-6    minutes 2, 7, 12 … 57 · 09–13 UTC · Monday–Saturday
--
-- pg_cron runs on UTC and knows no daylight saving, so the hours are the
-- union of both halves of the year: 10:02–14:57 in winter, 11:02–15:57 in
-- summer. Lunch (11:00–14:30 across the canteens) is inside it all year.
-- The odd minutes keep it clear of jobs on the full and the half hour: two
-- runs writing the same day at the same moment is the thing to avoid.
--
-- The sync jobs were set up in the dashboard and are not in the migrations,
-- so the command (the function's URL and its key) is copied from the existing
-- job instead of being written down here.

do $$
declare
  today_job cron.job%rowtype;
begin
  -- A database without any jobs (a local one, a shadow copy): nothing to copy from.
  if not exists (select 1 from cron.job) then
    raise notice 'no cron jobs in this database, mensa-menu-sync-lunch not scheduled';
    return;
  end if;

  -- The job that syncs today: it calls mensa-menu-sync without asking for the
  -- week or the long range ("today" is also what the function does unasked).
  select * into today_job
    from cron.job
   where command ilike '%mensa-menu-sync%'
     and command !~* 'mode[''"]?\s*[:,]\s*[''"]?(week|long)'
     and jobname is distinct from 'mensa-menu-sync-lunch'
   order by active desc, jobid
   limit 1;

  if not found then
    raise exception 'No cron job calling mensa-menu-sync for today was found, so there is no command to copy. List the jobs with: select jobid, jobname, schedule, active from cron.job order by jobid;';
  end if;

  -- By name, so running this again replaces the job instead of adding another.
  perform cron.schedule('mensa-menu-sync-lunch', '2-57/5 9-13 * * 1-6', today_job.command);

  raise notice 'mensa-menu-sync-lunch scheduled (2-57/5 9-13 * * 1-6) with the command of job % "%", which keeps its schedule "%"',
    today_job.jobid, today_job.jobname, today_job.schedule;
end $$;
