package com.cdagent.scope;

import com.cdagent.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 范围上下文签名：v1.&lt;base64url(payload)&gt;.&lt;base64url(hmacSha256)&gt;。
 */
@Component
public class ScopeContextSigner {

    public static final String KID = "s1-2026-12";

    private final byte[] key;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public ScopeContextSigner(AppProperties properties) {
        this(properties.scope().signingKey());
    }

    public ScopeContextSigner(String signingKey) {
        this.key = signingKey.getBytes(StandardCharsets.UTF_8);
    }

    public String sign(ScopeContext context) {
        byte[] payload = ScopeSnapshot.of(context).getBytes(StandardCharsets.UTF_8);
        return "v1." + base64Url(payload) + "." + base64Url(hmac(payload));
    }

    public ScopeContext verify(String token, UUID expectedTenantId) {
        if (token == null) {
            throw new ScopeTokenException("Missing token");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3 || !"v1".equals(parts[0])) {
            throw new ScopeTokenException("Malformed token");
        }

        byte[] payload;
        byte[] providedSignature;
        try {
            payload = Base64.getUrlDecoder().decode(parts[1]);
            providedSignature = Base64.getUrlDecoder().decode(parts[2]);
        } catch (IllegalArgumentException e) {
            throw new ScopeTokenException("Malformed token encoding", e);
        }
        if (!MessageDigest.isEqual(hmac(payload), providedSignature)) {
            throw new ScopeTokenException("Signature mismatch");
        }

        JsonNode node;
        try {
            node = objectMapper.readTree(payload);
        } catch (Exception e) {
            throw new ScopeTokenException("Malformed payload", e);
        }
        if (!KID.equals(node.path("kid").asText())) {
            throw new ScopeTokenException("Unknown kid");
        }
        long expiresAt = node.path("expiresAt").asLong();
        if (Instant.now().getEpochSecond() > expiresAt) {
            throw new ScopeTokenException("Token expired");
        }
        UUID tenantId = UUID.fromString(node.path("tenantId").asText());
        if (!tenantId.equals(expectedTenantId)) {
            throw new ScopeTokenException("Tenant mismatch");
        }

        List<String> stores = new ArrayList<>();
        node.path("stores").forEach(item -> stores.add(item.asText()));
        List<String> categories = new ArrayList<>();
        node.path("categories").forEach(item -> categories.add(item.asText()));
        Map<String, String> attributes = new LinkedHashMap<>();
        node.path("attributes").fields().forEachRemaining(entry -> attributes.put(entry.getKey(), entry.getValue().asText()));

        return new ScopeContext(
            tenantId,
            UUID.fromString(node.path("userId").asText()),
            stores,
            categories,
            attributes,
            Instant.ofEpochSecond(node.path("issuedAt").asLong()),
            Instant.ofEpochSecond(expiresAt),
            KID);
    }

    private byte[] hmac(byte[] payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(payload);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot compute HMAC", e);
        }
    }

    private static String base64Url(byte[] value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }
}
