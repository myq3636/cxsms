package com.liugh.config;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

import javax.annotation.PostConstruct;
import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;

import com.liugh.util.PasswordUtil;

/**
 * Turns password hashing on (PasswordUtil) when the password columns of admin_info and user_info hold a hash (83
 * characters; 100 asked). A narrower column would cut the hash and lock the account out: then the plain text is kept as
 * before and an ERROR says to widen the columns first (portal/db/2026-12-10-password-columns.sql,
 * docs/Portal安全与性能改造说明.md S3).
 */
@Configuration
public class PasswordColumnConfig {
    private static final Logger logger = LoggerFactory.getLogger(PasswordColumnConfig.class);
    static final int NEEDED = 100;

    @Autowired
    private DataSource dataSource;

    @PostConstruct
    public void check() {
        int admin = width("admin_info"), user = width("user_info");
        boolean ok = admin >= NEEDED && user >= NEEDED;
        PasswordUtil.setHashing(ok);
        if (ok) {
            logger.info("password hashing on (password columns: admin_info {}, user_info {})", admin, user);
        } else {
            logger.error("password hashing OFF: the password columns are too narrow for a hash (admin_info {}, user_info {}, {} needed);"
                    + " passwords stay in plain text until portal/db/2026-12-10-password-columns.sql is run and Portal restarted", admin, user, NEEDED);
        }
    }

    /** the width of the password column, -1 when it cannot be read */
    private int width(String table) {
        String sql = "SELECT CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = 'password'";
        try (Connection c = dataSource.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, table);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? r.getInt(1) : -1;
            }
        } catch (Exception e) {
            logger.warn("the width of {}.password not read: {}", table, e.toString());
            return -1;
        }
    }
}
