-- The full structure of the CDR tables of Portal after docs/Portal表结构与SQL改造说明.md (优化清单 8～13), for a new
-- database. The same as the createNewTable statements of CdrMapper.xml, SmsCdrInfoMapper.xml and SmsFileInfoMapper.xml.
-- An existing database: 2026-12-09-cdr-tables-migrate.sql.
--
-- cdr            the CDRs of the last 1-2 hours (BackupCdrTask deletes older ones every hour), for the success-rate pages
-- sms_cdr_info   a line of an uploaded SMS file and its status; sms_cdr_info_{yyyyMM} the same (the monthly backup)
-- sms_file_info  an uploaded SMS file; sms_file_info_{yyyyMM} the same (the monthly backup)

-- ---------------------------------------------------------------------------------------------------------------
-- cdr: InnoDB (row locks: the queries, the writer and the hourly delete no longer wait for each other; MyISAM before)
-- ---------------------------------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `cdr` (
  `ID` INT(11) NOT NULL AUTO_INCREMENT,
  `CDRType` VARCHAR(100) NULL DEFAULT '',
  `InTransID` VARCHAR(100) NULL DEFAULT '',
  `OutTransID` VARCHAR(100) NULL DEFAULT '',
  `InMsgID` VARCHAR(1024) NULL DEFAULT '',
  `OutMsgID` VARCHAR(100) NULL DEFAULT '',
  `OSsID` INT(11) NULL DEFAULT '0',
  `RSsID` INT(11) NULL DEFAULT '0',
  `GmmsMsgType` VARCHAR(100) NULL DEFAULT '',
  `MessageType` VARCHAR(100) NULL DEFAULT '',
  `MessageSize` INT(11) NULL DEFAULT '0',
  `ProtocolVersion` VARCHAR(255) NULL DEFAULT '',
  `SenderAddrType` VARCHAR(10) NULL DEFAULT '',
  `RecipientAddrType` VARCHAR(100) NULL DEFAULT '',
  `SenderAddresses` VARCHAR(255) NULL DEFAULT '',
  `RecipientAddresses` VARCHAR(255) NULL DEFAULT '',
  `TimeMark` DATETIME NULL DEFAULT NULL,
  `ExpiryDate` DATETIME NULL DEFAULT NULL,
  `DeliveryReport` TINYINT(4) NULL DEFAULT '0',
  `Priority` VARCHAR(100) NULL DEFAULT NULL,
  `ContentType` VARCHAR(200) NULL DEFAULT '',
  `textcontent` VARCHAR(2048) NOT NULL,
  `StatusCode` VARCHAR(100) NULL DEFAULT '',
  `StatusText` VARCHAR(100) NULL DEFAULT '',
  `InClientPull` TINYINT(4) NULL DEFAULT '0',
  `OutClientPull` TINYINT(4) NULL DEFAULT '0',
  `DeliveryChannel` VARCHAR(255) NULL DEFAULT '',
  `DateIn` DATETIME NULL DEFAULT NULL,
  `MilterActionCode` INT(4) NULL DEFAULT '0',
  `O_Operator` INT(11) NULL DEFAULT '-1',
  `R_Operator` INT(11) NULL DEFAULT '-1',
  `ActionCode` INT(11) NULL DEFAULT '-1',
  `Current_A2P` INT(11) NULL DEFAULT '0',
  `O_A2P` INT(11) NULL DEFAULT '0',
  `R_A2P` INT(11) NULL DEFAULT '0',
  `MsgID` VARCHAR(1024) NULL DEFAULT '',
  `Split` INT(11) NULL DEFAULT '0',
  `msgRefNum` VARCHAR(100) NULL DEFAULT '',
  `totalSegments` INT(4) NULL DEFAULT '0',
  `segmentSeqNum` INT(4) NULL DEFAULT '0',
  `CDRTime` BIGINT(20) NULL DEFAULT '0',
  `InCsm` TINYINT(4) NOT NULL DEFAULT '0',
  `ServiceTypeID` INT(11) NOT NULL DEFAULT '0',
  `ScheduleDeliveryTime` DATETIME NULL DEFAULT NULL,
  `MessageState` TINYINT(4) NULL DEFAULT NULL,
  PRIMARY KEY (`ID`),
  -- 入方向成功率（groupByOSSIDAndStatus），按状态码、CDR 类型的统计，CDR 列表（TimeMark 范围、按 TimeMark 排序）
  INDEX `idx_cdr_tm_type_o` (`TimeMark`, `CDRType`, `OSsID`, `StatusCode`),
  -- 出方向成功率（groupByRSSIDAndStatus），每小时的清理（DELETE ... WHERE CDRTime < ? LIMIT ...）
  INDEX `idx_cdr_ct_type_r` (`CDRTime`, `CDRType`, `RSsID`, `StatusCode`),
  -- 一个客户一个批次的状态（groupByCodesBetweenTimeStamp：OSsID = ? 且 TimeMark 范围）
  INDEX `idx_cdr_ossid_tm` (`OSsID`, `TimeMark`),
  -- 状态码下拉框（selectCodes：GROUP BY StatusCode）
  INDEX `idx_cdr_status` (`StatusCode`),
  -- 按号码查 CDR（selectCdrByReciptAddr）
  INDEX `idx_cdr_recipient` (`RecipientAddresses`),
  -- 文件短信每一行的状态（selectByInMsgIds：InMsgID IN (...) 且 CDRType = ?）；InMsgID 是 VARCHAR(1024)，只取前 64 个字符
  -- （docs/Portal安全与性能改造说明.md P1）
  INDEX `idx_cdr_inmsgid` (`InMsgID`(64), `CDRType`)
)
COLLATE='utf8_general_ci'
ENGINE=InnoDB;

