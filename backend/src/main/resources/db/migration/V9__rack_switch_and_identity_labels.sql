alter table devices add column if not exists device_alias varchar(128);
alter table devices add column if not exists snmp_version varchar(32);
alter table devices add column if not exists snmp_community varchar(128);
