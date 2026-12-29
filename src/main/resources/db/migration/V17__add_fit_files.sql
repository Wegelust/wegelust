-- The uploaded file, if it is a FIT file instead of a GPX file.
alter table recording add column fit bytea;
-- To find other recordings of the same ride. Known only if the file contains times.
alter table recording add column ended_at timestamptz;
update recording
set ended_at = (select to_timestamp(max(time::bigint)) from jsonb_array_elements_text(times) as time)
where jsonb_typeof(times) = 'array';
create index recording_user_id_started_at on recording (user_id, started_at);
