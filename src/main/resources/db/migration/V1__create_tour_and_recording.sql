-- A planned route. Imported routes have mode IMPORTED, no profile and no waypoints.
create table tour (
    id              bigint generated always as identity primary key,
    name            text             not null,
    mode            text             not null,
    profile         text,
    waypoints       jsonb            not null,
    coordinates     jsonb            not null,
    distance_meters double precision not null,
    ascent_meters   double precision not null,
    content_hash    text unique,
    created_at      timestamptz      not null default now(),
    updated_at      timestamptz      not null default now()
);

-- A ride that actually took place. Only recordings are part of the heatmap.
create table recording (
    id              bigint generated always as identity primary key,
    name            text             not null,
    started_at      timestamptz,
    coordinates     jsonb            not null,
    distance_meters double precision not null,
    ascent_meters   double precision not null,
    content_hash    text             not null unique,
    created_at      timestamptz      not null default now()
);
