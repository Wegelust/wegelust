-- Tours of the demo account that are part of the application. Its visitors can not change or delete them, and only what they have
-- added themselves disappears every hour.
alter table tour add column prepared boolean not null default false;