-- ---------------------------------------------------------------------------------------------------------------
-- sms_cdr_info (and sms_cdr_info_{yyyyMM}): a primary key; msg_id and filename indexes added
-- ---------------------------------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sms_cdr_info` (
  `id` INT(11) NOT NULL AUTO_INCREMENT,
  `filename` VARCHAR(255) NULL DEFAULT '' COMMENT '上传文件',
  `batch` INT(11) NOT NULL DEFAULT '0',
  `ssid` INT(11) NOT NULL DEFAULT '0',
  `file_line` INT(11) NOT NULL DEFAULT '0' COMMENT '第几行',
  `status` INT(11) NOT NULL DEFAULT '0' COMMENT '0=已发送，1=失败，2=发送成功',
  `content` VARCHAR(255) NOT NULL DEFAULT '',
  `msisdn` VARCHAR(255) NULL DEFAULT '',
  `msg_id` VARCHAR(50) NULL DEFAULT '',
  `province` VARCHAR(50) NULL DEFAULT '',
  `timemark` DATETIME NULL DEFAULT NULL,
  `city` VARCHAR(50) NULL DEFAULT '',
  `mobile_type` VARCHAR(50) NULL DEFAULT '',
  PRIMARY KEY (`id`),
  INDEX `Index 3` (`ssid`, `timemark`, `status`),
  INDEX `status_batch_index` (`status`, `batch`),
  INDEX `status_index` (`status`),
  INDEX `batch_index` (`batch`),
  INDEX `timemark_index` (`timemark`),
  INDEX `Index 2` (`msisdn`, `filename`),
  -- 收到 DR 时更新状态（updateDRStatus：msg_id = ? 且 msisdn = ?），原来只能用 msisdn 的索引
  INDEX `msg_id_index` (`msg_id`),
  -- 一个文件的行（queryMaxLine、groupByCdrStatus：filename = ?）
  INDEX `filename_status_index` (`filename`, `status`)
)
COLLATE='utf8_general_ci'
ENGINE=InnoDB;

-- ---------------------------------------------------------------------------------------------------------------
-- sms_file_info (and sms_file_info_{yyyyMM}): a primary key; start_time indexes added
-- ---------------------------------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sms_file_info` (
  `id` INT(11) NOT NULL AUTO_INCREMENT,
  `filename` VARCHAR(100) NULL DEFAULT '' COMMENT '上传文件',
  `start_time` BIGINT(20) NOT NULL DEFAULT '0',
  `end_time` BIGINT(20) NOT NULL DEFAULT '0',
  `schedule_delivery_time` BIGINT(20) NOT NULL DEFAULT '0',
  `batch` INT(11) NOT NULL DEFAULT '0',
  `ssid` INT(11) NOT NULL DEFAULT '0',
  `file_lines` INT(11) NOT NULL DEFAULT '0',
  `in_success_count` INT(11) NOT NULL DEFAULT '0',
  `in_failed_count` INT(11) NOT NULL DEFAULT '0',
  `in_send_count` INT(11) NOT NULL DEFAULT '0',
  `content` VARCHAR(255) NOT NULL DEFAULT '',
  `sender` VARCHAR(50) NULL DEFAULT '',
  `consume` VARCHAR(20) NULL DEFAULT '',
  `send` INT(11) NOT NULL DEFAULT '0',
  `msisdn` VARCHAR(255) NULL DEFAULT '',
  -- 指定的通道（MessageServiceImpl 写入；实体 SmsFileInfo.rssid，原来的建表语句漏了它，2026-12-10）
  `rssid` VARCHAR(255) NULL DEFAULT '',
  PRIMARY KEY (`id`),
  INDEX `ssid_batch` (`ssid`, `batch`),
  INDEX `filename_sent` (`filename`, `send`),
  -- 按时间段查文件（start_time BETWEEN ...，按 start_time 排序）
  INDEX `start_time_index` (`start_time`),
  -- 一个客户一个时间段的文件（ssid = ? 且 start_time BETWEEN ...，queryDaySubmitCounts）
  INDEX `ssid_start_time` (`ssid`, `start_time`)
)
COLLATE='utf8_general_ci'
ENGINE=InnoDB;
