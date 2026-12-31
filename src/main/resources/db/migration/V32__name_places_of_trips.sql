-- Places that were found by their name keep it.
alter table trip_form add column start_label varchar(200);
alter table trip_form add column destination_label varchar(200);

-- The home that users have entered. Without a row it is recognized from their rides.
create table home (
    user_id      bigint primary key references app_user (id) on delete cascade,
    lon          double precision not null,
    lat          double precision not null,
    address      varchar(200) not null,
    -- where most rides start now, although the user does not live there
    rejected_lon double precision,
    rejected_lat double precision
);
