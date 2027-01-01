-- Lodgings that are certified to suit cyclists, and campsites that are known to have space for tents.
-- False also means that OpenStreetMap does not tell. They only decide about the order, no lodging is left out.
alter table place add column bike_friendly boolean not null default false;
alter table place add column tents boolean not null default false;
alter table place_import add column bike_friendly boolean not null default false;
alter table place_import add column tents boolean not null default false;
alter table poi add column bike_friendly boolean not null default false;
alter table poi add column tents boolean not null default false;

-- Only a new import knows them. Until it is complete the places stay as they are.
update region set state = 'WAITING', error = null, requested_at = now() where state in ('DONE', 'FAILED');
