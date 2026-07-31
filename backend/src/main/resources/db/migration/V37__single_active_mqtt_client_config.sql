with ranked_active as (
    select id,
           row_number() over (
               order by customer_type asc, updated_at desc, id desc
           ) as row_no
    from mqtt_client_configs
    where enabled = true
)
update mqtt_client_configs config
set enabled = false,
    status = 'INACTIVE',
    updated_at = now()
from ranked_active ranked
where config.id = ranked.id
  and ranked.row_no > 1;

update mqtt_client_configs
set status = case when enabled then 'ACTIVE' else 'INACTIVE' end
where status <> case when enabled then 'ACTIVE' else 'INACTIVE' end;

drop index if exists uk_mqtt_client_configs_single_active;

create unique index uk_mqtt_client_configs_single_active
    on mqtt_client_configs((enabled))
    where enabled = true;
