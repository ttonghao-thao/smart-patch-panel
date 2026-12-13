alter table nms_switches
    add column poll_seconds integer check (poll_seconds between 30 and 86400),
    add column reach_failures integer not null default 0,
    add column collection_status varchar(20) not null default 'UNKNOWN',
    add column recheck_at timestamp,
    add column inventory_at timestamp,
    add column discovery_at timestamp;
create table switch_metrics (
    id bigserial primary key, switch_id bigint not null references nms_switches(id) on delete cascade,
    sampled_at timestamp not null default now(), metrics jsonb not null
);
create index ix_switch_metrics on switch_metrics(switch_id,sampled_at desc);
create table switch_traps (
    id bigserial primary key, switch_id bigint references nms_switches(id) on delete set null,
    source_ip varchar(64) not null, received_at timestamp not null default now(), last_seen_at timestamp not null default now(),
    version varchar(8) not null, oid text not null, event_type varchar(64) not null, if_index integer,
    state varchar(32) not null, repeats integer not null default 1, bindings jsonb not null
);
create index ix_switch_traps on switch_traps(source_ip,oid,last_seen_at desc);
create index ix_trap_retention on switch_traps(received_at);
create index ix_metrics_retention on switch_metrics(sampled_at);
