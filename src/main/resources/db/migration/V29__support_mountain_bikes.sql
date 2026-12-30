-- Whether the map shows trails for mountain bikes, and how opaque they are, in percent.
alter table settings add column mtb_trails boolean not null default false;
alter table settings add column mtb_trails_opacity integer not null default 100;
