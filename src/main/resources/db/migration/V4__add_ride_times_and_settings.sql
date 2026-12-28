-- Times are epoch seconds, one for each coordinate, null where the file has none.
alter table recording add column times jsonb;
-- Without stops. Known only if the file contains times.
alter table recording add column moving_seconds bigint;
-- The uploaded file, to read more from it later on.
alter table recording add column gpx bytea;

-- There is one user, so there is exactly one row.
create table settings (
    id                         boolean          primary key default true check (id),
    pause_minutes              integer          not null default 5,
    climb_min_length_meters    integer          not null default 500,
    climb_min_gradient_percent double precision not null default 3
);
insert into settings default values;
