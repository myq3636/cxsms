package com.king.tools.metricsagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** the machine's own window: names, /proc/meminfo, the disks, Redis INFO memory with and without AUTH */
class HostSamplerTest {
    @TempDir
    Path root;
    final ObjectMapper om = new ObjectMapper();

    /** answers AUTH (password "pw") and INFO memory, records the commands; one connection after another */
    static final class FakeRedis implements AutoCloseable {
        final ServerSocket ss = new ServerSocket(0);
        final List<String> commands = new ArrayList<>();
        final Thread t;

        FakeRedis() throws Exception {
            t = new Thread(() -> {
                while (!ss.isClosed()) {
                    try (Socket s = ss.accept()) {
                        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                        OutputStream out = s.getOutputStream();
                        String l;
                        while ((l = in.readLine()) != null) {
                            int n = Integer.parseInt(l.substring(1));
                            List<String> args = new ArrayList<>();
                            for (int i = 0; i < n; i++) {
                                in.readLine();
                                args.add(in.readLine());
                            }
                            synchronized (commands) {
                                commands.add(String.join(" ", args));
                            }
                            if (args.get(0).equals("AUTH")) {
                                out.write((args.get(1).equals("pw") ? "+OK\r\n" : "-WRONGPASS invalid password\r\n").getBytes());
                            } else {
                                String body = "# Memory\r\nused_memory:3145728\r\nused_memory_human:3.00M\r\nmaxmemory:1073741824\r\n";
                                out.write(("$" + body.length() + "\r\n" + body + "\r\n").getBytes());
                            }
                            out.flush();
                        }
                    } catch (Exception e) {
                        // closed
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }

        int port() {
            return ss.getLocalPort();
        }

        @Override
        public void close() throws Exception {
            ss.close();
        }
    }

    static AgentProperties.HostStats props(String disks, String redis, String passwordFile) {
        AgentProperties.HostStats p = new AgentProperties.HostStats();
        p.setDisks(disks);
        p.setGatewayConfig(passwordFile);
        p.getRedis().setInstances(redis);
        p.getRedis().setPasswordProperties(passwordFile);
        return p;
    }

    @Test
    void namesOfDisksAndRedisInstances() {
        assertThat(HostSampler.diskKey("/")).isEqualTo("root");
        assertThat(HostSampler.diskKey("/mnt")).isEqualTo("mnt");
        assertThat(HostSampler.diskKey("/usr/local/a2p/log/")).isEqualTo("usr_local_a2p_log");
        List<HostSampler.Redis> rs = HostSampler.instances(" 172.19.4.38:8386 , report=172.19.4.38:8388,");
        assertThat(rs).containsExactly(new HostSampler.Redis("8386", "172.19.4.38", 8386),
                new HostSampler.Redis("report", "172.19.4.38", 8388));
        assertThat(HostSampler.instances("")).isEmpty();
        assertThatThrownBy(() -> HostSampler.instances("8386")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void memoryIsTotalLessAvailable() throws Exception {
        Path m = root.resolve("meminfo");
        Files.writeString(m, "MemTotal:       16000000 kB\nMemFree:          500000 kB\nMemAvailable:    4000000 kB\n");
        assertThat(HostSampler.memUsedPct(m)).isEqualTo(75.0);
        assertThat(HostSampler.memUsedPct(root.resolve("none"))).isNull();
    }

    @Test
    void theWindowIsAModuleHostOfThisAgent() throws Exception {
        try (FakeRedis redis = new FakeRedis()) {
            Path pw = root.resolve("GmmsConfig.properties");
            Files.writeString(pw, "Redis_password=pw\nother=1\nMetrics.Alert.StreamLagMs=2000\nMetrics.Alert.VendorRttMs=0\n"
                    + "Metrics.Alert.ConsumerFailRatio=0.05\nMetrics.Alert.DbPoolWaiting=x\n");
            HostSampler s = new HostSampler(props(root.toString() + ",/no/such/dir", "state=127.0.0.1:" + redis.port(), pw.toString()),
                    new Outbox(10, 1 << 20), om, "gw-test-2");
            JsonNode w = s.window(1796784840000L, 30);
            assertThat(w.get("module").asText()).isEqualTo("host");
            assertThat(w.get("node").asText()).isEqualTo("gw-test-2");
            assertThat(w.get("ts").asLong()).isEqualTo(1796784840000L);
            assertThat(w.get("window").asInt()).isEqualTo(30);
            JsonNode g = w.get("gauge");
            String disk = "host.disk." + HostSampler.diskKey(root.toString());
            assertThat(g.get(disk + ".used_pct").asDouble()).isBetween(0.0, 100.0);
            assertThat(g.get(disk + ".total_gb").asDouble()).isGreaterThan(0);
            assertThat(g.has("host.disk.no_such_dir.used_pct")).as("a path that is not there is left out").isFalse();
            assertThat(g.get("redis.mem.state.used_mb").asDouble()).isEqualTo(3.0);
            assertThat(g.get("redis.mem.state.max_mb").asDouble()).isEqualTo(1024.0);
            assertThat(g.get("alert.stream_lag_ms").asDouble()).isEqualTo(2000.0);
            assertThat(g.get("alert.consumer_fail_ratio").asDouble()).isEqualTo(0.05);
            assertThat(g.has("alert.vendor_rtt_ms")).as("0: the gateway checks nothing, no line").isFalse();
            assertThat(g.has("alert.db_pool_waiting")).as("not a number: left out").isFalse();
            if (Files.exists(Path.of("/proc/meminfo"))) {
                assertThat(g.get("host.mem.used_pct").asDouble()).isBetween(0.0, 100.0);
            }
            synchronized (redis.commands) {
                assertThat(redis.commands).containsExactly("AUTH pw", "INFO memory");
            }
        }
    }

    @Test
    void redisWithoutPasswordOrWithAWrongOne() throws Exception {
        try (FakeRedis redis = new FakeRedis()) {
            HostSampler.Redis r = new HostSampler.Redis("x", "127.0.0.1", redis.port());
            Map<String, String> info = HostSampler.info(r, null, 2000);
            assertThat(info).containsEntry("used_memory", "3145728").containsEntry("maxmemory", "1073741824");
            assertThatThrownBy(() -> HostSampler.info(r, "bad", 2000)).hasMessageContaining("WRONGPASS");
            synchronized (redis.commands) {
                assertThat(redis.commands).containsExactly("INFO memory", "AUTH bad");
            }
            Path pw = root.resolve("p.properties");
            Files.writeString(pw, "Redis_password=bad\n");
            JsonNode g = new HostSampler(props("", "x=127.0.0.1:" + redis.port(), pw.toString()), new Outbox(10, 1 << 20), om, "h")
                    .window(1L, 30).get("gauge");
            assertThat(g.has("redis.mem.x.used_mb")).as("not read: left out, the window still made").isFalse();
        }
    }
}
