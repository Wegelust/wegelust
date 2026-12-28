-- Places near the route that have been remembered while planning. The route does not lead to them.
alter table tour add column pois jsonb not null default '[]';
