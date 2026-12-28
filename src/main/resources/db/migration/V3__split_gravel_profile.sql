-- GRAVEL used the same routing as GRAVEL_FAST does now, so saved routes stay the same.
update tour set profile = 'GRAVEL_FAST' where profile = 'GRAVEL';
