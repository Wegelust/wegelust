-- What turning the mouse wheel or scrolling with a trackpad does to the map: ZOOM or MOVE.
alter table settings add column scrolling text not null default 'ZOOM';
