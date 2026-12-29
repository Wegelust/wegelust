-- What the user has chosen last. It used to be in the local storage of the browser, where it could not be migrated.
alter table settings add column base_map text not null default 'STANDARD';
alter table settings add column cycle_routes boolean not null default false;
alter table settings add column hillshading boolean not null default false;
alter table settings add column contours boolean not null default false;
-- OFF, ALL or a kind of bike.
alter table settings add column heatmap text not null default 'OFF';
-- Average speed in km/h, including climbs, for tours without their own.
alter table settings add column road_speed double precision not null default 25;
alter table settings add column gravel_speed double precision not null default 18;
-- Where suggested round trips start.
alter table settings add column round_trip_start_lon double precision;
alter table settings add column round_trip_start_lat double precision;

-- The form for trips of several days. There is one user, so there is exactly one row.
create table trip_form (
    id                      boolean primary key default true check (id),
    start_lon               double precision,
    start_lat               double precision,
    destination_lon         double precision,
    destination_lat         double precision,
    days                    integer not null default 4,
    rest_days               integer not null default 0,
    max_day_distance_meters integer not null default 90000,
    max_day_ascent_meters   integer not null default 900,
    lodging_types           text[]  not null default '{HOTEL,GUEST_HOUSE,HOSTEL,CAMP_SITE}',
    lodging_distance_meters integer not null default 2000,
    supply                  boolean not null default false,
    supply_types            text[]  not null default '{SUPERMARKET,BAKERY,FUEL,CEMETERY,HUT,DRINKING_WATER}',
    supply_distance_meters  integer not null default 500,
    supply_gap_meters       integer not null default 20000
);
insert into trip_form default values;

-- Average speed in km/h, including climbs. Null as long as the user has not entered one, then that of the bike applies.
alter table tour add column speed double precision;
