insert into nms_customers(customer_code, customer_name, status, remark)
values ('CUST_001', '默认客户', 'ACTIVE', '系统默认 NMS 客户')
on conflict (customer_code) do nothing;

update dtu_controllers
set customer_id = 'CUST_001'
where customer_id is null or trim(customer_id) = '';

alter table dtu_controllers
    alter column customer_id set default 'CUST_001',
    alter column customer_id set not null;

alter table dtu_controllers
    drop constraint if exists dtu_controllers_code_key;

create unique index if not exists uk_dtu_controllers_customer_code
    on dtu_controllers(customer_id, code);

with ranked_configs as (
    select id,
           row_number() over (order by updated_at desc, id desc) as row_no
    from mqtt_client_configs
    where enabled = true and status = 'ACTIVE'
)
update mqtt_client_configs cfg
set enabled = false,
    status = 'INACTIVE',
    updated_at = now()
from ranked_configs ranked
where cfg.id = ranked.id
  and ranked.row_no > 1;

create unique index if not exists uk_mqtt_client_configs_single_active
    on mqtt_client_configs((enabled))
    where enabled = true and status = 'ACTIVE';
