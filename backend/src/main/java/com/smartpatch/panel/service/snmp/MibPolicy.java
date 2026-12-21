package com.smartpatch.panel.service.snmp;

import java.util.*;

public record MibPolicy(String scope, Map<Integer,Integer> gateway, Set<Integer> contexts) {
    public static final MibPolicy DEFAULT=new MibPolicy("",Map.of(),Set.of());

    public static MibPolicy parse(Object raw) {
        if (raw==null) return DEFAULT;
        try { return new com.fasterxml.jackson.databind.ObjectMapper().readValue(raw.toString(),MibPolicy.class); }
        catch (java.io.IOException invalid) {
            throw new NmsSnmpSwitchCollector.CollectionException("请检查网络域及网关 VLAN 配置");
        }
    }

    public MibPolicy {
        scope=scope==null?"":scope.trim();
        gateway=gateway==null?Map.of():Collections.unmodifiableMap(new TreeMap<>(gateway));
        contexts=contexts==null?Set.of():Collections.unmodifiableSet(new TreeSet<>(contexts));
        if (!scope.matches("[A-Za-z0-9_./-]{0,80}") || gateway.size()>128 || contexts.size()>32
            || !gateway.isEmpty() && scope.isEmpty() || gateway.keySet().stream().anyMatch(i->i<=0)
            || java.util.stream.Stream.concat(gateway.values().stream(),contexts.stream())
                .anyMatch(i->i==null || i<1 || i>4094)) throw new IllegalArgumentException("网络域或 VLAN 映射无效");
    }
}
