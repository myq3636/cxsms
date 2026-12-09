-- An existing Portal database to the structure of 2026-12-09-cdr-tables-schema.sql (docs/Portal表结构与SQL改造说明.md).
-- Run in a quiet hour, step by step, looking at the result of each. Back up first (or keep the renamed old table of
-- step 1B). The statements assume the tables as the old createNewTable statements made them; check first:
--
--   SHOW CREATE TABLE cdr;  SHOW CREATE TABLE sms_cdr_info;  SHOW CREATE TABLE sms_file_info;
--   SELECT table_name, engine, table_rows, ROUND((data_length + index_length) / 1048576) AS mb
--     FROM information_schema.tables WHERE table_schema = DATABASE()
--      AND (table_name = 'cdr' OR table_name LIKE 'sms\_cdr\_info%' OR table_name LIKE 'sms\_file\_info%');
--
-- An index that already exists makes its ADD INDEX fail (Duplicate key name): leave that one out.

-- ===============================================================================================================
-- 1. cdr: MyISAM -> InnoDB with its indexes. Choose A or B.
-- ===============================================================================================================

-- 1A. In place: simple. MyISAM has no online ALTER: cdr is locked while it is copied (writes wait), about as long as
--     copying its rows; cdr keeps only 1-2 hours, see table_rows above.
ALTER TABLE `cdr`
  ENGINE = InnoDB,
  ADD INDEX `idx_cdr_tm_type_o` (`TimeMark`, `CDRType`, `OSsID`, `StatusCode`),
  ADD INDEX `idx_cdr_ct_type_r` (`CDRTime`, `CDRType`, `RSsID`, `StatusCode`),
  ADD INDEX `idx_cdr_ossid_tm` (`OSsID`, `TimeMark`),
  ADD INDEX `idx_cdr_status` (`StatusCode`),
  ADD INDEX `idx_cdr_recipient` (`RecipientAddresses`),
  ADD INDEX `idx_cdr_inmsgid` (`InMsgID`(64), `CDRType`);

-- 1B. Swap (instead of 1A, when cdr is big): a new empty InnoDB table takes the name at once, the old one is kept.
--     (1) the new table: the cdr statement of 2026-12-09-cdr-tables-schema.sql with the name cdr_new
--     CREATE TABLE `cdr_new` ( ...the columns and indexes of cdr... ) COLLATE='utf8_general_ci' ENGINE=InnoDB;
--     (2) its ids after the old ones, with room for the rows written until the swap
--     SET @s = CONCAT('ALTER TABLE `cdr_new` AUTO_INCREMENT = ', (SELECT IFNULL(MAX(`ID`), 0) + 1000000 FROM `cdr`));
--     PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
--     (3) the swap, atomic: the writers write into the new table from here on
--     RENAME TABLE `cdr` TO `cdr_old_20261209`, `cdr_new` TO `cdr`;
--     (4) the last 2 hours back, for the success-rate pages (their old ids are below the new ones)
--     INSERT INTO `cdr` SELECT * FROM `cdr_old_20261209` WHERE `CDRTime` >= (UNIX_TIMESTAMP() - 7200) * 1000;
--     (5) when all is well: DROP TABLE `cdr_old_20261209`;

-- An unused leftover of the old backupCDR() (it renamed cdr to cdr_bak; nothing calls it now): look, then drop.
-- SELECT COUNT(*), MAX(`TimeMark`) FROM `cdr_bak`;
-- DROP TABLE IF EXISTS `cdr_bak`;

-- ===============================================================================================================
-- 2. sms_cdr_info: the primary key instead of the plain index on id; msg_id and filename indexes.
--    InnoDB already: online (INPLACE, the table stays readable and writable; the primary key rebuilds it).
-- ===============================================================================================================
ALTER TABLE `sms_cdr_info`
  DROP INDEX `Index 1`,
  ADD PRIMARY KEY (`id`),
  ADD INDEX `msg_id_index` (`msg_id`),
  ADD INDEX `filename_status_index` (`filename`, `status`),
  ALGORITHM = INPLACE, LOCK = NONE;

