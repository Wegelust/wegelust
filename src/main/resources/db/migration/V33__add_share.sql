-- A public link to a tour or a ride. There is at most one for each, and it ends when the row is deleted.
create table share (
    -- Not hashed as those of invitations, because its owner can copy the link again.
    token         text primary key,
    user_id       bigint      not null references app_user (id) on delete cascade,
    tour_id       bigint unique references tour (id) on delete cascade,
    recording_id  bigint unique references recording (id) on delete cascade,
    show_start    boolean     not null,
    show_end      boolean     not null,
    show_pictures boolean     not null,
    created_at    timestamptz not null default now(),
    check (num_nonnulls(tour_id, recording_id) = 1)
);
create index share_user on share (user_id);

-- Circles around starts and destinations that others must not find, for all links of a user. The position is a random one near
-- the place, the place itself is not stored.
create table hidden_area (
    id      bigint generated always as identity primary key,
    user_id bigint           not null references app_user (id) on delete cascade,
    lon     double precision not null,
    lat     double precision not null
);
create index hidden_area_user on hidden_area (user_id);
