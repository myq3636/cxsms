package com.liugh.controller;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.zip.GZIPInputStream;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.liugh.annotation.Pass;
import com.liugh.service.IGatewayMetricsIngestService;
import com.liugh.service.gwmetrics.GatewayMetricsSettings;

/**
 * POST /api/v1/gw/metrics/ingest: the batches of gw-metrics-agent (gateway repository tools/gw-metrics-agent; Portal
 * docs/designs/2026-11-25-gateway-metrics-chart-design.md Decisions 4). No login token (@Pass): the agent signs the
 * gzipped body, X-Signature = HMAC-SHA256(the secret of X-Agent-Host in gw.metrics.agents, body) in hex. The agent
 * reads only the status: 200 taken (positions move on), 401 bad host or signature (retried in a minute), 413 too large
 * (halved), 503 off (backs off), anything else retried with back-off.
 */
@RestController
@RequestMapping("/gw/metrics")
public class GatewayMetricsIngestController {
    private static final Logger log = LoggerFactory.getLogger(GatewayMetricsIngestController.class);
    private static final int LOCK_RETRIES = 2;

    @Autowired
    private IGatewayMetricsIngestService ingestService;
    @Autowired
    private GatewayMetricsSettings settings;

    @PostMapping("/ingest")
    @Pass
    public void ingest(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        if (!settings.isIngestEnabled()) {
            reply(resp, 503, "{\"error\":\"ingest disabled (gw.metrics.ingest.enabled)\"}");
            return;
        }
        String host = req.getHeader("X-Agent-Host");
        byte[] secret = settings.secretOf(host);
        if (secret == null) {
            log.warn("gw metrics: host {} not in gw.metrics.agents ({})", host, req.getRemoteAddr());
            reply(resp, 401, "{\"error\":\"unknown host\"}");
            return;
        }
        long max = settings.getMaxBodyBytes();
        byte[] body = readAtMost(req.getInputStream(), max);
        if (body == null) {
            reply(resp, 413, "{\"error\":\"body over " + max + " bytes\"}");
            return;
        }
        if (!signatureMatches(secret, body, req.getHeader("X-Signature"))) {
            log.warn("gw metrics: bad signature from host {} ({})", host, req.getRemoteAddr());
            reply(resp, 401, "{\"error\":\"bad signature\"}");
            return;
        }
        byte[] json = "gzip".equalsIgnoreCase(req.getHeader("Content-Encoding")) ? gunzipAtMost(body, max) : body;
        if (json == null) {
            reply(resp, 413, "{\"error\":\"body over " + max + " bytes after gunzip\"}");
            return;
        }
        JSONObject batch;
        try {
            batch = JSON.parseObject(new String(json, StandardCharsets.UTF_8));
        } catch (Exception e) {
            reply(resp, 400, "{\"error\":\"not JSON\"}");
            return;
        }
        if (batch == null) {
            reply(resp, 400, "{\"error\":\"empty\"}");
            return;
        }
        for (int attempt = 0; ; attempt++) {
            try {
                IGatewayMetricsIngestService.IngestResult r = ingestService.recordBatch(host, batch);
                reply(resp, 200, r.toJson());
                return;
            } catch (ConcurrencyFailureException e) {
                // a deadlock or lock wait with another agent's batch on the same rows: the transaction was rolled back
                if (attempt >= LOCK_RETRIES) {
                    log.warn("gw metrics: batch {} of {} not written after {} lock retries: {}", req.getHeader("X-Batch-Id"),
                            host, LOCK_RETRIES, e.toString());
                    reply(resp, 503, "{\"error\":\"busy\"}");
                    return;
                }
            } catch (RuntimeException e) {
                log.error("gw metrics: batch " + req.getHeader("X-Batch-Id") + " of " + host + " failed", e);
                reply(resp, 500, "{\"error\":\"ingest failed\"}");
                return;
            }
        }
    }

    static boolean signatureMatches(byte[] secret, byte[] body, String signature) {
        if (signature == null) {
            return false;
        }
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(secret, "HmacSHA256"));
            byte[] expect = toHex(m.doFinal(body)).getBytes(StandardCharsets.US_ASCII);
            return MessageDigest.isEqual(expect, signature.trim().toLowerCase().getBytes(StandardCharsets.US_ASCII));
        } catch (Exception e) {
            return false;
        }
    }

    static String toHex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) {
            s.append(Character.forDigit((x >> 4) & 0xf, 16)).append(Character.forDigit(x & 0xf, 16));
        }
        return s.toString();
    }

    /** the stream's bytes, null when there are more than max */
    static byte[] readAtMost(InputStream in, long max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(65536);
        byte[] buf = new byte[65536];
        long total = 0;
        for (int n; (n = in.read(buf)) > 0;) {
            total += n;
            if (total > max) {
                return null;
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    static byte[] gunzipAtMost(byte[] gz, long max) throws IOException {
        try (InputStream in = new GZIPInputStream(new java.io.ByteArrayInputStream(gz))) {
            return readAtMost(in, max);
        }
    }

    private static void reply(HttpServletResponse resp, int status, String json) throws IOException {
        resp.setStatus(status);
        resp.setContentType("application/json;charset=UTF-8");
        resp.getOutputStream().write(json.getBytes(StandardCharsets.UTF_8));
    }
}
