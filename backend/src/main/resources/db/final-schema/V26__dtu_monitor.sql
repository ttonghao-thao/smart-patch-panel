-- Removing a monitor entry preserves ownership, command history and asset references.
alter table dtu_controllers add column monitor_hidden boolean not null default false;
