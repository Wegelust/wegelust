-- Lets a device or an app send rides of a user, and nothing else. Only a hash, so the token can not be found out here.
create table upload_token (
    user_id      bigint      primary key references app_user (id) on delete cascade,
    token_hash   bytea       not null unique,
    last_used_at timestamptz,
    created_at   timestamptz not null default now()
);
