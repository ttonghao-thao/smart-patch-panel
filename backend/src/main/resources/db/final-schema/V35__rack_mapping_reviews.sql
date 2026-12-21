-- Local review state only. No extension to the MQTT envelope.
create table rack_mapping_reviews (
    query_id bigint primary key references commands(id) on delete cascade,
    rack_id bigint not null,
    link_id bigint,
    target_scope jsonb not null,
    approved_ids jsonb,
    review_id uuid unique,
    snapshot jsonb,
    sync_id bigint references commands(id) on delete set null,
    consumed_at timestamp,
    check ((review_id is null) = (snapshot is null))
);
