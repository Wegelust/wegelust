-- Everything that belongs to somebody gets an owner. Nobody knows whose the existing tours are, so there must not be any.
do $$
begin
    if exists (select from tour) or exists (select from recording) then
        raise exception 'There already are tours or recordings, but no user they could belong to. Nothing has been changed.';
    end if;
end
$$;

create table app_user (
    id                  bigint generated always as identity primary key,
    username            text        not null,
    password_hash       text        not null,
    -- ADMIN, USER, or DEMO for the shared account to try Wegelust
    role                text        not null,
    locked              boolean     not null default false,
    created_at          timestamptz not null default now(),
    password_changed_at timestamptz not null default now(),
    last_login_at       timestamptz
);
create unique index app_user_username on app_user (lower(username));

alter table tour add column user_id bigint not null references app_user (id) on delete cascade;
alter table tour drop constraint tour_content_hash_key;
alter table tour add constraint tour_content_hash_key unique (user_id, content_hash);
create index tour_user on tour (user_id);

alter table recording add column user_id bigint not null references app_user (id) on delete cascade;
alter table recording drop constraint recording_content_hash_key;
alter table recording add constraint recording_content_hash_key unique (user_id, content_hash);

-- The places of tours. Each user has their own copy, so nobody can change those of others.
delete from poi;
alter table poi add column user_id bigint not null references app_user (id) on delete cascade;
alter table poi drop constraint poi_pkey;
alter table poi add primary key (user_id, id);

-- One row for each user instead of a single one for all.
delete from settings;
alter table settings drop column id;
alter table settings add column user_id bigint primary key references app_user (id) on delete cascade;
delete from trip_form;
alter table trip_form drop column id;
alter table trip_form add column user_id bigint primary key references app_user (id) on delete cascade;

-- The tables of Spring Session, so that a deployment signs nobody out.
create table spring_session (
    primary_id            char(36) not null primary key,
    session_id            char(36) not null,
    creation_time         bigint   not null,
    last_access_time      bigint   not null,
    max_inactive_interval int      not null,
    expiry_time           bigint   not null,
    principal_name        varchar(100)
);
create unique index spring_session_ix1 on spring_session (session_id);
create index spring_session_ix2 on spring_session (expiry_time);
create index spring_session_ix3 on spring_session (principal_name);

create table spring_session_attributes (
    session_primary_id char(36)     not null references spring_session (primary_id) on delete cascade,
    attribute_name     varchar(200) not null,
    attribute_bytes    bytea        not null,
    primary key (session_primary_id, attribute_name)
);
