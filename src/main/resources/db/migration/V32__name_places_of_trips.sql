-- Places that were found by their name keep it.
alter table trip_form add column start_label varchar(200);
alter table trip_form add column destination_label varchar(200);
