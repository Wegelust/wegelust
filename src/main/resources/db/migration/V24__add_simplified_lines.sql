-- The line for maps with many tours, with far fewer points than the coordinates. Those of existing tours and recordings
-- are calculated when they are needed for the first time.
alter table tour add column simplified jsonb;
alter table recording add column simplified jsonb;
