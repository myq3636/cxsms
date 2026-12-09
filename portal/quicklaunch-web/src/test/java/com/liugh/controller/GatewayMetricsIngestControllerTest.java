package com.liugh.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.Test;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import com.alibaba.fastjson.JSONObject;
import com.liugh.service.IGatewayMetricsIngestService;
import com.liugh.service.gwmetrics.GatewayMetricsSettings;

/** the ingest endpoint as gw-metrics-agent calls it: host, signature of the gzipped body, limits, retries on locks */
public class GatewayMetricsIngestControllerTest {
    static final String BODY = "{\"host\":\"gw1\",\"windows\":[{\"module\":\"m\",\"node\":\"0\",\"ts\":1,\"window\":30}]}";

    static byte[] gzip(String s) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(s.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    /** as the agent: PortalClient.hmac, lower-case hex */
    static String sign(String secret, byte[] body) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return GatewayMetricsIngestController.toHex(m.doFinal(body));
    }

    final AtomicInteger calls = new AtomicInteger();
    volatile RuntimeException failFirst;

    GatewayMetricsIngestController controller(boolean enabled, int maxMb) {
        GatewayMetricsIngestController c = new GatewayMetricsIngestController();
        ReflectionTestUtils.setField(c, "settings", new GatewayMetricsSettings(enabled, "gw1:s3cret, gw2:other", "default", maxMb));
        ReflectionTestUtils.setField(c, "ingestService", new IGatewayMetricsIngestService() {
            @Override
            public IngestResult recordBatch(String host, JSONObject batch) {
                if (calls.incrementAndGet() == 1 && failFirst != null) {
                    throw failFirst;
                }
                return new IngestResult(batch.getJSONArray("windows").size(), 0, 0);
            }
        });
        return c;
    }

    MockHttpServletResponse post(GatewayMetricsIngestController c, String host, byte[] body, String signature) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/gw/metrics/ingest");
        req.addHeader("X-Agent-Host", host);
        req.addHeader("Content-Encoding", "gzip");
        req.addHeader("X-Batch-Id", "7");
        if (signature != null) {
            req.addHeader("X-Signature", signature);
        }
        req.setContent(body);
        MockHttpServletResponse resp = new MockHttpServletResponse();
        c.ingest(req, resp);
        return resp;
    }

    @Test
    public void signedBatchIsTaken() throws Exception {
        byte[] body = gzip(BODY);
        MockHttpServletResponse r = post(controller(true, 64), "gw1", body, sign("s3cret", body));
        assertEquals(200, r.getStatus());
        assertEquals("{\"accepted\":1,\"duplicated\":0}", r.getContentAsString());
    }

    @Test
    public void unknownHostOrBadSignatureIs401() throws Exception {
        byte[] body = gzip(BODY);
        assertEquals(401, post(controller(true, 64), "gw9", body, sign("s3cret", body)).getStatus());
        assertEquals("the other host's secret", 401, post(controller(true, 64), "gw1", body, sign("other", body)).getStatus());
        assertEquals(401, post(controller(true, 64), "gw1", body, null).getStatus());
        byte[] tampered = body.clone();
        tampered[tampered.length - 1] ^= 1;
        assertEquals(401, post(controller(true, 64), "gw1", tampered, sign("s3cret", body)).getStatus());
        assertEquals(0, calls.get());
    }

    @Test
    public void disabledIs503() throws Exception {
        byte[] body = gzip(BODY);
        assertEquals(503, post(controller(false, 64), "gw1", body, sign("s3cret", body)).getStatus());
    }

    @Test
    public void overTheLimitIs413() throws Exception {
        StringBuilder big = new StringBuilder("{\"windows\":[],\"pad\":\"");
        for (int i = 0; i < 1_200_000; i++) {
            big.append('x');
        }
        byte[] body = gzip(big.append("\"}").toString());
        assertTrue("compresses well", body.length < 1024 * 1024);
        assertEquals("over 1 MB after gunzip", 413, post(controller(true, 1), "gw1", body, sign("s3cret", body)).getStatus());
    }

    @Test
    public void aLockConflictIsRetried() throws Exception {
        failFirst = new DeadlockLoserDataAccessException("deadlock", null);
        byte[] body = gzip(BODY);
        assertEquals(200, post(controller(true, 64), "gw1", body, sign("s3cret", body)).getStatus());
        assertEquals(2, calls.get());
    }

    @Test
    public void signatureIsCheckedOnTheGzippedBytes() throws Exception {
        byte[] body = gzip(BODY);
        assertTrue(GatewayMetricsIngestController.signatureMatches("k".getBytes(StandardCharsets.UTF_8), body, sign("k", body)));
        assertTrue("upper-case hex too", GatewayMetricsIngestController.signatureMatches("k".getBytes(StandardCharsets.UTF_8), body,
                sign("k", body).toUpperCase()));
        assertFalse(GatewayMetricsIngestController.signatureMatches("k".getBytes(StandardCharsets.UTF_8), BODY.getBytes(StandardCharsets.UTF_8),
                sign("k", body)));
    }
}
