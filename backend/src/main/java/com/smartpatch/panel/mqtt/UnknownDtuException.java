package com.smartpatch.panel.mqtt;

public class UnknownDtuException extends MqttProtocolException {

    private final String customerId;
    private final String dtuId;

    public UnknownDtuException(String customerId, String dtuId) {
        super("MQTT DTU is not registered: customer_id=" + customerId + ", dtu_id=" + dtuId);
        this.customerId = customerId;
        this.dtuId = dtuId;
    }

    public String customerId() {
        return customerId;
    }

    public String dtuId() {
        return dtuId;
    }
}
