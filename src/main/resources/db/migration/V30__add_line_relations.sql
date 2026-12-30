-- Tells whether a line has changed, without reading it.
alter table tour add column line_hash text generated always as (md5(simplified::text)) stored;
alter table recording add column line_hash text generated always as (md5(simplified::text)) stored;

-- Which tours and rides lead along the same way, and their colors. Comparing all lines with each other takes long.
create table line_relations (
    user_id  bigint primary key references app_user (id) on delete cascade,
    -- content of another version has to be calculated again
    version  integer not null,
    content  jsonb   not null
);
