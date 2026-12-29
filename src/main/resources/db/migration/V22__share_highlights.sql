-- Shared highlights have visibility PUBLIC. They stay without their creator when the account is deleted, with their pictures.
alter table highlight alter column user_id drop not null;
alter table picture alter column user_id drop not null;
create index highlight_public on highlight (id) where visibility = 'PUBLIC';

-- What others have noticed about a shared highlight. The creator does not see who it was.
create table highlight_report (
    highlight_id bigint      not null references highlight (id) on delete cascade,
    user_id      bigint      not null references app_user (id) on delete cascade,
    text         text        not null,
    -- Whether the creator has checked it. It stays until an admin has done so as well.
    answered     boolean     not null default false,
    created_at   timestamptz not null default now(),
    primary key (highlight_id, user_id)
);
