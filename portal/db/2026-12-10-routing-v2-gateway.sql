-- The routing page with several gateways (docs/Portal路由页面多网关设计.md 2.3): routing_rule and routing_publish get the
-- column gateway (customer_info.site of the gateway; '' while there is one gateway, routing.v2.gateways not set).
-- Run before the new Portal starts, also with one gateway: the code writes and filters this column.
-- A database made from 2026-12-01-routing-v2.sql after 2026-12-10 has it already (the ALTERs then fail with
-- "Duplicate column name": leave them out).

-- 1. The column and the indexes
ALTER TABLE routing_rule
  ADD COLUMN gateway VARCHAR(32) NOT NULL DEFAULT '' COMMENT '网关：customer_info.site；只有一套网关时为空' AFTER id,
  ADD KEY idx_gateway_file (gateway, file_name);
ALTER TABLE routing_publish
  ADD COLUMN gateway VARCHAR(32) NOT NULL DEFAULT '' COMMENT '网关：customer_info.site；只有一套网关时为空' AFTER id,
  ADD KEY idx_gateway_file (gateway, file_name, published_at);

-- 2. Later, when routing.v2.gateways is set (one gateway → several): the rows of before (gateway '') to their gateway.
--    Customer files and number files ({customer}_num) by customer_info.site:
-- UPDATE routing_rule r JOIN customer_info c
--     ON c.customer_name = IF(r.file_name LIKE '%\_num', LEFT(r.file_name, CHAR_LENGTH(r.file_name) - 4), r.file_name)
--    AND c.role <> 'vendor' AND c.site <> ''
--    SET r.gateway = TRIM(c.site)
--  WHERE r.gateway = '' AND r.file_name NOT LIKE '%\_default';
-- UPDATE routing_publish r JOIN customer_info c
--     ON c.customer_name = IF(r.file_name LIKE '%\_num', LEFT(r.file_name, CHAR_LENGTH(r.file_name) - 4), r.file_name)
--    AND c.role <> 'vendor' AND c.site <> ''
--    SET r.gateway = TRIM(c.site)
--  WHERE r.gateway = '' AND r.file_name NOT LIKE '%\_default';
--    Default files ({service type}_default): to the gateway they belong to, by hand, e.g.
-- UPDATE routing_rule    SET gateway = 'POP1' WHERE gateway = '' AND file_name LIKE '%\_default';
-- UPDATE routing_publish SET gateway = 'POP1' WHERE gateway = '' AND file_name LIKE '%\_default';
--    What is left without a gateway (Portal also logs a WARN at start):
-- SELECT file_name, COUNT(*) FROM routing_rule WHERE gateway = '' GROUP BY file_name;
--
-- Back: the column may stay (the old code does not read it). To drop it:
-- ALTER TABLE routing_rule DROP KEY idx_gateway_file, DROP COLUMN gateway;
-- ALTER TABLE routing_publish DROP KEY idx_gateway_file, DROP COLUMN gateway;
