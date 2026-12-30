-- The line for maps with many tours, with far fewer points than the coordinates.
alter table tour add column simplified jsonb;
alter table recording add column simplified jsonb;
