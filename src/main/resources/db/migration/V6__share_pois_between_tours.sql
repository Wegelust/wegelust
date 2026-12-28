-- Places that tours remember or lead to. Tours only refer to them, so a place is the same in all of them.
create table poi (
    id            text primary key,
    type          text             not null,
    name          text,
    opening_hours text,
    website       text,
    lon           double precision not null,
    lat           double precision not null
);

-- The ids of places from GPX files were only unique within a file.
update tour set pois = (
    select jsonb_agg(case when place ->> 'id' like 'gpx/%'
        then jsonb_set(place, '{id}', to_jsonb('gpx/' || tour.id || '/' || substr(place ->> 'id', 5)))
        else place end order by position)
    from jsonb_array_elements(tour.pois) with ordinality as places (place, position))
where pois <> '[]';

-- What was saved last is the most recent information.
insert into poi (id, type, name, opening_hours, website, lon, lat)
select distinct on (place ->> 'id') place ->> 'id', place ->> 'type', place ->> 'name', place ->> 'openingHours',
    place ->> 'website', (place ->> 'lon')::double precision, (place ->> 'lat')::double precision
from tour, jsonb_array_elements(tour.pois) as places (place)
order by place ->> 'id', tour.updated_at desc;

-- From now on only the ids. Waypoints that are places have a "poiId" as well.
update tour set pois = (
    select jsonb_agg(place -> 'id' order by position)
    from jsonb_array_elements(tour.pois) with ordinality as places (place, position))
where pois <> '[]';
