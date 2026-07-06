alter table app_user add column if not exists email varchar(255);
alter table app_user add column if not exists phone varchar(64);

alter table racks add column if not exists rack_side varchar(16) not null default 'CENTER';
alter table racks add column if not exists display_order integer not null default 0;

alter table devices add column if not exists serial_no varchar(128);
alter table devices add column if not exists asset_no varchar(128);

alter table device_model_ports add column if not exists row_no integer not null default 1;
alter table device_model_ports add column if not exists status varchar(32) not null default 'TEMPLATE';

create table if not exists notification_configs (
    id bigserial primary key,
    config_key varchar(128) not null unique,
    smtp_host varchar(255),
    smtp_port integer not null default 25,
    smtp_username varchar(255),
    smtp_password varchar(255),
    from_address varchar(255),
    enabled boolean not null default false,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table if not exists notification_events (
    id bigserial primary key,
    event_type varchar(64) not null,
    target_user_id bigint references app_user(id) on delete set null,
    target_email varchar(255),
    title varchar(255) not null,
    content varchar(2000),
    status varchar(32) not null default 'pending',
    error_message varchar(1000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table if not exists help_documents (
    id bigserial primary key,
    doc_key varchar(128) not null unique,
    title varchar(255) not null,
    content text,
    sort_order integer not null default 0,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

insert into notification_configs(config_key, enabled, remark)
values ('default-mail', false, '填写 SMTP 信息后可启用告警邮件推送')
on conflict (config_key) do nothing;

insert into help_documents(doc_key, title, content, sort_order)
values
('rack-visualization', '机柜可视化', '机柜页面支持真实前面板、端口坐标、端口状态、多机柜筛选和只显示有设备机柜。', 10),
('smart-jumper', '智能跳线闭环', '静态链路与动态跳线事件会自动对比，异常事件进入告警中心，并可联动端口高亮。', 20),
('qr-mobile', '二维码与扫码巡检', '信息点支持单点二维码，扫码后打开移动端详情，可继续进入扫码巡检。', 30),
('reports', '报表中心', '报表中心支持时间筛选、关键字筛选、图表、明细表和 XLSX 导出。', 40),
('notifications', '通知配置', '用户可维护邮箱，启用邮件配置后告警会写入通知事件并尝试发送邮件。', 50)
on conflict (doc_key) do nothing;
