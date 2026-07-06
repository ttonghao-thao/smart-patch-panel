alter table mqtt_client_configs
    add column if not exists customer_ids text;

update mqtt_client_configs
set customer_ids = default_customer_id
where customer_ids is null or trim(customer_ids) = '';
