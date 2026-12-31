-- How the map looks: CYCLING or CLASSIC.
alter table settings add column map_style text not null default 'CYCLING';
