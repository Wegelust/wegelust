-- ROAD used the same routing as ROAD_FAST does now, so saved routes stay the same.
update tour set profile = 'ROAD_FAST' where profile = 'ROAD';
