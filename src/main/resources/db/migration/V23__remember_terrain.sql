-- Whether the map shows the mountains in 3D.
alter table settings add column terrain boolean not null default false;
