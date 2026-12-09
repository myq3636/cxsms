package com.liugh.service.impl;

import com.liugh.base.BusinessException;
import com.liugh.base.PostpayDailyLimitException;
import com.liugh.entity.SmsFileInfo;
import com.liugh.service.ISmsFileInfoService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Date;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

@Component
public class PostpayDailyQuota {
    private final JdbcTemplate jdbc;
    private final ISmsFileInfoService batches;
    private final long limit;

    public PostpayDailyQuota(JdbcTemplate jdbc, ISmsFileInfoService batches,
            @Value("${sms.postpay.daily.max.messages:0}") long limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("sms.postpay.daily.max.messages must be >= 0");
        }
        this.jdbc = jdbc;
        this.batches = batches;
        this.limit = limit;
    }

    @Transactional(rollbackFor = Exception.class)
    public void submit(SmsFileInfo batch, long count, TransactionSynchronization completion)
            throws BusinessException {
        TransactionSynchronizationManager.registerSynchronization(completion);
        Date day = Date.valueOf(Instant.ofEpochMilli(batch.getStartTime())
                .atOffset(ZoneOffset.ofHours(8)).toLocalDate());
        reserve(day, count);

        // Admissions for this day are serialized. Read the last issued batch even after its number wraps.
        List<Integer> previous = jdbc.queryForList(
                "SELECT batch FROM sms_file_info WHERE ssid = ? ORDER BY id DESC LIMIT 1",
                Integer.class, batch.getSsid());
        batch.setBatch(previous.isEmpty() ? 1 : previous.get(0) % 9999 + 1);
        if (!batches.insert(batch)) {
            throw new BusinessException("提交短信批次失败");
        }
    }

    private void reserve(Date day, long count) throws BusinessException {
        if (count <= 0) {
            throw new BusinessException("发送条数必须大于零");
        }
        jdbc.update("INSERT INTO sms_postpay_daily_usage (usage_date, used_count) VALUES (?, 0) "
                + "ON DUPLICATE KEY UPDATE used_count = used_count", day);
        long ceiling = limit == 0 ? Long.MAX_VALUE : limit;
        int changed = jdbc.update("UPDATE sms_postpay_daily_usage SET used_count = used_count + ? "
                + "WHERE usage_date = ? AND used_count <= ?", count, day, ceiling - count);
        if (changed != 1) {
            long used = jdbc.queryForObject("SELECT used_count FROM sms_postpay_daily_usage "
                    + "WHERE usage_date = ? FOR UPDATE", Long.class, day);
            throw new PostpayDailyLimitException(ceiling, Math.max(0, ceiling - used), count);
        }
    }
}
