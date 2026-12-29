-- Points that a user recommends. A highlight can be a place like a supermarket at the same time.
create table highlight (
    id          bigint generated always as identity primary key,
    user_id     bigint           not null references app_user (id) on delete cascade,
    name        text             not null,
    description text,
    lon         double precision not null,
    lat         double precision not null,
    -- What it is besides a highlight, and which place of OpenStreetMap. Null if that is not known.
    poi_type    text,
    poi_id      text,
    -- Later users can share them with others.
    visibility  text             not null default 'PRIVATE',
    -- The position in the file it comes from. It stays when the highlight is moved, so that the next import recognizes it.
    import_key  text,
    created_at  timestamptz      not null default now(),
    unique (user_id, import_key)
);

-- Tours show the current state of their highlights.
create table tour_highlight (
    tour_id      bigint not null references tour (id) on delete cascade,
    highlight_id bigint not null references highlight (id) on delete cascade,
    primary key (tour_id, highlight_id)
);
create index tour_highlight_highlight_id on tour_highlight (highlight_id);

-- Recordings keep what was there at the time of the ride, even if the highlight is changed or deleted.
create table recording_highlight (
    id           bigint generated always as identity primary key,
    recording_id bigint           not null references recording (id) on delete cascade,
    highlight_id bigint           references highlight (id) on delete set null,
    name         text             not null,
    poi_type     text,
    lon          double precision not null,
    lat          double precision not null,
    unique (recording_id, lon, lat)
);
create index recording_highlight_highlight_id on recording_highlight (highlight_id);

-- Pictures of a tour or a recording, reduced in size and without the data of the camera.
create table picture (
    id           bigint generated always as identity primary key,
    user_id      bigint      not null references app_user (id) on delete cascade,
    tour_id      bigint      references tour (id) on delete cascade,
    recording_id bigint      references recording (id) on delete cascade,
    -- UPLOAD or KOMOOT
    source       text        not null,
    -- SHA-256 of the uploaded file
    content_hash text        not null,
    -- Empty after a picture of Komoot has been deleted. The row stays, so that the next import does not bring it back.
    content      bytea,
    thumbnail    bytea,
    width        integer     not null,
    height       integer     not null,
    title        text,
    lon          double precision,
    lat          double precision,
    taken_at     timestamptz,
    created_at   timestamptz not null default now(),
    check (num_nonnulls(tour_id, recording_id) = 1),
    unique (tour_id, content_hash),
    unique (recording_id, content_hash)
);
create index picture_user_id on picture (user_id);

-- Where imported tours come from, like recording_source.
create table tour_source (
    user_id      bigint      not null references app_user (id) on delete cascade,
    source       text        not null,
    external_id  text        not null,
    -- Empty if it has been deleted. The row stays, so that it is not imported again.
    tour_id      bigint      references tour (id) on delete set null,
    -- Of the line in the file, to notice that it has been changed there.
    content_hash text        not null,
    created_at   timestamptz not null default now(),
    primary key (user_id, source, external_id)
);
create index tour_source_tour_id on tour_source (tour_id);

-- Unknown for services whose rides never change.
alter table recording_source add column content_hash text;
