// spike/src/test/java/com/cdagent/spike/security/AuditChainTest.java
package com.cdagent.spike.security;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AuditChainTest {

    @Test
    void detectsTamperedEntry() {
        var chain = new AuditChain();
        var e1 = chain.append("{\"action\":\"login\",\"user\":\"u1\"}");
        var e2 = chain.append("{\"action\":\"query\",\"rows\":10}");
        assertTrue(AuditChain.verify(List.of(e1, e2)));

        var tampered = new AuditChain.Entry(e2.prevHash(), "{\"action\":\"query\",\"rows\":99}", e2.hash());
        assertFalse(AuditChain.verify(List.of(e1, tampered)));
    }
}
