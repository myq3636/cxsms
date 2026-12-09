package com.liugh.service.impl;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import com.liugh.base.BusinessException;

/**
 * Short-lived MySQL-backed email challenges for administrator login.
 */
@Service
public class AdminLoginMfaService {

    private static final long CHALLENGE_TTL_SECONDS = 300L;
    private static final long SEND_INTERVAL_SECONDS = 60L;
    private static final int MAX_ATTEMPTS = 5;
    private static final int MAX_RESENDS = 3;
    private static final SecureRandom RANDOM = new SecureRandom();

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MailServiceImpl mailService;

    private TransactionTemplate writeTransaction;

    @Autowired
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Value("${admin.login.mfa.pepper:${ADMIN_LOGIN_MFA_PEPPER:}}")
    private String codePepper;

    public Map<String, Object> startChallenge(Long userId, String email) throws Exception {
        validateEmail(email);
        validatePepper();
        String challengeId = UUID.randomUUID().toString();
        String code = generateCode();
        String codeHash = digest(challengeId, code);

        Boolean created = writeTransaction.execute(new TransactionCallback<Boolean>() {
            @Override
            public Boolean doInTransaction(org.springframework.transaction.TransactionStatus status) {
                if (!acquireSendLimit(userId)) {
                    return Boolean.FALSE;
                }
                jdbc.update("DELETE FROM admin_login_challenge "
                        + "WHERE expires_at < UTC_TIMESTAMP()");
                jdbc.update("INSERT INTO admin_login_challenge "
                                + "(challenge_id, admin_id, email, code_hash, attempts, resends, created_at, expires_at) "
                                + "VALUES (?, ?, ?, ?, 0, 0, UTC_TIMESTAMP(), "
                                + "DATE_ADD(UTC_TIMESTAMP(), INTERVAL 5 MINUTE))",
                        challengeId, userId, email, codeHash);
                return Boolean.TRUE;
            }
        });
        if (!Boolean.TRUE.equals(created)) {
            throw new BusinessException("验证码发送过于频繁，请稍后重试");
        }

        try {
            mailService.sendLoginVerificationMail(email, code);
        } catch (Exception e) {
            writeTransaction.execute(status -> jdbc.update(
                    "DELETE FROM admin_login_challenge WHERE challenge_id = ?", challengeId));
            throw new BusinessException("验证码邮件发送失败，请稍后重试");
        }
        return challengeResponse(challengeId, email);
    }

