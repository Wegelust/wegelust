-- What takes long to calculate for the achievements of a user, because it needs the lines of all their rides.
create table achievements (
    user_id  bigint primary key references app_user (id) on delete cascade,
    -- identifies the rides it was calculated from. If they are others now, it has to be calculated again
    rides    text  not null,
    content  jsonb not null
);
