-- MQTT 客户端配置：同一 client_id 可配置多个 broker_uri
-- 1) client_id 全局唯一 → (client_id, broker_uri) 联合唯一
--    （client_id 在本系统全局只有一个值，由 APP_MQTT_CLIENT_ID 提供；同一客户端身份可接入多个不同 Broker）
-- 2) 解除 customer_id 全局唯一：允许多个 broker 配置不绑定租户或绑定同一租户的不同 broker

drop index if exists uk_mqtt_client_configs_client_id_ci;

create unique index if not exists uk_mqtt_client_configs_client_id_broker
    on mqtt_client_configs (lower(client_id), broker_uri);

drop index if exists uk_mqtt_client_configs_customer_id;
