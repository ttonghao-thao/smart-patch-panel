alter table mqtt_client_configs
    add column if not exists customer_id varchar(64),
    add column if not exists customer_type integer not null default 1;

drop index if exists uk_mqtt_client_configs_name;

with expanded as (
    select cfg.*,
           trim(token.value) as migrated_customer_id,
           token.ordinality as customer_order
    from mqtt_client_configs cfg
    cross join lateral regexp_split_to_table(
        coalesce(nullif(cfg.customer_ids, ''), nullif(cfg.default_customer_id, ''), 'CUST_001'),
        '[,;\s]+'
    ) with ordinality as token(value, ordinality)
    where trim(token.value) <> ''
),
first_customer as (
    select distinct on (id)
           id,
           migrated_customer_id
    from expanded
    order by id, customer_order
)
update mqtt_client_configs cfg
set customer_id = first_customer.migrated_customer_id
from first_customer
where cfg.id = first_customer.id
  and (cfg.customer_id is null or trim(cfg.customer_id) = '');

with expanded as (
    select cfg.*,
           trim(token.value) as migrated_customer_id,
           token.ordinality as customer_order
    from mqtt_client_configs cfg
    cross join lateral regexp_split_to_table(
        coalesce(nullif(cfg.customer_ids, ''), nullif(cfg.default_customer_id, ''), 'CUST_001'),
        '[,;\s]+'
    ) with ordinality as token(value, ordinality)
    where trim(token.value) <> ''
),
additional_customers as (
    select distinct on (migrated_customer_id)
           *
    from expanded
    where customer_order > 1
    order by migrated_customer_id, id
)
insert into mqtt_client_configs(
    config_name,
    broker_uri,
    client_id,
    username,
    password,
    root_topic,
    customer_id,
    customer_type,
    qos,
    keep_alive_seconds,
    clean_session,
    tls_enabled,
    enabled,
    status,
    remark,
    created_at,
    updated_at
)
select config_name,
       broker_uri,
       client_id,
       username,
       password,
       root_topic,
       migrated_customer_id,
       1,
       qos,
       keep_alive_seconds,
       clean_session,
       tls_enabled,
       enabled,
       status,
       remark,
       now(),
       now()
from additional_customers
where not exists (
    select 1
    from mqtt_client_configs existing
    where existing.customer_id = additional_customers.migrated_customer_id
);

update mqtt_client_configs
set customer_id = 'CUST_001'
where customer_id is null or trim(customer_id) = '';

with default_row as (
    select id
    from mqtt_client_configs
    where customer_id = 'CUST_001'
    order by id
    limit 1
)
update mqtt_client_configs
set customer_type = 0
where id in (select id from default_row);

alter table mqtt_client_configs
    alter column customer_id set not null;

alter table mqtt_client_configs
    drop constraint if exists chk_mqtt_client_configs_customer_type;

alter table mqtt_client_configs
    add constraint chk_mqtt_client_configs_customer_type check (customer_type in (0, 1));

drop index if exists uk_mqtt_client_configs_single_active;
drop index if exists uk_mqtt_client_configs_customer_id;
drop index if exists uk_mqtt_client_configs_single_default;

create unique index if not exists uk_mqtt_client_configs_customer_id
    on mqtt_client_configs(customer_id);

create unique index if not exists uk_mqtt_client_configs_single_default
    on mqtt_client_configs(customer_type)
    where customer_type = 0;

alter table mqtt_client_configs
    drop column if exists default_customer_id,
    drop column if exists customer_ids;