-- ===============================================================================================================
-- 3. sms_file_info: the primary key; start_time indexes.
-- ===============================================================================================================
ALTER TABLE `sms_file_info`
  DROP INDEX `Index 1`,
  ADD PRIMARY KEY (`id`),
  ADD INDEX `start_time_index` (`start_time`),
  ADD INDEX `ssid_start_time` (`ssid`, `start_time`),
  ALGORITHM = INPLACE, LOCK = NONE;

-- 3B. sms_file_info.rssid (the channel chosen when sending a file; the entity has it, the old createNewTable did not).
--     The table in use most likely has it already (added by hand); only when SHOW COLUMNS FROM sms_file_info LIKE 'rssid'
--     returns nothing:
-- ALTER TABLE `sms_file_info` ADD COLUMN `rssid` VARCHAR(255) NULL DEFAULT '' AFTER `msisdn`;
--     The monthly copies are made with it from now on (SmsFileInfoMapper.createNewTable); the old copies do not need it.

-- ===============================================================================================================
-- 4. The monthly copies sms_cdr_info_{yyyyMM}, sms_file_info_{yyyyMM}: the same ALTERs. These print them:
-- ===============================================================================================================
-- SELECT CONCAT('ALTER TABLE `', table_name, '` DROP INDEX `Index 1`, ADD PRIMARY KEY (`id`), ',
--               'ADD INDEX `msg_id_index` (`msg_id`), ADD INDEX `filename_status_index` (`filename`, `status`), ',
--               'ALGORITHM = INPLACE, LOCK = NONE;')
--   FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name REGEXP '^sms_cdr_info_[0-9]{6}$';
-- SELECT CONCAT('ALTER TABLE `', table_name, '` DROP INDEX `Index 1`, ADD PRIMARY KEY (`id`), ',
--               'ADD INDEX `start_time_index` (`start_time`), ADD INDEX `ssid_start_time` (`ssid`, `start_time`), ',
--               'ALGORITHM = INPLACE, LOCK = NONE;')
--   FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name REGEXP '^sms_file_info_[0-9]{6}$';

-- ===============================================================================================================
-- 5. Check: each should use an idx_/new index (the key column), not ALL
-- ===============================================================================================================
-- EXPLAIN SELECT COUNT(ID), StatusCode, OSsID FROM cdr WHERE TimeMark BETWEEN DATE_SUB(NOW(), INTERVAL 540 MINUTE) AND NOW()
--   AND CDRType IN ('IN_SUBMIT', 'IN_DELI_REP') GROUP BY OSsID, StatusCode;
-- EXPLAIN SELECT COUNT(ID), StatusCode, RSsID FROM cdr WHERE CDRTime BETWEEN (UNIX_TIMESTAMP() - 3600) * 1000
--   AND UNIX_TIMESTAMP() * 1000 AND CDRType IN ('OUT_SUBMIT', 'OUT_DELI_REP') GROUP BY RSsID, StatusCode;
-- EXPLAIN DELETE FROM cdr WHERE CDRTime < (UNIX_TIMESTAMP() - 3600) * 1000 LIMIT 10000;
-- EXPLAIN SELECT StatusCode FROM cdr GROUP BY StatusCode;
-- EXPLAIN SELECT ID, InMsgID, StatusCode FROM cdr WHERE CDRType = 'OUT_SUBMIT' AND InMsgID IN ('a', 'b');
-- EXPLAIN UPDATE sms_cdr_info SET status = 2 WHERE msg_id = 'x' AND msisdn = 'y';
-- EXPLAIN SELECT COUNT(file_lines) FROM sms_file_info WHERE ssid = 1 AND start_time BETWEEN 0 AND 1;

-- Back: 1A  ALTER TABLE cdr ENGINE = MyISAM, DROP INDEX idx_cdr_tm_type_o, ... (or keep InnoDB, drop only indexes);
--       1B  RENAME TABLE cdr TO cdr_new_20261209, cdr_old_20261209 TO cdr;
--       2/3 ALTER TABLE ... DROP PRIMARY KEY, ADD INDEX `Index 1` (`id`), DROP INDEX ...;
