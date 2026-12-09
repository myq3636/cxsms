package com.liugh.service.routing2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.ChannelSftp;
import com.liugh.util.SFTPInfo;
import com.liugh.util.SFTPUtil;

/**
 * 网关上的路由文件（upload.routing.hosts / passwords / dst.dir，和旧页面同一套配置）：先写临时文件，再 mv 到位，
 * 网关不会读到写了一半的文件；需要时先另存原文件为 .bak.{时间}（docs/Portal新版路由页面设计.md 6.2）。
 * conf 在几台机器间共享（NFS）时 hosts 配一台即可；配多台时逐台写，任何一台失败抛异常。
 * hosts=local：Portal 和网关在同一台机器（或挂着同一个 conf），直接写本机文件，做法相同。
 */
@Component
public class GatewayFiles {

    @Value("${upload.routing.hosts}")
    private String hosts;
    @Value("${upload.routing.passwords}")
    private String passwords;
    @Value("${upload.routing.dst.dir}")
    private String dir;

    /** one more gateway's machines (upload.hosts / passwords / dst-dir of routing.v2.gateway.X, docs/Portal路由页面多网关设计.md 2.1) */
    public static GatewayFiles of(String hosts, String passwords, String dir) {
        GatewayFiles f = new GatewayFiles();
        f.hosts = hosts;
        f.passwords = passwords == null ? "" : passwords;
        f.dir = dir;
        return f;
    }

    /** 文件名只允许这些字符（拼进 shell 命令） */
    public static boolean safeName(String name) {
        return name != null && name.matches("[A-Za-z0-9_.\\-]+") && !name.contains("..");
    }

    private interface Work<T> {
        T run(ChannelSftp sftp) throws Exception;
    }

    private <T> List<T> onEveryHost(Work<T> w) throws Exception {
        String[] h = hosts.split(","), p = passwords.split(",");
        List<T> out = new ArrayList<T>();
        for (int i = 0; i < h.length; i++) {
            if (h[i].trim().isEmpty()) continue;
            ChannelSftp sftp = SFTPUtil.connect(new SFTPInfo(h[i].trim(), "root", (i < p.length ? p[i] : p[0]).trim(), 22, 60000, null, null));
            try {
                out.add(w.run(sftp));
            } finally {
                try {
                    sftp.getSession().disconnect();
                } catch (Exception e) {
                    // closed already
                }
            }
        }
        return out;
    }

    private static int exec(ChannelSftp sftp, String cmd) throws Exception {
        ChannelExec ch = (ChannelExec) sftp.getSession().openChannel("exec");
        try {
            ch.setCommand(cmd);
            ch.connect(30000);
            long end = System.currentTimeMillis() + 30000;
            while (!ch.isClosed() && System.currentTimeMillis() < end) {
                Thread.sleep(50);
            }
            return ch.getExitStatus();
        } finally {
            ch.disconnect();
        }
    }

    private String path(String rel) {
        return dir + "/" + rel;
    }

    private boolean local() {
        return "local".equalsIgnoreCase(hosts.trim());
    }

    /**
     * 写 rel（相对 dst.dir，可带一层子目录，如 number/X_num_routingInfo.cfg）。backupSuffix 不为空时，原文件存在就先复制为
     * {文件}.bak.{backupSuffix}，复制失败不写。
     */
    public void write(final String rel, final String text, final String backupSuffix) throws Exception {
        if (local()) {
            Path dst = Paths.get(path(rel)), tmp = Paths.get(path(rel) + ".portal.tmp");
            Files.createDirectories(dst.getParent());
            if (backupSuffix != null && Files.exists(dst)) {
                Files.copy(dst, Paths.get(path(rel) + ".bak." + backupSuffix), StandardCopyOption.COPY_ATTRIBUTES);
            }
            Files.write(tmp, text.getBytes(StandardCharsets.UTF_8));
            Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return;
        }
        onEveryHost(new Work<Void>() {
            public Void run(ChannelSftp sftp) throws Exception {
                String dst = path(rel), tmp = dst + ".portal.tmp";
                String parent = dst.substring(0, dst.lastIndexOf('/'));
                if (exec(sftp, "mkdir -p '" + parent + "'") != 0) {
                    throw new IllegalStateException("cannot create " + parent);
                }
                if (backupSuffix != null && exec(sftp, "[ ! -e '" + dst + "' ] || cp -p '" + dst + "' '" + dst + ".bak." + backupSuffix + "'") != 0) {
                    throw new IllegalStateException("cannot back up " + dst);
                }
                InputStream in = new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
                sftp.put(in, tmp, ChannelSftp.OVERWRITE);
                if (exec(sftp, "mv -f '" + tmp + "' '" + dst + "'") != 0) {
                    throw new IllegalStateException("cannot move " + tmp + " to " + dst);
                }
                return null;
            }
        });
    }

    /** rel 存在时改名为 {文件}.bak.{suffix}（旧的 _OP_ 文件），返回是否改过 */
    public boolean moveAside(final String rel, final String suffix) throws Exception {
        if (local()) {
            Path p = Paths.get(path(rel));
            if (!Files.exists(p)) return false;
            Files.move(p, Paths.get(path(rel) + ".bak." + suffix), StandardCopyOption.REPLACE_EXISTING);
            return true;
        }
        List<Boolean> r = onEveryHost(new Work<Boolean>() {
            public Boolean run(ChannelSftp sftp) throws Exception {
                String p = path(rel);
                return exec(sftp, "[ -e '" + p + "' ] && mv -f '" + p + "' '" + p + ".bak." + suffix + "'") == 0;
            }
        });
        return r.contains(Boolean.TRUE);
    }

    /** 第一台机器上 rel 的内容；不存在时 null */
    public String read(final String rel) throws Exception {
        if (local()) {
            Path p = Paths.get(path(rel));
            return Files.exists(p) ? new String(Files.readAllBytes(p), StandardCharsets.UTF_8) : null;
        }
        String[] h = hosts.split(","), p = passwords.split(",");
        ChannelSftp sftp = SFTPUtil.connect(new SFTPInfo(h[0].trim(), "root", p[0].trim(), 22, 60000, null, null));
        try {
            if (exec(sftp, "[ -e '" + path(rel) + "' ]") != 0) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sftp.get(path(rel), out);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try {
                sftp.getSession().disconnect();
            } catch (Exception e) {
                // closed already
            }
        }
    }
}
