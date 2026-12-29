-- Contains a row after the default regions have been requested, so that they do not come back when all have been removed.
create table default_regions_requested (
    id boolean primary key check (id)
);
