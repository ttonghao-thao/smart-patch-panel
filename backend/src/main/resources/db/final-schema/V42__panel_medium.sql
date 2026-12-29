alter table device_models add column panel_medium varchar(8);
update device_models set panel_medium = 'COPPER'
where device_category in ('ELECTRONIC_PATCH_PANEL', 'PASSIVE_PATCH_PANEL');

alter table device_models add constraint ck_panel_medium check (
    case when device_category in ('ELECTRONIC_PATCH_PANEL', 'PASSIVE_PATCH_PANEL')
        then panel_medium is not null and panel_medium in ('COPPER', 'FIBER')
        else panel_medium is null end
);

-- Older writers omit the medium. Preserve their copper semantics.
create function spp_panel_medium() returns trigger language plpgsql as $$
begin
    if new.device_category in ('ELECTRONIC_PATCH_PANEL', 'PASSIVE_PATCH_PANEL') then
        new.panel_medium := coalesce(new.panel_medium, 'COPPER');
    end if;
    if tg_op = 'UPDATE' and (old.panel_medium is distinct from new.panel_medium
        or old.device_category is distinct from new.device_category)
        and (old.panel_medium is not null or new.panel_medium is not null)
        and (exists(select from devices where model_id = old.id)
            or exists(select from dtu_controllers where default_panel_model_id = old.id)
            or exists(select from nms_patch_panels where model_id = old.id)) then
        raise exception '使用中的配线架型号不能修改类型或介质' using errcode = '23514';
    end if;
    return new;
end;
$$;
create trigger spp_panel_medium before insert or update of device_category, panel_medium on device_models
    for each row execute function spp_panel_medium();

-- Fiber is catalog-only until optical links and reader channels are supported.
create function spp_check_panel_binding() returns trigger language plpgsql as $$
declare
    target bigint;
    medium varchar;
begin
    if tg_table_name = 'dtu_controllers' then
        target := new.default_panel_model_id;
    else
        target := new.model_id;
    end if;
    if target is not null then
        select panel_medium into medium from device_models where id = target for share;
        if medium = 'FIBER' then
            raise exception '光纤配线架暂仅支持型号配置' using errcode = '23514';
        end if;
    end if;
    return new;
end;
$$;
create trigger spp_device_panel_binding before insert or update of model_id on devices
    for each row execute function spp_check_panel_binding();
create trigger spp_dtu_panel_binding before insert or update of default_panel_model_id on dtu_controllers
    for each row execute function spp_check_panel_binding();
create trigger spp_nms_panel_binding before insert or update of model_id on nms_patch_panels
    for each row execute function spp_check_panel_binding();
