package com.liugh.job;

import com.liugh.entity.ssir.SsirSyncResult;
import com.liugh.service.ISenderWhitelistService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * SSIR（SMS Sender ID Registry）每日同步定时任务
 *
 * <p>从 ComReg SSIR API 拉取已注册 Sender ID 列表，
 * 与本地 senderwhitelist 数据库进行差异同步，
 * 并刷新下发到网关服务器的 cfg 配置文件。</p>
 *
 * <p>默认每日凌晨 2:00 执行，可通过 {@code ssir.api.cron} 配置覆盖。
 * 通过 {@code ssir.api.enabled=true} 启用（默认关闭）。</p>
 */
@Component
@Slf4j
public class SsirSyncTask {

    @Autowired
    private ISenderWhitelistService whitelistService;

    /**
     * 是否启用 SSIR 同步任务，默认 false（需在 application.properties 中显式开启）
     */
    @Value("${ssir.api.enabled:false}")
    private boolean ssirEnabled;

    /**
     * 每日定时同步（默认 02:00，可通过 ssir.api.cron 配置）
     */
    @Scheduled(cron = "${ssir.api.cron:0 0 2 * * ?}")
    public void dailySync() {
        if (!ssirEnabled) {
            log.debug("SSIR sync is disabled (ssir.api.enabled=false), skip");
            return;
        }
        log.info("==== SSIR daily sync task started ====");
        try {
            SsirSyncResult result = whitelistService.triggerSsirSync("AUTO", null);
            if (result.isSuccess()) {
                log.info("==== SSIR daily sync SUCCESS: added={}, deleted={}, opaAdded={}, total={}  ====",
                        result.getWhitelistAdded(),
                        result.getWhitelistDeleted(),
                        result.getOpaWhitelistAdded(),
                        result.getTotalFetched());
            } else {
                log.error("==== SSIR daily sync FAILED: {} ====", result.getErrorMsg());
            }
        } catch (Exception e) {
            log.error("==== SSIR daily sync task exception ====", e);
        }
    }
}
