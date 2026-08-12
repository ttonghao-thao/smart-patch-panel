alter table device_models
    add column configuration_status varchar(16) not null default 'DRAFT',
    add column version integer not null default 0,
    add column configured_at timestamp;

alter table device_models
    add constraint ck_device_models_configuration_status
        check (configuration_status in ('DRAFT', 'READY')),
    add constraint ck_device_models_version_non_negative
        check (version >= 0);

update device_models model
set configuration_status = case
        when nullif(btrim(model.panel_image_url), '') is not null
             and model.port_count > 0
             and (
                 select count(*)
                 from device_model_ports model_port
                 where model_port.model_id = model.id
                   and model_port.visual_role = 'PORT'
             ) = model.port_count
            then 'READY'
        else 'DRAFT'
    end,
    configured_at = case
        when nullif(btrim(model.panel_image_url), '') is not null
             and model.port_count > 0
             and (
                 select count(*)
                 from device_model_ports model_port
                 where model_port.model_id = model.id
                   and model_port.visual_role = 'PORT'
             ) = model.port_count
            then now()
        else null
    end;

create index idx_device_models_configuration_status
    on device_models(configuration_status, device_category, brand_id);

comment on column device_models.configuration_status is
    'DRAFT models remain editable in model management; only READY models may be assigned to device assets.';
comment on column device_models.version is
    'Optimistic-lock version for atomic model metadata and model-port configuration saves.';
