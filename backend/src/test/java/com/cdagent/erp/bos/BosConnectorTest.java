package com.cdagent.erp.bos;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bos 连接器契约测试：只连本地 WireMock，不访问真实网络。
 */
class BosConnectorTest {

    private static final String APPKEY = "demo-appkey";
    private static final String SECRET = "unit-test-app-secret-0123456789";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private WireMockServer server;

    @BeforeEach
    void startServer() {
        server = new WireMockServer(options().dynamicPort());
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    @Test
    void fetchesAllPagesByRange() throws Exception {
        stubPage(0, pageJson(230, 0, 100));
        stubPage(100, pageJson(230, 100, 200));
        stubPage(200, pageJson(230, 200, 230));

        BosConnector.BosPageResult result = connector(60).query(query());

        assertEquals(230, result.rows().size());
        assertEquals(230, result.totalRows());
        assertEquals(3, result.pages());
        assertEquals("row-0", result.rows().get(0).get("name"));
        assertEquals("row-229", result.rows().get(229).get("name"));
    }

    @Test
    void doesNotRetryOnHttpUnauthorized() {
        server.stubFor(post(urlPathEqualTo("/")).willReturn(aResponse().withStatus(401)));

        assertThrows(BosConnector.BosAuthException.class, () -> connector(60).query(query()));
        server.verify(1, postRequestedFor(urlPathEqualTo("/")));
    }

    @Test
    void doesNotRetryOnInvalidSignatureStatus() {
        server.stubFor(post(urlPathEqualTo("/")).willReturn(aResponse()
            .withStatus(200)
            .withHeader("Content-Type", "application/json")
            .withHeader("sip_status", "1001")
            .withBody("[]")));

        RuntimeException error = assertThrows(BosConnector.BosAuthException.class,
            () -> connector(60).query(query()));

        assertFalse(error.getMessage().contains(SECRET));
        server.verify(1, postRequestedFor(urlPathEqualTo("/")));
    }

    @Test
    void retriesServerErrorLimitedTimes() {
        server.stubFor(post(urlPathEqualTo("/")).willReturn(aResponse().withStatus(500)));

        assertThrows(BosConnector.BosProtocolException.class, () -> connector(60).query(query()));
        server.verify(3, postRequestedFor(urlPathEqualTo("/")));
    }

    @Test
    void retriesTimeoutLimitedTimes() {
        server.stubFor(post(urlPathEqualTo("/")).willReturn(aResponse()
            .withStatus(200)
            .withFixedDelay(500)
            .withHeader("Content-Type", "application/json")
            .withHeader("sip_status", "9999")
            .withBody("[]")));

        BosConnector connector = new BosConnector(server.baseUrl(), APPKEY, SECRET, "v08", 100,
            Duration.ofMillis(100), 60, List.of("localhost"));

        assertThrows(BosConnector.BosTimeoutException.class, () -> connector.query(query()));
        server.verify(3, postRequestedFor(urlPathEqualTo("/")));
    }

    @Test
    void rejectsResponseWithoutRowsAndKeepsSecretOutOfMessage() {
        server.stubFor(post(urlPathEqualTo("/")).willReturn(aResponse()
            .withStatus(200)
            .withHeader("Content-Type", "application/json")
            .withHeader("sip_status", "9999")
            .withBody("[{\"id\":\"1\",\"code\":0,\"message\":\"完成\",\"count\":1}]")));

        RuntimeException error = assertThrows(BosConnector.BosProtocolException.class,
            () -> connector(60).query(query()));

        assertFalse(error.getMessage().contains(SECRET));
        assertFalse(error.getMessage().contains("sip_sign"));
    }

    @Test
    void rejectsHostOutsideWhitelistWithoutSendingRequest() {
        BosConnector connector = new BosConnector(server.baseUrl(), APPKEY, SECRET, "v08", 100,
            Duration.ofSeconds(2), 60, List.of("erp.example.com"));

        assertThrows(BosConnector.BosProtocolException.class, () -> connector.query(query()));
        server.verify(0, postRequestedFor(urlPathEqualTo("/")));
    }

    @Test
    void enforcesRateLimitLocally() throws Exception {
        stubPage(0, pageJson(1, 0, 1));
        BosConnector connector = connector(2);

        connector.query(query());
        connector.query(query());

        assertThrows(BosConnector.BosRateLimitedException.class, () -> connector.query(query()));
        server.verify(2, postRequestedFor(urlPathEqualTo("/")));
    }

    @Test
    void supportsV2Envelope() throws Exception {
        server.stubFor(post(urlPathEqualTo("/"))
            .withRequestBody(matchingJsonPath("$[0].command", equalTo("Query")))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withHeader("sip_status", "9999")
                .withBody(pageJson(1, 0, 1))));

        BosConnector connector = new BosConnector(server.baseUrl(), APPKEY, SECRET, "v2", 100,
            Duration.ofSeconds(2), 60, List.of("localhost"));

        assertEquals(1, connector.query(query()).rows().size());
    }

    @Test
    void pingReturnsLatencyAndOkFlag() throws Exception {
        server.stubFor(post(urlPathEqualTo("/"))
            .withRequestBody(containing("\"start\":0"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withHeader("sip_status", "9999")
                .withBody(pageJson(1, 0, 1))));

        BosConnector.BosPing ping = connector(60).ping();

        assertTrue(ping.ok());
        assertTrue(ping.latencyMs() >= 0);
    }

    @Test
    void queryPageReadsSinglePageWithOffset() throws Exception {
        stubPage(100, pageJson(230, 100, 200));

        BosConnector.BosPageResult page = connector(60).queryPage(query(), 100, 100);

        assertEquals(100, page.rows().size());
        assertEquals(230, page.totalRows());
        assertEquals(1, page.pages());
        assertEquals("row-100", page.rows().get(0).get("name"));
    }

    @Test
    void countRequestsSingleRowAndReturnsTotal() throws Exception {
        server.stubFor(post(urlPathEqualTo("/"))
            .withRequestBody(containing("\"range\":1"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withHeader("sip_status", "9999")
                .withBody(pageJson(230, 0, 1))));

        assertEquals(230, connector(60).count(query()));
        server.verify(1, postRequestedFor(urlPathEqualTo("/")));
    }

    private BosConnector connector(int rateLimitPerMinute) {
        return new BosConnector(server.baseUrl(), APPKEY, SECRET, "v08", 100,
            Duration.ofSeconds(2), rateLimitPerMinute, List.of("localhost"));
    }

    private static BosConnector.BosQuery query() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("table", "零售明细");
        params.put("columns", List.of("id", "name"));
        return new BosConnector.BosQuery(params);
    }

    private void stubPage(int start, String body) {
        server.stubFor(post(urlPathEqualTo("/"))
            .withRequestBody(containing("\"start\":" + start))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withHeader("sip_status", "9999")
                .withBody(body)));
    }

    private static String pageJson(int totalCount, int fromInclusive, int toExclusive) throws Exception {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = fromInclusive; i < toExclusive; i++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", i);
            row.put("name", "row-" + i);
            rows.add(row);
        }
        Map<String, Object> transaction = new LinkedHashMap<>();
        transaction.put("id", "1");
        transaction.put("code", 0);
        transaction.put("message", "完成");
        transaction.put("count", totalCount);
        transaction.put("rows", rows);
        return MAPPER.writeValueAsString(List.of(transaction));
    }
}
