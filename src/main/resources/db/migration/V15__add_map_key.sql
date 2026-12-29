-- The API key of Esri for satellite images, there is at most one.
create table map_key (
    id         boolean     not null primary key default true check (id),
    api_key    text        not null,
    expires_on date        not null,
    created_at timestamptz not null default now()
);
