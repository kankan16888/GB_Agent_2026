package com.cdagent.audit;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class AuditChainVerifier {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AuditRepository auditRepository;

    public AuditChainVerifier(AuditRepository auditRepository) {
        this.auditRepository = auditRepository;
    }

    public VerifyResult verify(UUID tenantId) {
        return verifyEvents(auditRepository.listEvents(tenantId));
    }

    public VerifyResult verifyEvents(List<AuditEvent> events) {
        String expectedPrev = AuditChain.GENESIS;
        long checked = 0;
        for (AuditEvent event : events) {
            checked++;
            String payload = AuditEvent.canonicalPayload(
                event.tenantId(), event.userId(), event.action(), event.objectType(), event.objectId(),
                event.result(), event.ip(), event.userAgent(), event.traceId(), parseDetail(event.detailJson()),
                event.occurredAt());

            boolean hashMatches = AuditChain.sha256Hex(payload).equals(event.payloadHash());
            boolean linkMatches = expectedPrev.equals(event.prevHash());
            boolean chainMatches = AuditChain.next(event.prevHash(), payload).equals(event.chainHash());
            if (!hashMatches || !linkMatches || !chainMatches) {
                return new VerifyResult(false, checked, event.auditId());
            }
            expectedPrev = event.chainHash();
        }
        return new VerifyResult(true, checked, null);
    }

    private static Map<String, Object> parseDetail(String detailJson) {
        if (detailJson == null || detailJson.isBlank()) {
            return Map.of();
        }
        try {
            return MAPPER.readValue(detailJson, new TypeReference<>() {
            });
        } catch (Exception e) {
            throw new IllegalStateException("Cannot parse audit detail", e);
        }
    }

    public record VerifyResult(boolean valid, long checked, Long firstBrokenAuditId) {
    }
}
