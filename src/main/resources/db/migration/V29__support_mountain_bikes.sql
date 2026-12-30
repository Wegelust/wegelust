-- Whether the map shows trails for mountain bikes, and how opaque they are, in percent.
alter table settings add column mtb_trails boolean not null default false;
alter table settings add column mtb_trails_opacity integer not null default 100;

-- Average speed with a mountain bike in km/h, including climbs, for tours without their own.
alter table settings add column mtb_speed double precision not null default 13;

-- The surfaces now also tell how difficult the trails are. For rides with a mountain bike they are found again.
update recording set surfaces = null where bike = 'MTB';
update tour set surfaces = null where bike = 'MTB' and mode = 'IMPORTED';
