alter table dtu_controllers
    add column if not exists location varchar(255);

create index if not exists idx_dtu_controllers_customer_code
    on dtu_controllers(customer_id, code);
