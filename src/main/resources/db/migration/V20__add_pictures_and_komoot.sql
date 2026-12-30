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
