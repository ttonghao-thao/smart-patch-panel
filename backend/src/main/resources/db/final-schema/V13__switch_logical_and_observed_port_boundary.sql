-- Keep configured device ports independent from SNMP-observed interfaces.

alter table nms_switch_ports
    add column if_type integer,
    add column physical_interface boolean not null default false,
    add column medium_type varchar(16) not null default 'UNKNOWN';

alter table nms_switch_ports
    add constraint ck_nms_switch_ports_medium_type
        check (medium_type in ('COPPER', 'FIBER', 'UNKNOWN'));

alter table nms_mac_policies
    add column device_port_id bigint references ports(id) on delete cascade;

-- An observed interface may disappear or be recreated after an SNMP model
-- change. Deleting it must not delete the policy anchored to a stable port.
alter table nms_mac_policies
    drop constraint nms_mac_policies_switch_port_id_fkey,
    add constraint nms_mac_policies_switch_port_id_fkey
        foreign key (switch_port_id) references nms_switch_ports(id) on delete set null;

update nms_mac_policies policy
set device_port_id = observed.device_port_id
from nms_switch_ports observed
where observed.id = policy.switch_port_id
  and observed.device_port_id is not null
  and observed.binding_method is distinct from 'IF_INDEX_EXACT'
  and policy.device_port_id is null;

update nms_mac_policies policy
set status = 'INACTIVE',
    remark = concat_ws('；', nullif(policy.remark, ''), '历史 ifIndex 端口关系不可靠，请重新选择配置端口'),
    updated_at = now()
from nms_switch_ports observed
where observed.id = policy.switch_port_id
  and observed.binding_method = 'IF_INDEX_EXACT'
  and policy.device_port_id is null;

-- Historical IF_INDEX_EXACT bindings assumed that ifIndex was the front-panel
-- port number. That is not guaranteed and must not participate in topology
-- evidence until a unique physical-interface binding is rebuilt. Policies
-- based only on that historical assumption are kept for audit but disabled;
-- they must be rebound explicitly to a configured device port.
update nms_switch_ports
set device_port_id = null,
    binding_method = null,
    medium_type = 'UNKNOWN'
where binding_method = 'IF_INDEX_EXACT';

create index idx_nms_mac_policies_device_port
    on nms_mac_policies(device_port_id);
