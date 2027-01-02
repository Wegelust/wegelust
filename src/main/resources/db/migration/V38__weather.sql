-- Whether the weather is requested for routes. Then rough places along them are sent to a provider.
alter table settings add column weather boolean not null default true;
