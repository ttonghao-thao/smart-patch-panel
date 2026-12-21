package com.smartpatch.panel.service;

import com.smartpatch.panel.service.snmp.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/** Called inside the source's revision-checked sample transaction. */
public final class MibEvidence {
    private MibEvidence() {}

    public static void save(JdbcTemplate jdbc,Long customer,Long sw,Long access,MibPolicy policy,List<MibTables.Neighbor> rows) {
        if (rows.isEmpty()) return;
        jdbc.batchUpdate("""
            insert into mib_neighbors(customer_id,switch_id,access_id,network_scope,vlan_id,if_index,ip,mac,
                kind,state,agent_ticks,origin) values(?,?,?,?,?,?,?::inet,?,?,?,?,?)
            """,rows,500,(ps,n)->{
                ps.setObject(1,customer);
                ps.setObject(2,sw);
                ps.setObject(3,access);
                ps.setString(4,policy.scope());
                ps.setObject(5,policy.gateway().get(n.ifIndex()));
                ps.setInt(6,n.ifIndex());
                ps.setString(7,n.ip());
                ps.setString(8,n.mac());
                ps.setObject(9,n.kind());
                ps.setObject(10,n.state());
                ps.setObject(11,n.ticks());
                ps.setString(12,n.origin());
            });
    }
}
