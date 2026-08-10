alter table dtu_controllers
    add column if not exists default_panel_model_id bigint references device_models(id) on delete set null;

create index if not exists idx_dtu_controllers_default_panel_model
    on dtu_controllers(default_panel_model_id)
    where default_panel_model_id is not null;
