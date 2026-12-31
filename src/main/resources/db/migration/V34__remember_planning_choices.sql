-- Whether supplies are shown along the route that is planned, and which ones.
alter table settings add column supply boolean not null default false;
alter table settings add column supply_types text[] not null default '{SUPERMARKET,BAKERY,DRINKING_WATER}';
