update mqtt_client_configs
set customer_id = null
where customer_id is not null
  and trim(customer_id) = '';

alter table mqtt_client_configs
    alter column customer_id drop not null;