    public Long verifyChallenge(String challengeId, String code) throws Exception {
        if (!isChallengeId(challengeId) || code == null || code.length() > 32) {
            throw new BusinessException("验证码无效或已过期，请重新登录");
        }
        validatePepper();
        final String codeHash = digest(challengeId, code);

        VerificationResult result = writeTransaction.execute(new TransactionCallback<VerificationResult>() {
            @Override
            public VerificationResult doInTransaction(org.springframework.transaction.TransactionStatus status) {
                List<Map<String, Object>> challenges = jdbc.queryForList(
                        "SELECT admin_id FROM admin_login_challenge "
                                + "WHERE challenge_id = ? AND expires_at > UTC_TIMESTAMP() "
                                + "AND consumed_at IS NULL",
                        challengeId);
                if (challenges.isEmpty()) {
                    return new VerificationResult(VerificationResult.EXPIRED, null);
                }
                Long userId = ((Number) challenges.get(0).get("admin_id")).longValue();
                int consumed = jdbc.update("UPDATE admin_login_challenge SET consumed_at = UTC_TIMESTAMP() "
                                + "WHERE challenge_id = ? AND code_hash = ? AND expires_at > UTC_TIMESTAMP() "
                                + "AND consumed_at IS NULL AND attempts < ?",
                        challengeId, codeHash, MAX_ATTEMPTS);
                if (consumed == 1) {
                    return new VerificationResult(VerificationResult.SUCCESS, userId);
                }

                int recorded = jdbc.update("UPDATE admin_login_challenge SET attempts = attempts + 1 "
                                + "WHERE challenge_id = ? AND code_hash <> ? AND expires_at > UTC_TIMESTAMP() "
                                + "AND consumed_at IS NULL AND attempts < ?",
                        challengeId, codeHash, MAX_ATTEMPTS);
                if (recorded == 1) {
                    List<Map<String, Object>> current = jdbc.queryForList(
                            "SELECT attempts FROM admin_login_challenge WHERE challenge_id = ?", challengeId);
                    int attempts = current.isEmpty() ? 0
                            : ((Number) current.get(0).get("attempts")).intValue();
                    return new VerificationResult(attempts >= MAX_ATTEMPTS
                            ? VerificationResult.LOCKED : VerificationResult.WRONG_CODE, null);
                }

                List<Map<String, Object>> current = jdbc.queryForList(
                        "SELECT attempts FROM admin_login_challenge WHERE challenge_id = ? "
                                + "AND expires_at > UTC_TIMESTAMP() AND consumed_at IS NULL",
                        challengeId);
                if (!current.isEmpty()
                        && ((Number) current.get(0).get("attempts")).intValue() >= MAX_ATTEMPTS) {
                    return new VerificationResult(VerificationResult.LOCKED, null);
                }
                return new VerificationResult(VerificationResult.EXPIRED, null);
            }
        });

        if (result.status == VerificationResult.SUCCESS) {
            return result.userId;
        }
        if (result.status == VerificationResult.LOCKED) {
            throw new BusinessException("验证码错误次数过多，请重新登录");
        }
        if (result.status == VerificationResult.WRONG_CODE) {
            throw new BusinessException("验证码错误");
        }
        throw new BusinessException("验证码无效或已过期，请重新登录");
    }

    public Map<String, Object> resendChallenge(String challengeId) throws Exception {
        if (!isChallengeId(challengeId)) {
            throw new BusinessException("登录验证已过期，请重新登录");
        }
        validatePepper();
        final String code = generateCode();
        final String codeHash = digest(challengeId, code);

        ResendResult result = writeTransaction.execute(new TransactionCallback<ResendResult>() {
            @Override
            public ResendResult doInTransaction(org.springframework.transaction.TransactionStatus status) {
                List<Map<String, Object>> challenges = jdbc.queryForList(
                        "SELECT admin_id, email, attempts, resends FROM admin_login_challenge "
                                + "WHERE challenge_id = ? AND expires_at > UTC_TIMESTAMP() "
                                + "AND consumed_at IS NULL",
                        challengeId);
                if (challenges.isEmpty()) {
                    return new ResendResult(ResendResult.EXPIRED, null);
                }
                Map<String, Object> challenge = challenges.get(0);
                int attempts = ((Number) challenge.get("attempts")).intValue();
                int resends = ((Number) challenge.get("resends")).intValue();
                if (attempts >= MAX_ATTEMPTS || resends >= MAX_RESENDS) {
                    return new ResendResult(ResendResult.LIMIT_REACHED, null);
                }
                Long userId = ((Number) challenge.get("admin_id")).longValue();
                String email = String.valueOf(challenge.get("email"));
                if (!acquireSendLimit(userId)) {
                    return new ResendResult(ResendResult.RATE_LIMITED, null);
                }
                int updated = jdbc.update("UPDATE admin_login_challenge "
                                + "SET code_hash = ?, resends = resends + 1 "
                                + "WHERE challenge_id = ? AND expires_at > UTC_TIMESTAMP() "
                                + "AND consumed_at IS NULL AND attempts < ? AND resends < ?",
                        codeHash, challengeId, MAX_ATTEMPTS, MAX_RESENDS);
                if (updated != 1) {
                    return new ResendResult(ResendResult.EXPIRED, null);
                }
                return new ResendResult(ResendResult.SUCCESS, email);
            }
        });

        if (result.status == ResendResult.RATE_LIMITED) {
            throw new BusinessException("验证码发送过于频繁，请稍后重试");
        }
        if (result.status == ResendResult.LIMIT_REACHED) {
            throw new BusinessException("验证码重发次数已达上限，请重新登录");
        }
        if (result.status != ResendResult.SUCCESS) {
            throw new BusinessException("登录验证已过期，请重新登录");
        }
        try {
            mailService.sendLoginVerificationMail(result.email, code);
        } catch (Exception e) {
            writeTransaction.execute(status -> jdbc.update(
                    "DELETE FROM admin_login_challenge WHERE challenge_id = ?", challengeId));
            throw new BusinessException("验证码邮件发送失败，请重新登录");
        }
        return challengeResponse(challengeId, result.email);
    }

