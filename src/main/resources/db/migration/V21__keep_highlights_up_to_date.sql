-- The place of OpenStreetMap as it was when the highlight was linked to it or checked by the user, to notice changes.
alter table highlight add column poi_name text;
alter table highlight add column poi_lon double precision;
alter table highlight add column poi_lat double precision;
-- What the user should check: MISSING, CLOSED, MOVED or RENAMED. Null if there is nothing.
alter table highlight add column problem text;
-- Since when it does not exist any longer. It stays for the tours that contain it.
alter table highlight add column archived_at timestamptz;
-- Whether the user has created or changed it. Others only exist as long as a tour or recording contains them.
alter table highlight add column kept boolean not null default false;

-- Highlights look for their place by its id.
create index place_id on place (id);

-- Former places that OpenStreetMap still knows, for example with the tag disused:shop.
create table closed_place (
    region_id text not null references region (id) on delete cascade,
    id        text not null,
    primary key (region_id, id)
);
create index closed_place_id on closed_place (id);

-- Whether the map shows the own highlights while planning.
alter table settings add column highlights boolean not null default false;

-- Pictures of highlights, next to those of tours and recordings.
alter table picture add column highlight_id bigint references highlight (id) on delete cascade;
alter table picture drop constraint picture_check;
alter table picture add constraint picture_check check (num_nonnulls(tour_id, recording_id, highlight_id) = 1);
alter table picture add unique (highlight_id, content_hash);
