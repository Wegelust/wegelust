-- Whether supplies are shown along the route that is planned, and which ones.
alter table settings add column supply boolean not null default false;
alter table settings add column supply_types text[] not null default '{SUPERMARKET,BAKERY,DRINKING_WATER}';
-- Where suggested round trips lead to supplies: kilometer, type and whether it has been moved there.
alter table settings add column supply_stops jsonb not null default '[{"km": 30, "type": null, "moved": false}]';
-- What the suggested round trips should be like.
alter table settings add column loop_distance_meters int not null default 60000;
alter table settings add column loop_mtb_distance_meters int not null default 30000;
alter table settings add column loop_distance_tolerance_meters int not null default 5000;
alter table settings add column loop_ascent_meters int;
alter table settings add column loop_ascent_tolerance_meters int not null default 100;
alter table settings add column loop_ways text not null default 'MANY_NEW';
