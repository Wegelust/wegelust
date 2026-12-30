-- How opaque the layers on the map are, in percent. With 100 they look as before.
-- The shaded hills are weaker than before, because they hid the roads in the Alps.
alter table settings add column cycle_routes_opacity integer not null default 100;
alter table settings add column hillshading_opacity integer not null default 50;
alter table settings add column contours_opacity integer not null default 100;
