-- Like those of a tour. Null if they still have to be found, empty if that is not possible.
alter table recording add column surfaces jsonb;
