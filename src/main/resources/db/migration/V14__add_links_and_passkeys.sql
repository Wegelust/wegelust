-- Links that can be used once: to create an account, or to choose a new password.
create table one_time_link (
    id         bigint generated always as identity primary key,
    -- SHA-256, the link itself is only shown when it is created
    token_hash bytea       not null unique,
    -- INVITATION or PASSWORD
    kind       text        not null,
    -- whom the invitation is for, as a note of the admin
    note       text,
    -- of the account that will be created, null for a new password
    role       text,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null,
    used_at    timestamptz,
    -- whose password can be changed, or the account an invitation has led to
    user_id    bigint references app_user (id) on delete cascade
);

-- The tables of Spring Security for passkeys. It knows users by their name.
alter table app_user add constraint app_user_username_key unique (username);

create table user_entities (
    id           varchar(1000) not null primary key,
    name         text          not null unique references app_user (username) on delete cascade,
    display_name varchar(200)
);

create table user_credentials (
    credential_id                varchar(1000) not null primary key,
    user_entity_user_id          varchar(1000) not null references user_entities (id) on delete cascade,
    public_key                   bytea         not null,
    signature_count              bigint,
    uv_initialized               boolean,
    backup_eligible              boolean       not null,
    authenticator_transports     varchar(1000),
    public_key_credential_type   varchar(100),
    backup_state                 boolean       not null,
    attestation_object           bytea,
    attestation_client_data_json bytea,
    created                      timestamp,
    last_used                    timestamp,
    label                        varchar(1000) not null
);
create index user_credentials_user on user_credentials (user_entity_user_id);
