alter table nms_switches add column last_poll_diagnostic varchar(1000);
alter table switch_traps add column port_check_diagnostic varchar(1000);
