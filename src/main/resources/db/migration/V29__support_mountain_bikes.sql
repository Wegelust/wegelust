-- Whether the map shows trails for mountain bikes, and how opaque they are, in percent.
alter table settings add column mtb_trails boolean not null default false;
alter table settings add column mtb_trails_opacity integer not null default 100;

-- Average speed with a mountain bike in km/h, including climbs, for tours without their own.
alter table settings add column mtb_speed double precision not null default 13;

-- The surfaces now also tell how difficult the trails are. For rides with a mountain bike they are found again.
update recording set surfaces = null where bike = 'MTB';
update tour set surfaces = null where bike = 'MTB' and mode = 'IMPORTED';

-- Ways from OpenStreetMap whose difficulty for mountain bikes is known. Like places they belong to regions.
create table trail (
    region_id  text     not null references region (id) on delete cascade,
    id         bigint   not null,
    -- From 0 to 6, like in the tag mtb:scale.
    level      smallint not null,
    -- Only in the direction of the line.
    oneway     boolean  not null,
    -- Made for bikes, or at least explicitly meant for them.
    for_bikes  boolean  not null,
    name       text,
    -- Longitude and latitude in turn, in ten-millionths of a degree like in OpenStreetMap.
    line       integer[] not null,
    -- Of the middle.
    tile_x     integer  not null,
    tile_y     integer  not null,
    primary key (region_id, id)
);
create index trail_tile on trail (tile_x, tile_y);

create unlogged table trail_import (
    id        bigint    not null,
    level     smallint  not null,
    oneway    boolean   not null,
    for_bikes boolean   not null,
    name      text,
    line      integer[] not null,
    tile_x    integer   not null,
    tile_y    integer   not null
);

-- Null until the region has been imported together with its trails.
alter table region add column trail_count integer;

-- Existing regions have no trails yet, so they are imported again. Their places stay until then.
update region set state = 'WAITING', error = null, requested_at = now() where state in ('DONE', 'FAILED');
