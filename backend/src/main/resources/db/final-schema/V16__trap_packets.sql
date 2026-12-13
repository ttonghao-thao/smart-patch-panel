-- Older rows retain only the redacted summary. Never reconstruct missing values.
alter table switch_traps add column binding_hash bytea;
create table switch_trap_packets (
    id bigserial primary key,
    trap_id bigint not null references switch_traps(id) on delete cascade,
    received_at timestamp not null default now(),
    detail jsonb not null
);
create index ix_trap_packets_parent on switch_trap_packets(trap_id,id desc);
create index ix_trap_recent on switch_traps(last_seen_at desc,id desc);
