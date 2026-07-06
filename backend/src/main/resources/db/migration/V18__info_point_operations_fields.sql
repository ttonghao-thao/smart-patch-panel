alter table info_points add column if not exists location varchar(255);
alter table info_points add column if not exists importance_level varchar(32) not null default 'NORMAL';
alter table info_points add column if not exists service_type varchar(32) not null default 'DATA';

create unique index if not exists uk_info_point_profiles_mac
    on info_point_profiles(lower(mac_address))
    where mac_address is not null and trim(mac_address) <> '';
