-- Acknowledgement is bound to the source and destination, never inherited by another mapping.
alter table cad_floor_candidates add column reviewed_mapping text;
