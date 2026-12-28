-- The kind of bike, ROAD or GRAVEL. For planned routes it follows from the profile.
alter table tour add column bike text;
alter table recording add column bike text;

-- It is not known for what was imported before. There are only examples so far, so any mixture will do.
update tour set bike = case
    when profile like 'GRAVEL%' then 'GRAVEL'
    when profile is null and id % 3 = 0 then 'GRAVEL'
    else 'ROAD' end;
update recording set bike = case when id % 3 = 0 then 'GRAVEL' else 'ROAD' end;

alter table tour alter column bike set not null;
alter table recording alter column bike set not null;
