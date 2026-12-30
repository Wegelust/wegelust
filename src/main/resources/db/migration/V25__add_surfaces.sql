-- What the ways of a planned route are made of, in sections by their distance from the start. Null if that is not known.
alter table tour add column surfaces jsonb;
