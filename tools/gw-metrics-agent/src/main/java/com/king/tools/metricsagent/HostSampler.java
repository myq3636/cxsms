package com.king.tools.metricsagent;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The machine's own window every agent.host-stats.interval, as a module "host" whose node is agent.host (so Portal keeps
 * and rolls it up like a module's):
 * <ul>
 * <li>host.cpu.used_pct: the CPU of the whole machine, 0-100</li>
 * <li>host.load.1m: the load average</li>
 * <li>host.mem.used_pct: (MemTotal - MemAvailable) / MemTotal of /proc/meminfo, 0-100</li>
 * <li>host.disk.{path}.used_pct (as df's Use%), used_gb, total_gb: the file system of each agent.host-stats.disks path</li>
 * <li>redis.mem.{name}.used_mb, max_mb (maxmemory, 0: none): INFO memory of each agent.host-stats.redis.instances</li>
 * <li>alert.stream_lag_ms, vendor_rtt_ms, db_pool_waiting, consumer_fail_ratio: the gateway's Metrics.Alert.* of
 * agent.host-stats.gateway-config, those above 0 (the gateway checks nothing at 0); read from the file, so a change
 * shows before the gateway reloads it</li>
 * </ul>
 * A value that cannot be read is left out; the window is still sent. Nothing is added while the outbox is full.
 */
final class HostSampler {
    private static final Logger log = LoggerFactory.getLogger(HostSampler.class);
    private static final long WARN_EVERY_MS = 600_000;

    record Redis(String name, String host, int port) {
    }

    private final AgentProperties.HostStats p;
    private final ItemSink sink;
    private final ObjectMapper om;
    private final String host;
    private final List<String> disks = new ArrayList<>();
    private final List<Redis> redis;
    private final OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
    /** Metrics.Alert.* -> the gauge */
    static final String[][] THRESHOLDS = {
        { "Metrics.Alert.StreamLagMs", "alert.stream_lag_ms" },
        { "Metrics.Alert.VendorRttMs", "alert.vendor_rtt_ms" },
        { "Metrics.Alert.DbPoolWaiting", "alert.db_pool_waiting" },
        { "Metrics.Alert.ConsumerFailRatio", "alert.consumer_fail_ratio" },
    };
    private final Map<String, Long> warnedAt = new LinkedHashMap<>();
    private ScheduledExecutorService timer;

    HostSampler(AgentProperties.HostStats p, ItemSink sink, ObjectMapper om, String host) {
        this.p = p;
        this.sink = sink;
        this.om = om;
        this.host = host;
        for (String d : (p.getDisks() == null ? "" : p.getDisks()).split(",")) {
            if (!d.trim().isEmpty()) {
                disks.add(d.trim());
            }
        }
        this.redis = instances(p.getRedis().getInstances());
    }

    void start() {
        long every = Math.max(5_000, p.getInterval().toMillis());
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "host-sampler");
            t.setDaemon(true);
            return t;
        });
        // on the interval's boundaries, as the gateway's windows
        long first = every - System.currentTimeMillis() % every;
        timer.scheduleAtFixedRate(this::sampleSafely, first, every, TimeUnit.MILLISECONDS);
        log.info("host stats every {} s: disks {}, Redis {}", every / 1000, disks, redis);
    }

    void stop() {
        if (timer != null) {
            timer.shutdownNow();
        }
    }

    private void sampleSafely() {
        try {
            if (sink.full()) {
                return;
            }
            long every = Math.max(5_000, p.getInterval().toMillis());
            long ts = System.currentTimeMillis() / every * every;
            ObjectNode w = window(ts, (int) (every / 1000));
            sink.add(new Outbox.Item(w, false, w.toString().length(), List.of()));
        } catch (Exception e) {
            warn("sample", "host stats not sampled: " + e);
        }
    }

    /** the window of now */
    ObjectNode window(long ts, int seconds) {
        ObjectNode w = om.createObjectNode();
        w.put("module", "host");
        w.put("node", host);
        w.put("ts", ts);
        w.put("window", seconds);
        ObjectNode g = w.putObject("gauge");
        if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
            double cpu = sun.getCpuLoad();
            if (cpu >= 0) {
                g.put("host.cpu.used_pct", round(cpu * 100));
            }
        }
        double load = os.getSystemLoadAverage();
        if (load >= 0) {
            g.put("host.load.1m", round(load));
        }
        Double mem = memUsedPct(Paths.get("/proc/meminfo"));
        if (mem != null) {
            g.put("host.mem.used_pct", mem);
        }
        for (String d : disks) {
            try {
                FileStore fs = Files.getFileStore(Paths.get(d));
                long total = fs.getTotalSpace();
                long used = total - fs.getUnallocatedSpace();
                long room = used + fs.getUsableSpace();   // as df's Use%: the space reserved for root left out
                if (total > 0 && room > 0) {
                    String k = "host.disk." + diskKey(d);
                    g.put(k + ".used_pct", round(used * 100.0 / room));
                    g.put(k + ".used_gb", round(used / 1073741824.0));
                    g.put(k + ".total_gb", round(total / 1073741824.0));
                }
            } catch (IOException | RuntimeException e) {
                warn("disk " + d, "disk " + d + " not read: " + e);
            }
        }
        Properties gw = properties(p.getGatewayConfig(), "gateway config");
        if (gw != null) {
            for (String[] t : THRESHOLDS) {
                String v = gw.getProperty(t[0]);
                try {
                    double d = v == null ? 0 : Double.parseDouble(v.trim());
                    if (d > 0) {
                        g.put(t[1], d);
                    }
                } catch (NumberFormatException e) {
                    warn(t[0], t[0] + " is not a number: " + v);
                }
            }
        }
        if (!redis.isEmpty()) {
            String password = password();
            for (Redis r : redis) {
                try {
                    Map<String, String> info = info(r, password, (int) p.getRedis().getTimeout().toMillis());
                    long used = Long.parseLong(info.getOrDefault("used_memory", "-1"));
                    if (used >= 0) {
                        g.put("redis.mem." + r.name() + ".used_mb", round(used / 1048576.0));
                        g.put("redis.mem." + r.name() + ".max_mb", round(Long.parseLong(info.getOrDefault("maxmemory", "0")) / 1048576.0));
                    }
                } catch (IOException | RuntimeException e) {
                    warn("redis " + r.name(), "Redis " + r.name() + " (" + r.host() + ":" + r.port() + ") not read: " + e);
                }
            }
        }
        return w;
    }

    /** "/" -> root, "/usr/local/a2p/log" -> usr_local_a2p_log */
    static String diskKey(String path) {
        String k = path.replaceAll("^/+|/+$", "").replaceAll("[^A-Za-z0-9]+", "_").toLowerCase();
        return k.isEmpty() ? "root" : k;
    }

    /** used = MemTotal - MemAvailable, null when the file cannot be read (not Linux) */
    static Double memUsedPct(Path meminfo) {
        try {
            long total = -1, available = -1;
            for (String l : Files.readAllLines(meminfo)) {
                if (l.startsWith("MemTotal:")) {
                    total = kb(l);
                } else if (l.startsWith("MemAvailable:")) {
                    available = kb(l);
                }
            }
            return total > 0 && available >= 0 ? round((total - available) * 100.0 / total) : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static long kb(String line) {
        return Long.parseLong(line.replaceAll("[^0-9]", ""));
    }

    static List<Redis> instances(String csv) {
        List<Redis> out = new ArrayList<>();
        for (String item : (csv == null ? "" : csv).split(",")) {
            String s = item.trim();
            if (s.isEmpty()) {
                continue;
            }
            String name = null;
            int eq = s.indexOf('=');
            if (eq > 0) {
                name = s.substring(0, eq).trim();
                s = s.substring(eq + 1).trim();
            }
            int colon = s.lastIndexOf(':');
            if (colon <= 0) {
                throw new IllegalArgumentException("agent.host-stats.redis.instances: " + item + " is not [name=]host:port");
            }
            int port = Integer.parseInt(s.substring(colon + 1).trim());
            out.add(new Redis(name == null || name.isEmpty() ? String.valueOf(port) : name.replaceAll("[^A-Za-z0-9_]", "_"),
                    s.substring(0, colon).trim(), port));
        }
        return out;
    }

    /** read at each sample: a changed password is taken without a restart */
    private String password() {
        Properties props = properties(p.getRedis().getPasswordProperties(), "the Redis password");
        String v = props == null ? null : props.getProperty(p.getRedis().getPasswordKey());
        return v == null || v.trim().isEmpty() ? null : v.trim();
    }

    /** a properties file, null when none is configured or it cannot be read (warned) */
    private Properties properties(String file, String what) {
        if (file == null || file.trim().isEmpty()) {
            return null;
        }
        Properties props = new Properties();
        try (Reader r = Files.newBufferedReader(Paths.get(file.trim()), StandardCharsets.UTF_8)) {
            props.load(r);
            return props;
        } catch (IOException e) {
            warn(what, what + " not read from " + file + ": " + e);
            return null;
        }
    }

    /** AUTH (when a password is given), then INFO memory: its key:value lines */
    static Map<String, String> info(Redis r, String password, int timeoutMs) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(r.host(), r.port()), timeoutMs);
            s.setSoTimeout(timeoutMs);
            OutputStream out = s.getOutputStream();
            InputStream in = new BufferedInputStream(s.getInputStream());
            if (password != null) {
                out.write(command("AUTH", password));
                out.flush();
                String reply = line(in);
                if (!reply.startsWith("+")) {
                    throw new IOException("AUTH: " + reply);
                }
            }
            out.write(command("INFO", "memory"));
            out.flush();
            String head = line(in);
            if (!head.startsWith("$")) {
                throw new IOException("INFO: " + head);
            }
            int len = Integer.parseInt(head.substring(1));
            byte[] body = in.readNBytes(len);
            Map<String, String> m = new LinkedHashMap<>();
            for (String l : new String(body, StandardCharsets.UTF_8).split("\r\n")) {
                int c = l.indexOf(':');
                if (c > 0 && !l.startsWith("#")) {
                    m.put(l.substring(0, c), l.substring(c + 1).trim());
                }
            }
            return m;
        }
    }

    private static byte[] command(String... args) {
        StringBuilder b = new StringBuilder("*").append(args.length).append("\r\n");
        for (String a : args) {
            b.append('$').append(a.getBytes(StandardCharsets.UTF_8).length).append("\r\n").append(a).append("\r\n");
        }
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\r') {
                in.read();   // \n
                break;
            }
            b.write(c);
        }
        if (c < 0 && b.size() == 0) {
            throw new IOException("closed");
        }
        return b.toString(StandardCharsets.UTF_8);
    }

    private void warn(String key, String message) {
        long now = System.currentTimeMillis();
        Long at = warnedAt.get(key);
        if (at == null || now - at >= WARN_EVERY_MS) {
            warnedAt.put(key, now);
            log.warn(message);
        }
    }

    static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
