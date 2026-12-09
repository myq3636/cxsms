-- Three tables the code uses with plain JDBC (no entity, so nothing made them before), docs/Portal支持MySQL8说明.md 2.5.
-- IF NOT EXISTS: a database that has them already (made by hand when these were deployed) is left as it is.
-- MySQL 5.7 and 8.0.

-- 1. The admin login codes by mail (AdminLoginMfaService, docs/designs/2026-11-10-admin-email-login-mfa-design.md).
--    One row per challenge; the code is kept only as HMAC-SHA256(admin.login.mfa.pepper, challenge_id:code).
--    Times are UTC (the code writes UTC_TIMESTAMP()). Expired rows are deleted at each new challenge and every hour.
CREATE TABLE IF NOT EXISTS admin_login_challenge (
  challenge_id CHAR(36)     NOT NULL COMMENT 'UUID',
  admin_id     BIGINT       NOT NULL COMMENT 'admin_info.id',
  email        VARCHAR(255) NOT NULL COMMENT '验证码发到的邮箱',
  code_hash    CHAR(64)     NOT NULL COMMENT 'HMAC-SHA256 的十六进制',
  attempts     INT          NOT NULL DEFAULT 0 COMMENT '输错的次数（上限 5）',
  resends      INT          NOT NULL DEFAULT 0 COMMENT '重发的次数（上限 3）',
  created_at   DATETIME     NOT NULL COMMENT 'UTC',
  expires_at   DATETIME     NOT NULL COMMENT 'UTC，创建后 5 分钟',
  consumed_at  DATETIME     NULL     COMMENT 'UTC，验证成功的时间；验证码只能用一次',
  PRIMARY KEY (challenge_id),
  KEY idx_expires (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='管理员登录的邮件验证码';

-- 2. When each admin was last sent a code: one per minute (the conditional UPDATE keeps it so across Portal instances).
CREATE TABLE IF NOT EXISTS admin_login_mfa_send_limit (
  admin_id     BIGINT   NOT NULL COMMENT 'admin_info.id',
  last_sent_at DATETIME NOT NULL COMMENT 'UTC',
  PRIMARY KEY (admin_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='管理员登录验证码的发送间隔';

-- 3. The postpay messages accepted per Beijing calendar day, for sms.postpay.daily.max.messages (PostpayDailyQuota,
--    docs/designs/2026-11-07-postpay-daily-limit-design.md): one row per day, the day as the key.
CREATE TABLE IF NOT EXISTS sms_postpay_daily_usage (
  usage_date DATE   NOT NULL COMMENT '北京时间的日期',
  used_count BIGINT NOT NULL DEFAULT 0 COMMENT '这一天平台已受理的后付费条数',
  PRIMARY KEY (usage_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='后付费短信每日用量';
