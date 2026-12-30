-- Whether the map shows trails for mountain bikes, and how opaque they are, in percent.
alter table settings add column mtb_trails boolean not null default false;
alter table settings add column mtb_trails_opacity integer not null default 100;

-- Average speed with a mountain bike in km/h, including climbs, for tours without their own.
alter table settings add column mtb_speed double precision not null default 13;
