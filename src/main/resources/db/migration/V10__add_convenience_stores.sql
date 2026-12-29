-- Small shops can be searched as well.
alter table trip_form alter column supply_types
    set default '{SUPERMARKET,CONVENIENCE,BAKERY,FUEL,CEMETERY,HUT,DRINKING_WATER}';
update trip_form set supply_types = array_append(supply_types, 'CONVENIENCE') where 'SUPERMARKET' = any (supply_types);