    private boolean acquireSendLimit(Long userId) {
        int inserted = jdbc.update("INSERT IGNORE INTO admin_login_mfa_send_limit "
                + "(admin_id, last_sent_at) VALUES (?, UTC_TIMESTAMP())", userId);
        if (inserted == 1) {
            return true;
        }
        int updated = jdbc.update("UPDATE admin_login_mfa_send_limit SET last_sent_at = UTC_TIMESTAMP() "
                        + "WHERE admin_id = ? AND last_sent_at <= "
                        + "DATE_SUB(UTC_TIMESTAMP(), INTERVAL 60 SECOND)",
                userId);
        return updated == 1;
    }

    @Scheduled(cron = "0 17 * * * ?")
    public void cleanupExpiredChallenges() {
        writeTransaction.execute(status -> jdbc.update(
                "DELETE FROM admin_login_challenge WHERE expires_at < UTC_TIMESTAMP()"));
    }

    private Map<String, Object> challengeResponse(String challengeId, String email) {
        Map<String, Object> response = new HashMap<String, Object>();
        response.put("challengeId", challengeId);
        response.put("email", maskEmail(email));
        response.put("resendAfterSeconds", SEND_INTERVAL_SECONDS);
        response.put("expiresInSeconds", CHALLENGE_TTL_SECONDS);
        return response;
    }

    private String generateCode() {
        return String.format("%08d", RANDOM.nextInt(100000000));
    }

    private String digest(String challengeId, String code) throws Exception {
        validatePepper();
        Mac hmac = Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(codePepper.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] bytes = hmac.doFinal((challengeId + ":" + code).getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            hex.append(String.format("%02x", value & 0xff));
        }
        return hex.toString();
    }

    private void validatePepper() throws Exception {
        if (codePepper == null || codePepper.trim().length() < 32) {
            throw new BusinessException("后台登录验证码密钥未配置或强度不足，请联系管理员");
        }
    }

    private String maskEmail(String email) {
        int at = email.indexOf('@');
        String local = email.substring(0, at);
        String domain = email.substring(at + 1);
        return local.substring(0, 1) + "***@" + domain;
    }

    private void validateEmail(String email) throws Exception {
        if (email == null || email.indexOf('@') <= 0 || email.indexOf('@') == email.length() - 1) {
            throw new BusinessException("账号邮箱无效，请联系管理员");
        }
    }

    private boolean isChallengeId(String challengeId) {
        if (challengeId == null) {
            return false;
        }
        try {
            return UUID.fromString(challengeId).toString().equalsIgnoreCase(challengeId);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static final class VerificationResult {
        static final int EXPIRED = 0;
        static final int SUCCESS = 1;
        static final int WRONG_CODE = 2;
        static final int LOCKED = 3;
        final int status;
        final Long userId;

        VerificationResult(int status, Long userId) {
            this.status = status;
            this.userId = userId;
        }
    }

    private static final class ResendResult {
        static final int EXPIRED = 0;
        static final int SUCCESS = 1;
        static final int RATE_LIMITED = 2;
        static final int LIMIT_REACHED = 3;
        final int status;
        final String email;

        ResendResult(int status, String email) {
            this.status = status;
            this.email = email;
        }
    }
}
