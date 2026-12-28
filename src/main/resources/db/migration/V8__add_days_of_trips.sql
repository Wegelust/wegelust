-- Only for trips of several days: what each day should have at most, and what the days are like.
alter table tour add column max_day_distance_meters integer;
alter table tour add column max_day_ascent_meters integer;
alter table tour add column days jsonb;
