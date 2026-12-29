-- An extract of Geofabrik, imported or waiting for it.
create table region (
    id           text primary key,
    name         text        not null,
    -- WAITING, RUNNING, DONE or FAILED. A region with places keeps them until the next import is complete.
    state        text        not null default 'WAITING',
    error        text,
    requested_at timestamptz not null default now(),
    -- The following describe the places. They are null until the first import is complete.
    imported_at  timestamptz,
    data_from    timestamptz,
    place_count  integer,
    -- The area for which there are places, in the format of Osmosis (.poly).
    outline      text
);

-- Places from OpenStreetMap. Regions overlap at their borders, so a place may be part of several ones.
create table place (
    region_id     text             not null references region (id) on delete cascade,
    id            text             not null,
    -- A fuel station with a hotel belongs to two categories.
    category      text             not null,
    type          text             not null,
    name          text,
    opening_hours text,
    website       text,
    lon           double precision not null,
    lat           double precision not null,
    radius        double precision not null,
    tile_x        integer          not null,
    tile_y        integer          not null,
    primary key (region_id, id, category)
);
create index place_tile on place (tile_x, tile_y);

-- Collects the places of the region that is imported. Lost after a crash, then the import starts again anyway.
create unlogged table place_import (
    id            text             not null,
    category      text             not null,
    type          text             not null,
    name          text,
    opening_hours text,
    website       text,
    lon           double precision not null,
    lat           double precision not null,
    radius        double precision not null,
    tile_x        integer          not null,
    tile_y        integer          not null
);
