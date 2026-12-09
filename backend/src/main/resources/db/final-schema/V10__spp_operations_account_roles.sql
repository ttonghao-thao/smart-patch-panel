alter table app_user
    drop constraint ck_app_user_role,
    add constraint ck_app_user_role check (role in ('SUPER_ADMIN', 'ADMIN', 'OPERATOR', 'VIEWER'));
