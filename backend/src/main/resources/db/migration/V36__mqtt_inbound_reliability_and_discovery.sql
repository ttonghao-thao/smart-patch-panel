create table if not exists mqtt_inbound_inbox (
    id bigserial primary key,
    topic varchar(500) not null,
    raw_payload text not null,
    qos integer not null default 0,
    retained boolean not null default false,
    duplicate_message boolean not null default false,
    customer_id varchar(128),
    dtu_code varchar(128),
    msg_id varchar(128),
    message_type varchar(64),
    processing_status varchar(32) not null default 'RECEIVED',
    retry_count integer not null default 0,
    last_error varchar(2000),
    received_at timestamp not null default now(),
    processed_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint chk_mqtt_inbound_inbox_status check (
        processing_status in ('RECEIVED', 'WAITING_DTU', 'RETRYING', 'PROCESSED', 'DUPLICATE', 'FAILED')
    )
);

create index if not exists idx_mqtt_inbound_inbox_status_identity
    on mqtt_inbound_inbox(processing_status, customer_id, dtu_code, received_at);
create index if not exists idx_mqtt_inbound_inbox_received
    on mqtt_inbound_inbox(received_at desc);

create table if not exists mqtt_discovery_requests (
    request_id varchar(128) primary key,
    topic varchar(500) not null,
    customer_id varchar(128),
    status varchar(32) not null default 'PUBLISHING',
    response_count integer not null default 0,
    published_at timestamp,
    expires_at timestamp not null,
    last_response_at timestamp,
    error_message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    constraint chk_mqtt_discovery_request_status check (
        status in ('PUBLISHING', 'PUBLISHED', 'RESPONDED', 'FAILED')
    )
);

create index if not exists idx_mqtt_discovery_requests_created
    on mqtt_discovery_requests(created_at desc);

create table if not exists mqtt_discovery_responses (
    id bigserial primary key,
    request_id varchar(128) not null references mqtt_discovery_requests(request_id) on delete cascade,
    customer_id varchar(128) not null,
    dtu_code varchar(128) not null,
    register_msg_id varchar(128) not null,
    responded_at timestamp not null default now(),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(request_id, customer_id, dtu_code)
);

create index if not exists idx_mqtt_discovery_responses_request
    on mqtt_discovery_responses(request_id, responded_at);
