-- The access of a user to the Personal API of Garmin. The key is encrypted, see SecretBox.
create table garmin_account (
    user_id         bigint      primary key references app_user (id) on delete cascade,
    api_key         bytea       not null,
    -- as entered by the user, only to remind them
    expires_on      date,
    last_fetched_at timestamptz,
    created_at      timestamptz not null default now()
);

-- Where recordings come from. The same ride can come from several sources.
create table recording_source (
    user_id      bigint      not null references app_user (id) on delete cascade,
    source       text        not null,
    external_id  text        not null,
    -- Empty if it has been deleted or was not imported. The row stays, so that it is not imported again.
    recording_id bigint      references recording (id) on delete set null,
    created_at   timestamptz not null default now(),
    primary key (user_id, source, external_id)
);
create index recording_source_recording_id on recording_source (recording_id);
