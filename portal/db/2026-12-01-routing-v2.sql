-- 新版路由页面（docs/Portal新版路由页面设计.md 4.2）：编辑中的规则、号码规则的号码、发布记录
-- 旧表 routing_info、op_routing_info 不动，新页面不再读写

CREATE TABLE IF NOT EXISTS routing_rule (
  id                   INT AUTO_INCREMENT PRIMARY KEY,
  gateway              VARCHAR(32)   NOT NULL DEFAULT '' COMMENT '网关：customer_info.site；只有一套网关时为空（2026-12-10，docs/Portal路由页面多网关设计.md）',
  file_name            VARCHAR(64)   NOT NULL COMMENT '文件名去掉 _routingInfo.cfg：客户名、{业务类型}_default，或号码文件 {客户}_num',
  ossid                INT           NOT NULL COMMENT '客户 ssid；默认路由文件为 0',
  layer                VARCHAR(8)    NOT NULL COMMENT 'sec / number / op / main',
  level                TINYINT       NOT NULL COMMENT '0 主路由，1～10 备份',
  group_keys           TEXT          NULL     COMMENT '前缀 / 运营商 id，; 分隔；号码层为空，号码在 routing_rule_number',
  priority             TINYINT       NOT NULL COMMENT '1～100',
  relay                VARCHAR(512)  NOT NULL COMMENT '通道名：V1 | V1:70,V2:30 | V1,V2',
  sender               VARCHAR(1024) NULL,
  keyword_id           VARCHAR(512)  NULL,
  exclude_sender       VARCHAR(1024) NULL,
  exclude_keyword_id   VARCHAR(512)  NULL,
  exclude_phone_prefix VARCHAR(1024) NULL,
  template_id          VARCHAR(64)   NULL,
  template_by_sender   TINYINT       NOT NULL DEFAULT 0,
  remark               VARCHAR(256)  NULL     COMMENT '生成文件时写成规则上一行的 # 注释',
  status               TINYINT       NOT NULL COMMENT '0 已发布；1 修改待发布；2 新增待发布；3 删除待发布',
  published            TEXT          NULL     COMMENT 'status=1 时修改前（已发布）的内容 JSON',
  updated_by           VARCHAR(64)   NULL,
  updated_at           DATETIME      NULL,
  KEY idx_file (file_name),
  KEY idx_gateway_file (gateway, file_name),
  KEY idx_ossid (ossid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS routing_rule_number (
  rule_id    INT         NOT NULL,
  number     VARCHAR(32) NOT NULL COMMENT '去掉 + 的纯数字',
  file_name  VARCHAR(64) NOT NULL COMMENT '冗余：按文件查重、按号码搜索',
  PRIMARY KEY (rule_id, number),
  KEY idx_number (number),
  KEY idx_file_number (file_name, number)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS routing_publish (
  id            INT AUTO_INCREMENT PRIMARY KEY,
  gateway       VARCHAR(32) NOT NULL DEFAULT '' COMMENT '网关：customer_info.site；只有一套网关时为空（2026-12-10）',
  file_name     VARCHAR(64) NOT NULL,
  ossid         INT         NOT NULL,
  file_text     MEDIUMTEXT  NOT NULL COMMENT '这次发布的完整文件',
  file_md5      CHAR(32)    NOT NULL,
  base_md5      CHAR(32)    NULL     COMMENT '发布前网关在用的内容（规范化后）',
  result        VARCHAR(16) NULL     COMMENT 'running / ok / failed / timeout',
  detail        TEXT        NULL     COMMENT '每个 Core 的加载结果、失败原因、覆盖手工修改的确认',
  published_by  VARCHAR(64) NULL,
  published_at  DATETIME    NULL,
  KEY idx_file (file_name, published_at),
  KEY idx_gateway_file (gateway, file_name, published_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
