SET NAMES utf8mb4;

-- 后台账号独立期限；已有账号保持原先的 2099 年默认展示，不影响当前登录。
SET @lucky5_user_expiration_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='system_users' AND column_name='expire_time')=0,
  'ALTER TABLE `system_users` ADD COLUMN `expire_time` datetime NOT NULL DEFAULT ''2099-12-31 23:59:59'' COMMENT ''后台账号到期时间'' AFTER `status`',
  'SELECT 1'
);
PREPARE lucky5_user_expiration_stmt FROM @lucky5_user_expiration_ddl;
EXECUTE lucky5_user_expiration_stmt;
DEALLOCATE PREPARE lucky5_user_expiration_stmt;

CREATE TABLE IF NOT EXISTS `lucky5_config` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `room_name` varchar(100) NOT NULL DEFAULT '幸运5',
  `close_time` varchar(20) NOT NULL DEFAULT '', `settle_delay` int NOT NULL DEFAULT 0,
  `min_deposit` decimal(18,2) NOT NULL DEFAULT 0, `max_deposit` decimal(18,2) NOT NULL DEFAULT 0,
  `announcement` varchar(1000) NOT NULL DEFAULT '', `service_url` varchar(500) NOT NULL DEFAULT '',
  `chat_url` varchar(500) NOT NULL DEFAULT '', `upstream_url` varchar(500) NOT NULL DEFAULT '',
  `upstream_account` varchar(100) NOT NULL DEFAULT '', `market_password_encrypted` varchar(1000) NOT NULL DEFAULT '',
  `alert_value` decimal(18,2) NOT NULL DEFAULT 0, `boss_mode` bit(1) NOT NULL DEFAULT b'0',
  `play_type` tinyint NOT NULL DEFAULT 2, `use_proxy` bit(1) NOT NULL DEFAULT b'1',
  `default_normal_rebate_rate` decimal(8,4) NOT NULL DEFAULT 0,
  `default_lhh_rebate_rate` decimal(8,4) NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_config_user` (`tenant_id`,`user_id`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 配置';

CREATE TABLE IF NOT EXISTS `lucky5_owner_initialization` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL,
  `first_source` varchar(20) NOT NULL, `last_source` varchar(20) NOT NULL,
  `initialization_count` int NOT NULL DEFAULT 1, `schema_version` int NOT NULL DEFAULT 3,
  `first_initialized_at` datetime(6) NOT NULL, `last_initialized_at` datetime(6) NOT NULL,
  `last_operator_user_id` bigint NOT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updater` varchar(64) DEFAULT '', `update_time` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_owner_initialization` (`tenant_id`,`user_id`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 老板账号初始化标记';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_owner_initialization' AND column_name='schema_version')=0,
  'ALTER TABLE `lucky5_owner_initialization` ADD COLUMN `schema_version` int NOT NULL DEFAULT 1 AFTER `initialization_count`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_config' AND column_name='default_normal_rebate_rate')=0,
  'ALTER TABLE `lucky5_config` ADD COLUMN `default_normal_rebate_rate` decimal(8,4) NOT NULL DEFAULT 0 AFTER `use_proxy`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_config' AND column_name='default_lhh_rebate_rate')=0,
  'ALTER TABLE `lucky5_config` ADD COLUMN `default_lhh_rebate_rate` decimal(8,4) NOT NULL DEFAULT 0 AFTER `default_normal_rebate_rate`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

CREATE TABLE IF NOT EXISTS `lucky5_system_state` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `operator_username` varchar(100) NOT NULL DEFAULT '',
  `expire_at` datetime NULL, `room_open` bit(1) NOT NULL DEFAULT b'0', `online` int NOT NULL DEFAULT 0,
  `chima_cleared_at` datetime NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_state_tenant` (`tenant_id`,`user_id`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 运行状态';

CREATE TABLE IF NOT EXISTS `lucky5_market_connection` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `status` varchar(30) NOT NULL DEFAULT '未配置',
  `line_url` varchar(500) NOT NULL DEFAULT '', `display_account` varchar(100) NOT NULL DEFAULT '',
  `balance` decimal(18,2) NULL, `error` varchar(1000) NOT NULL DEFAULT '',
  `last_login_at` datetime NULL, `last_sync_at` datetime NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_market_user` (`tenant_id`,`user_id`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 盘口连接';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_config' AND column_name='user_id')=0,
  'ALTER TABLE `lucky5_config` ADD COLUMN `user_id` bigint NULL AFTER `id`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
UPDATE `lucky5_config` SET `user_id`=1 WHERE `user_id` IS NULL;
ALTER TABLE `lucky5_config` MODIFY COLUMN `user_id` bigint NOT NULL;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema=DATABASE() AND table_name='lucky5_config' AND index_name='uk_lucky5_config_tenant')>0,
  'ALTER TABLE `lucky5_config` DROP INDEX `uk_lucky5_config_tenant`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema=DATABASE() AND table_name='lucky5_config' AND index_name='uk_lucky5_config_user')=0,
  'ALTER TABLE `lucky5_config` ADD UNIQUE KEY `uk_lucky5_config_user` (`tenant_id`,`user_id`,`deleted`)',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_market_connection' AND column_name='user_id')=0,
  'ALTER TABLE `lucky5_market_connection` ADD COLUMN `user_id` bigint NULL AFTER `id`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
UPDATE `lucky5_market_connection` SET `user_id`=1 WHERE `user_id` IS NULL;
ALTER TABLE `lucky5_market_connection` MODIFY COLUMN `user_id` bigint NOT NULL;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema=DATABASE() AND table_name='lucky5_market_connection' AND index_name='uk_lucky5_market_tenant')>0,
  'ALTER TABLE `lucky5_market_connection` DROP INDEX `uk_lucky5_market_tenant`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema=DATABASE() AND table_name='lucky5_market_connection' AND index_name='uk_lucky5_market_user')=0,
  'ALTER TABLE `lucky5_market_connection` ADD UNIQUE KEY `uk_lucky5_market_user` (`tenant_id`,`user_id`,`deleted`)',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

CREATE TABLE IF NOT EXISTS `lucky5_link_config` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `device_id` varchar(100) NOT NULL DEFAULT '',
  `dealer_url` varchar(500) NOT NULL DEFAULT '', `room_url` varchar(500) NOT NULL DEFAULT '',
  `short_url` varchar(500) NOT NULL DEFAULT '', `qr_mode` varchar(50) NOT NULL DEFAULT '',
  `short_url_mode` tinyint NOT NULL DEFAULT 2, `group_link_enabled` bit(1) NOT NULL DEFAULT b'1',
  `private_link_enabled` bit(1) NOT NULL DEFAULT b'0', `default_room_mode` varchar(20) NOT NULL DEFAULT 'GROUP',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_link_tenant` (`tenant_id`,`user_id`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 链接配置';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_link_config' AND column_name='group_link_enabled')=0,
  'ALTER TABLE `lucky5_link_config` ADD COLUMN `group_link_enabled` bit(1) NOT NULL DEFAULT b''1'' AFTER `short_url_mode`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_link_config' AND column_name='private_link_enabled')=0,
  'ALTER TABLE `lucky5_link_config` ADD COLUMN `private_link_enabled` bit(1) NOT NULL DEFAULT b''0'' AFTER `group_link_enabled`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_link_config' AND column_name='default_room_mode')=0,
  'ALTER TABLE `lucky5_link_config` ADD COLUMN `default_room_mode` varchar(20) NOT NULL DEFAULT ''GROUP'' AFTER `private_link_enabled`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
ALTER TABLE `lucky5_link_config` ALTER `private_link_enabled` SET DEFAULT b'0';

CREATE TABLE IF NOT EXISTS `lucky5_chima_config` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `si_zi_xian` decimal(18,2) NOT NULL DEFAULT 0,
  `san_zi_xian` decimal(18,2) NOT NULL DEFAULT 0, `er_zi_xian` decimal(18,2) NOT NULL DEFAULT 0,
  `dan_zi_xian` decimal(18,2) NOT NULL DEFAULT 0, `si_ding_wei` decimal(18,2) NOT NULL DEFAULT 0,
  `san_ding_wei` decimal(18,2) NOT NULL DEFAULT 0, `er_ding_wei` decimal(18,2) NOT NULL DEFAULT 0,
  `yi_ding_wei` decimal(18,2) NOT NULL DEFAULT 0, `yin_kui_max` decimal(18,2) NOT NULL DEFAULT 0,
  `yin_kui_min` decimal(18,2) NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_chima_config_tenant` (`tenant_id`,`user_id`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 吃码配置';

CREATE TABLE IF NOT EXISTS `lucky5_switch_setting` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `setting_key` varchar(80) NOT NULL, `label` varchar(100) NOT NULL,
  `enabled` bit(1) NOT NULL DEFAULT b'0',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_switch` (`tenant_id`,`user_id`,`setting_key`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 开关';

CREATE TABLE IF NOT EXISTS `lucky5_integration` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `integration_key` varchar(50) NOT NULL, `name` varchar(100) NOT NULL,
  `account` varchar(100) NOT NULL DEFAULT '', `group_name` varchar(100) NOT NULL DEFAULT '',
  `status` varchar(30) NOT NULL DEFAULT '未登录',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_integration` (`tenant_id`,`user_id`,`integration_key`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 第三方接入';

CREATE TABLE IF NOT EXISTS `lucky5_odd` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `code` varchar(64) NOT NULL, `play` varchar(100) NOT NULL,
  `item` varchar(100) NOT NULL, `rate` decimal(12,4) NOT NULL DEFAULT 0,
  `secondary_rate` decimal(12,4) NULL, `min_limit` decimal(18,2) NULL, `max_limit` decimal(18,2) NULL,
  `status` varchar(20) NOT NULL DEFAULT '启用',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_odd` (`tenant_id`,`user_id`,`code`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 赔率';

CREATE TABLE IF NOT EXISTS `lucky5_member` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `name` varchar(100) NOT NULL, `balance` decimal(18,2) NOT NULL DEFAULT 0,
  `status` varchar(20) NOT NULL DEFAULT '离线', `partner` varchar(100) NOT NULL DEFAULT '无',
  `normal_rate` decimal(8,4) NOT NULL DEFAULT 0, `lhh_rate` decimal(8,4) NOT NULL DEFAULT 0,
  `partner_normal_rate` decimal(8,4) NOT NULL DEFAULT 0, `partner_lhh_rate` decimal(8,4) NOT NULL DEFAULT 0,
  `tag` varchar(50) NOT NULL DEFAULT '普通', `external_nickname` varchar(100) NOT NULL DEFAULT '',
  `total_bet` decimal(18,2) NOT NULL DEFAULT 0, `profit_loss` decimal(18,2) NOT NULL DEFAULT 0,
  `member_type` varchar(20) NOT NULL DEFAULT 'REAL', `auto_proxy` bit(1) NOT NULL DEFAULT b'0',
  `auto_bet_enabled` bit(1) NOT NULL DEFAULT b'0', `auto_top_up_amount` decimal(18,2) NOT NULL DEFAULT 1000,
  `eat_enabled` bit(1) NOT NULL DEFAULT b'0',
  `searchable` bit(1) NOT NULL DEFAULT b'1', `open_id` varchar(100) NULL, `short_link_code` varchar(20) NULL, `fingerprint` varchar(200) NOT NULL DEFAULT '',
  `private_chat` bit(1) NOT NULL DEFAULT b'0', `web_only` bit(1) NOT NULL DEFAULT b'0',
  `blue_whale_password` varchar(200) NOT NULL DEFAULT '', `avatar` int NOT NULL DEFAULT 1, `avatar_path` varchar(200) NOT NULL DEFAULT '',
  `last_seen_at` datetime(6) NULL, `flow_cleared_at` datetime NULL, `version` int NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_member_name` (`tenant_id`,`user_id`,`name`,`deleted`),
  UNIQUE KEY `uk_lucky5_member_open_id` (`tenant_id`,`open_id`), UNIQUE KEY `uk_lucky5_member_short_link` (`short_link_code`),
  KEY `idx_lucky5_member_tenant` (`tenant_id`,`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 会员';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_member' AND column_name='short_link_code')=0,
  'ALTER TABLE `lucky5_member` ADD COLUMN `short_link_code` varchar(20) NULL AFTER `open_id`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_member' AND column_name='avatar_path')=0,
  'ALTER TABLE `lucky5_member` ADD COLUMN `avatar_path` varchar(200) NOT NULL DEFAULT '''' AFTER `avatar`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema=DATABASE() AND table_name='lucky5_member' AND index_name='uk_lucky5_member_short_link')=0,
  'ALTER TABLE `lucky5_member` ADD UNIQUE KEY `uk_lucky5_member_short_link` (`short_link_code`)',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

CREATE TABLE IF NOT EXISTS `lucky5_amount_record` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `member_id` varchar(64) NOT NULL, `member_name` varchar(100) NOT NULL,
  `type` varchar(20) NOT NULL, `amount` decimal(18,2) NOT NULL, `status` varchar(20) NOT NULL,
  `record_source` varchar(30) NOT NULL DEFAULT 'PLAYER', `remark` varchar(500) NOT NULL DEFAULT '',
  `audited_at` datetime NULL, `audited_by` varchar(100) NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_lucky5_amount_status` (`tenant_id`,`user_id`,`status`,`create_time`),
  KEY `idx_lucky5_amount_member` (`tenant_id`,`user_id`,`member_id`),
  KEY `idx_lucky5_amount_member_time` (`tenant_id`,`user_id`,`member_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 上下分记录';

CREATE TABLE IF NOT EXISTS `lucky5_balance_ledger` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `member_id` varchar(64) NOT NULL,
  `member_name` varchar(100) NOT NULL, `business_type` varchar(40) NOT NULL, `business_id` varchar(100) NOT NULL,
  `direction` varchar(10) NOT NULL, `amount` decimal(18,2) NOT NULL,
  `balance_before` decimal(18,2) NOT NULL, `balance_after` decimal(18,2) NOT NULL,
  `actor` varchar(100) NOT NULL DEFAULT '', `remark` mediumtext NOT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  `updater` varchar(64) DEFAULT '', `update_time` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_lucky5_balance_business` (`tenant_id`,`user_id`,`member_id`,`business_type`,`business_id`),
  KEY `idx_lucky5_balance_member` (`tenant_id`,`user_id`,`member_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 会员资金流水';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_balance_ledger'
     AND column_name='remark' AND data_type='mediumtext')=0,
  'ALTER TABLE `lucky5_balance_ledger` MODIFY COLUMN `remark` mediumtext NOT NULL',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

ALTER TABLE `lucky5_balance_ledger`
  MODIFY COLUMN `create_time` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  MODIFY COLUMN `update_time` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6);

CREATE TABLE IF NOT EXISTS `lucky5_order` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `member_id` varchar(64) NOT NULL, `member_name` varchar(100) NOT NULL,
  `period` varchar(40) NOT NULL, `content` varchar(2000) NOT NULL, `amount` decimal(18,2) NOT NULL,
  `normal_bet_amount` decimal(18,2) NULL, `dragon_bet_amount` decimal(18,2) NULL,
  `win` decimal(18,2) NOT NULL DEFAULT 0, `status` varchar(30) NOT NULL, `source` varchar(30) NOT NULL DEFAULT '网页群',
  `order_type` varchar(30) NOT NULL DEFAULT 'PLAYER', `follow_id` varchar(64) NULL,
  `delivery_mode` varchar(30) NOT NULL DEFAULT 'LOCAL_ONLY', `market_status` varchar(30) NOT NULL DEFAULT 'NOT_REQUIRED',
  `market_order_id` mediumtext NOT NULL, `market_error` varchar(1000) NOT NULL DEFAULT '',
  `market_attempts` int NOT NULL DEFAULT 0, `item_count` int NOT NULL DEFAULT 0,
  `period_sequence` int NOT NULL DEFAULT 0, `version` int NOT NULL DEFAULT 0,
  `settled_at` datetime NULL, `cancelled_at` datetime NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_order_sequence` (`tenant_id`,`user_id`,`period`,`period_sequence`),
  KEY `idx_lucky5_order_period` (`tenant_id`,`user_id`,`period`,`status`), KEY `idx_lucky5_order_member` (`tenant_id`,`user_id`,`member_id`),
  KEY `idx_lucky5_order_member_time` (`tenant_id`,`user_id`,`member_id`,`create_time`),
  KEY `idx_lucky5_order_recent` (`tenant_id`,`user_id`,`deleted`,`create_time`,`id`),
  KEY `idx_lucky5_order_rebate_recent` (`tenant_id`,`user_id`,`deleted`,`status`,`order_type`,`create_time`,`id`),
  KEY `idx_lucky5_order_period_summary` (`tenant_id`,`user_id`,`period`,`deleted`,`create_time`,`id`),
  KEY `idx_lucky5_order_follow` (`tenant_id`,`user_id`,`follow_id`,`period`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 订单';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_order' AND column_name='follow_id')=0,
  'ALTER TABLE `lucky5_order` ADD COLUMN `follow_id` varchar(64) NULL AFTER `order_type`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_order' AND column_name='normal_bet_amount')=0,
  'ALTER TABLE `lucky5_order` ADD COLUMN `normal_bet_amount` decimal(18,2) NULL AFTER `amount`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_order' AND column_name='dragon_bet_amount')=0,
  'ALTER TABLE `lucky5_order` ADD COLUMN `dragon_bet_amount` decimal(18,2) NULL AFTER `normal_bet_amount`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='lucky5_order' AND index_name='idx_lucky5_order_follow')=0,
  'ALTER TABLE `lucky5_order` ADD KEY `idx_lucky5_order_follow` (`tenant_id`,`user_id`,`follow_id`,`period`)', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='lucky5_order' AND index_name='idx_lucky5_order_recent')=0,
  'ALTER TABLE `lucky5_order` ADD KEY `idx_lucky5_order_recent` (`tenant_id`,`user_id`,`deleted`,`create_time`,`id`)', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='lucky5_order' AND index_name='idx_lucky5_order_rebate_recent')=0,
  'ALTER TABLE `lucky5_order` ADD KEY `idx_lucky5_order_rebate_recent` (`tenant_id`,`user_id`,`deleted`,`status`,`order_type`,`create_time`,`id`)', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_order' AND column_name='item_count')=0,
  'ALTER TABLE `lucky5_order` ADD COLUMN `item_count` int NOT NULL DEFAULT 0 AFTER `market_attempts`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

CREATE TABLE IF NOT EXISTS `lucky5_bet_item` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `order_id` varchar(64) NOT NULL, `play` varchar(100) NOT NULL,
  `selection` varchar(100) NOT NULL, `snapshot_json` mediumtext NULL, `amount` decimal(18,2) NOT NULL, `odds` decimal(12,4) NOT NULL,
  `won` bit(1) NULL, `payout` decimal(18,2) NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_lucky5_bet_order` (`tenant_id`,`user_id`,`order_id`),
  KEY `idx_lucky5_bet_selection` (`tenant_id`,`user_id`,`play`,`selection`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 拆分注项';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_bet_item' AND column_name='snapshot_json')=0,
  'ALTER TABLE `lucky5_bet_item` ADD COLUMN `snapshot_json` mediumtext NULL AFTER `selection`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

CREATE TABLE IF NOT EXISTS `lucky5_market_route_item` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `order_id` varchar(64) NOT NULL,
  `bet_item_id` varchar(64) NOT NULL, `period` varchar(40) NOT NULL, `play` varchar(100) NOT NULL,
  `selection` varchar(100) NOT NULL, `snapshot_json` mediumtext NULL, `route_type` varchar(30) NOT NULL,
  `local_amount` decimal(18,2) NOT NULL DEFAULT 0, `market_amount` decimal(18,2) NOT NULL DEFAULT 0,
  `odds` decimal(12,4) NOT NULL DEFAULT 0, `local_payout` decimal(18,2) NOT NULL DEFAULT 0,
  `market_guid` varchar(64) NOT NULL, `market_bet_id` varchar(100) NOT NULL DEFAULT '',
  `market_cancel_references_json` mediumtext NULL,
  `market_serial_no` varchar(100) NOT NULL DEFAULT '', `market_bet_count` int NOT NULL DEFAULT 0,
  `market_odds` decimal(12,4) NOT NULL DEFAULT 0, `status` varchar(30) NOT NULL DEFAULT 'PENDING',
  `attempts` int NOT NULL DEFAULT 0, `last_error` varchar(1000) NOT NULL DEFAULT '',
  `next_retry_at` datetime NULL, `submitted_at` datetime NULL, `confirmed_at` datetime NULL,
  `settled_at` datetime NULL, `cancelled_at` datetime NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_market_route_bet` (`tenant_id`,`user_id`,`order_id`,`bet_item_id`),
  KEY `idx_lucky5_market_route_guid` (`tenant_id`,`user_id`,`market_guid`),
  KEY `idx_lucky5_market_route_dispatch` (`tenant_id`,`user_id`,`status`,`next_retry_at`),
  KEY `idx_lucky5_market_route_period` (`tenant_id`,`user_id`,`period`,`play`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 真实盘口资金路由及派发状态';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_market_route_item' AND column_name='snapshot_json')=0,
  'ALTER TABLE `lucky5_market_route_item` ADD COLUMN `snapshot_json` mediumtext NULL AFTER `selection`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema=DATABASE() AND table_name='lucky5_market_route_item'
     AND index_name='uk_lucky5_market_route_guid')>0,
  'ALTER TABLE `lucky5_market_route_item` DROP INDEX `uk_lucky5_market_route_guid`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema=DATABASE() AND table_name='lucky5_market_route_item'
     AND index_name='idx_lucky5_market_route_guid')=0,
  'ALTER TABLE `lucky5_market_route_item` ADD KEY `idx_lucky5_market_route_guid` (`tenant_id`,`user_id`,`market_guid`)',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

CREATE TABLE IF NOT EXISTS `lucky5_draw` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `period` varchar(40) NOT NULL, `result` varchar(100) NOT NULL,
  `big_small` varchar(20) NOT NULL DEFAULT '', `odd_even` varchar(20) NOT NULL DEFAULT '',
  `dragon_tiger` varchar(20) NOT NULL DEFAULT '', `status` varchar(30) NOT NULL DEFAULT '已开奖', `settled_at` datetime NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_draw_period` (`tenant_id`,`user_id`,`period`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 开奖记录';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_draw' AND column_name='draw_time')=0,
  'ALTER TABLE `lucky5_draw` ADD COLUMN `draw_time` datetime NULL AFTER `status`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_draw'
     AND column_name='settled_at' AND is_nullable='NO')>0,
  'ALTER TABLE `lucky5_draw` MODIFY COLUMN `settled_at` datetime NULL',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

CREATE TABLE IF NOT EXISTS `lucky5_issue` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `period` varchar(40) NOT NULL, `status` varchar(30) NOT NULL,
  `market_status` int NULL, `remaining_seconds` int NOT NULL DEFAULT 0, `server_time` datetime NULL,
  `source_observed_at` datetime(3) NULL,
  `next_period` varchar(40) NOT NULL DEFAULT '', `opened_at` datetime NULL, `closed_at` datetime NULL,
  `draw_time` datetime NULL, `draw_updated_at` datetime NULL, `result` varchar(100) NOT NULL DEFAULT '',
  `draw_confirmations` int NOT NULL DEFAULT 0, `draw_first_seen_at` datetime NULL,
  `source` varchar(50) NOT NULL DEFAULT '盘口', `raw_snapshot` json NULL, `error` varchar(1000) NOT NULL DEFAULT '',
  `settlement_started_at` datetime NULL, `settled_at` datetime NULL, `order_sequence` int NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_issue_period` (`tenant_id`,`user_id`,`period`,`deleted`),
  KEY `idx_lucky5_issue_status` (`tenant_id`,`user_id`,`status`,`update_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 期号';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_issue' AND column_name='source_observed_at')=0,
  'ALTER TABLE `lucky5_issue` ADD COLUMN `source_observed_at` datetime(3) NULL AFTER `server_time`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_issue' AND column_name='draw_confirmations')=0,
  'ALTER TABLE `lucky5_issue` ADD COLUMN `draw_confirmations` int NOT NULL DEFAULT 0 AFTER `result`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_issue' AND column_name='draw_first_seen_at')=0,
  'ALTER TABLE `lucky5_issue` ADD COLUMN `draw_first_seen_at` datetime NULL AFTER `draw_confirmations`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

CREATE TABLE IF NOT EXISTS `lucky5_issue_transition` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `legacy_id` bigint NULL, `period` varchar(40) NOT NULL,
  `from_status` varchar(30) NOT NULL, `to_status` varchar(30) NOT NULL, `source` varchar(50) NOT NULL,
  `detail` json NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_issue_transition_legacy` (`tenant_id`,`user_id`,`legacy_id`),
  KEY `idx_lucky5_issue_transition` (`tenant_id`,`user_id`,`period`,`create_time`),
  KEY `idx_lucky5_issue_transition_status_time` (`tenant_id`,`user_id`,`to_status`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 期号流转';

SET @lucky5_ddl = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE()
  AND table_name='lucky5_issue_transition' AND index_name='idx_lucky5_issue_transition_status_time')=0,
  'ALTER TABLE `lucky5_issue_transition` ADD KEY `idx_lucky5_issue_transition_status_time` (`tenant_id`,`user_id`,`to_status`,`create_time`)', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

CREATE TABLE IF NOT EXISTS `lucky5_preset_order` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `member` varchar(100) NOT NULL DEFAULT '', `content` varchar(2000) NOT NULL,
  `enabled` bit(1) NOT NULL DEFAULT b'1',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_lucky5_preset_enabled` (`tenant_id`,`user_id`,`enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 预设订单';

CREATE TABLE IF NOT EXISTS `lucky5_quick_command` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `label` varchar(100) NOT NULL, `content` varchar(1000) NOT NULL,
  `sort` int NOT NULL DEFAULT 0, `enabled` bit(1) NOT NULL DEFAULT b'1',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_lucky5_quick_sort` (`tenant_id`,`user_id`,`enabled`,`sort`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 快捷指令';

CREATE TABLE IF NOT EXISTS `lucky5_follow_order` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `source` varchar(100) NOT NULL, `target` varchar(2000) NOT NULL,
  `ratio` decimal(8,4) NOT NULL, `enabled` bit(1) NOT NULL DEFAULT b'1',
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_lucky5_follow_enabled` (`tenant_id`,`user_id`,`enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 跟单';

ALTER TABLE `lucky5_follow_order` MODIFY COLUMN `target` varchar(2000) NOT NULL;

CREATE TABLE IF NOT EXISTS `lucky5_operation_log` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `legacy_id` bigint NULL, `legacy_user_id` varchar(64) NULL,
  `operator` varchar(100) NOT NULL, `member` varchar(100) NOT NULL DEFAULT '', `action` varchar(1000) NOT NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_operation_legacy` (`tenant_id`,`user_id`,`legacy_id`),
  KEY `idx_lucky5_operation_time` (`tenant_id`,`user_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 会员操作日志';

CREATE TABLE IF NOT EXISTS `lucky5_message` (
  `id` bigint NOT NULL AUTO_INCREMENT, `user_id` bigint NOT NULL, `legacy_id` bigint NULL, `channel` varchar(50) NOT NULL,
  `member_id` varchar(64) NULL, `member` varchar(100) NOT NULL DEFAULT '', `period` varchar(40) NOT NULL DEFAULT '', `content` varchar(2000) NOT NULL,
  `status` varchar(30) NOT NULL, `order_id` varchar(64) NULL, `external_id` varchar(100) NULL,
  `error` varchar(1000) NOT NULL DEFAULT '', `command_type` varchar(50) NOT NULL DEFAULT '',
  `message_type` varchar(30) NOT NULL DEFAULT 'PLAYER', `reply` mediumtext NOT NULL,
  `draw_image` mediumtext NULL,
  `display_robot` tinyint GENERATED ALWAYS AS (
    IF(CHAR_LENGTH(TRIM(`reply`)) > 0 OR `command_type` IN ('DRAW','DRAW_RESULT','LOTTERY_RESULT'), 1, 0)
  ) VIRTUAL,
  `display_member` tinyint GENERATED ALWAYS AS (
    IF(CHAR_LENGTH(TRIM(`content`)) > 0 AND `command_type` NOT IN ('DRAW','DRAW_RESULT','LOTTERY_RESULT'), 1, 0)
  ) VIRTUAL,
  `processed_at` datetime NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_message_legacy` (`tenant_id`,`user_id`,`legacy_id`),
  UNIQUE KEY `uk_lucky5_message_external` (`tenant_id`,`user_id`,`external_id`), KEY `idx_lucky5_message_time` (`tenant_id`,`user_id`,`channel`,`create_time`),
  KEY `idx_lucky5_message_display_page` (`tenant_id`,`user_id`,`deleted`,`create_time`,`id`),
  KEY `idx_lucky5_message_display_count` (`tenant_id`,`user_id`,`deleted`,`display_robot`,`display_member`,`period`),
  KEY `idx_lucky5_message_order` (`tenant_id`,`user_id`,`order_id`,`deleted`),
  KEY `idx_lucky5_message_period_command` (`tenant_id`,`user_id`,`period`,`command_type`,`deleted`),
  KEY `idx_lucky5_message_member_time` (`tenant_id`,`user_id`,`member_id`,`channel`,`create_time`),
  KEY `idx_lucky5_message_legacy_member_time` (`tenant_id`,`user_id`,`member`,`channel`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 消息';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE()
   AND table_name='lucky5_message' AND column_name='display_robot')=0,
  'ALTER TABLE `lucky5_message` ADD COLUMN `display_robot` tinyint GENERATED ALWAYS AS (IF(CHAR_LENGTH(TRIM(`reply`)) > 0 OR `command_type` IN (''DRAW'',''DRAW_RESULT'',''LOTTERY_RESULT''), 1, 0)) VIRTUAL AFTER `draw_image`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE()
   AND table_name='lucky5_message' AND column_name='display_member')=0,
  'ALTER TABLE `lucky5_message` ADD COLUMN `display_member` tinyint GENERATED ALWAYS AS (IF(CHAR_LENGTH(TRIM(`content`)) > 0 AND `command_type` NOT IN (''DRAW'',''DRAW_RESULT'',''LOTTERY_RESULT''), 1, 0)) VIRTUAL AFTER `display_robot`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE()
   AND table_name='lucky5_message' AND index_name='idx_lucky5_message_display_count')=0,
  'ALTER TABLE `lucky5_message` ADD KEY `idx_lucky5_message_display_count` (`tenant_id`,`user_id`,`deleted`,`display_robot`,`display_member`,`period`)',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

-- A formal draw must remain part of the room timeline. Backfill one idempotent robot event for each settled draw
-- so historical room loading can render the same draw card after a refresh.
INSERT INTO `lucky5_message`
  (`user_id`,`channel`,`member_id`,`member`,`period`,`content`,`status`,`external_id`,`error`,`command_type`,
   `message_type`,`reply`,`processed_at`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT d.`user_id`, '网页群', NULL, '', d.`period`, REPLACE(d.`result`, ',', ''), '已开奖', CONCAT('draw-result:', d.`period`), '', 'DRAW_RESULT',
       'PLAYER', CONCAT('^^--| ', RIGHT(d.`period`, 3), '期开奖结果-',
         SUBSTRING(REPLACE(d.`result`, ',', ''), 1, 1), '|', SUBSTRING(REPLACE(d.`result`, ',', ''), 2, 1), '|',
         SUBSTRING(REPLACE(d.`result`, ',', ''), 3, 1), '|', SUBSTRING(REPLACE(d.`result`, ',', ''), 4, 1), '|',
         SUBSTRING(REPLACE(d.`result`, ',', ''), 5, 1), '|',
         CASE WHEN SUBSTRING(REPLACE(d.`result`, ',', ''), 1, 1) = SUBSTRING(REPLACE(d.`result`, ',', ''), 4, 1) THEN '和'
              WHEN SUBSTRING(REPLACE(d.`result`, ',', ''), 1, 1) > SUBSTRING(REPLACE(d.`result`, ',', ''), 4, 1) THEN '龙' ELSE '虎' END),
       d.`settled_at`, 'system', COALESCE(d.`settled_at`, d.`create_time`, NOW()), 'system',
       COALESCE(d.`settled_at`, d.`create_time`, NOW()), b'0', d.`tenant_id`
FROM `lucky5_draw` d
LEFT JOIN `lucky5_message` m
  ON m.`tenant_id` = d.`tenant_id` AND m.`user_id` = d.`user_id`
  AND m.`external_id` = CONCAT('draw-result:', d.`period`) AND m.`deleted` = b'0'
WHERE REPLACE(d.`result`, ',', '') REGEXP '^[0-9]{5}$' AND REPLACE(d.`result`, ',', '') <> '00000' AND m.`id` IS NULL;

UPDATE `lucky5_message` m
JOIN `lucky5_draw` d ON d.`tenant_id` = m.`tenant_id` AND d.`user_id` = m.`user_id` AND d.`period` = m.`period`
SET m.`content` = REPLACE(d.`result`, ',', ''),
    m.`reply` = CONCAT('^^--| ', RIGHT(d.`period`, 3), '期开奖结果-',
      SUBSTRING(REPLACE(d.`result`, ',', ''), 1, 1), '|', SUBSTRING(REPLACE(d.`result`, ',', ''), 2, 1), '|',
      SUBSTRING(REPLACE(d.`result`, ',', ''), 3, 1), '|', SUBSTRING(REPLACE(d.`result`, ',', ''), 4, 1), '|',
      SUBSTRING(REPLACE(d.`result`, ',', ''), 5, 1), '|',
      CASE WHEN SUBSTRING(REPLACE(d.`result`, ',', ''), 1, 1) = SUBSTRING(REPLACE(d.`result`, ',', ''), 4, 1) THEN '和'
           WHEN SUBSTRING(REPLACE(d.`result`, ',', ''), 1, 1) > SUBSTRING(REPLACE(d.`result`, ',', ''), 4, 1) THEN '龙' ELSE '虎' END)
WHERE m.`command_type` = 'DRAW_RESULT' AND REPLACE(d.`result`, ',', '') REGEXP '^[0-9]{5}$';

-- Existing installations keep their data volume. Add the polling indexes idempotently as well.
SET @lucky5_ddl = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE()
  AND table_name='lucky5_order' AND index_name='idx_lucky5_order_member_time')=0,
  'ALTER TABLE `lucky5_order` ADD KEY `idx_lucky5_order_member_time` (`tenant_id`,`user_id`,`member_id`,`create_time`)', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE()
  AND table_name='lucky5_amount_record' AND index_name='idx_lucky5_amount_member_time')=0,
  'ALTER TABLE `lucky5_amount_record` ADD KEY `idx_lucky5_amount_member_time` (`tenant_id`,`user_id`,`member_id`,`create_time`)', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE()
  AND table_name='lucky5_message' AND index_name='idx_lucky5_message_member_time')=0,
  'ALTER TABLE `lucky5_message` ADD KEY `idx_lucky5_message_member_time` (`tenant_id`,`user_id`,`member_id`,`channel`,`create_time`)', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE()
  AND table_name='lucky5_message' AND index_name='idx_lucky5_message_order')=0,
  'ALTER TABLE `lucky5_message` ADD KEY `idx_lucky5_message_order` (`tenant_id`,`user_id`,`order_id`,`deleted`)', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE()
  AND table_name='lucky5_message' AND index_name='idx_lucky5_message_legacy_member_time')=0,
  'ALTER TABLE `lucky5_message` ADD KEY `idx_lucky5_message_legacy_member_time` (`tenant_id`,`user_id`,`member`,`channel`,`create_time`)', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

CREATE TABLE IF NOT EXISTS `lucky5_rebate_record` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `member_id` varchar(64) NOT NULL, `normal_bet` decimal(18,2) NOT NULL DEFAULT 0,
  `dragon_bet` decimal(18,2) NOT NULL DEFAULT 0, `normal_amount` decimal(18,2) NOT NULL DEFAULT 0,
  `dragon_amount` decimal(18,2) NOT NULL DEFAULT 0, `partner_member_id` varchar(64) NULL,
  `partner_normal_amount` decimal(18,2) NOT NULL DEFAULT 0, `partner_dragon_amount` decimal(18,2) NOT NULL DEFAULT 0,
  `partner_total_amount` decimal(18,2) NOT NULL DEFAULT 0, `total_amount` decimal(18,2) NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), KEY `idx_lucky5_rebate_member` (`tenant_id`,`user_id`,`member_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 返水记录';

CREATE TABLE IF NOT EXISTS `lucky5_chima_record` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `member_id` varchar(64) NOT NULL, `fake_amount` decimal(18,2) NOT NULL DEFAULT 0,
  `total_win` decimal(18,2) NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`), UNIQUE KEY `uk_lucky5_chima_member` (`tenant_id`,`user_id`,`member_id`,`deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 吃码记录';

CREATE TABLE IF NOT EXISTS `lucky5_auto_proxy_execution` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `member_id` varchar(64) NOT NULL,
  `member_name` varchar(100) NOT NULL, `period` varchar(40) NOT NULL, `status` varchar(30) NOT NULL,
  `preset_order_id` varchar(64) NULL, `content` varchar(2000) NOT NULL DEFAULT '',
  `required_amount` decimal(18,2) NOT NULL DEFAULT 0, `top_up_amount` decimal(18,2) NOT NULL DEFAULT 0,
  `order_id` varchar(64) NULL, `error` varchar(1000) NOT NULL DEFAULT '', `attempt_count` int NOT NULL DEFAULT 0,
  `scheduled_at` datetime NOT NULL, `started_at` datetime NULL, `completed_at` datetime NULL, `version` int NOT NULL DEFAULT 0,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_lucky5_auto_proxy_period` (`tenant_id`,`user_id`,`member_id`,`period`,`deleted`),
  KEY `idx_lucky5_auto_proxy_due` (`status`,`scheduled_at`),
  KEY `idx_lucky5_auto_proxy_owner` (`tenant_id`,`user_id`,`period`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 自动托执行任务';

-- 玩家真实跟单与自动托、后台跟单配置相互独立。每个绑定每期最多执行一次。
CREATE TABLE IF NOT EXISTS `lucky5_player_follow` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `member_id` varchar(64) NOT NULL,
  `channel` varchar(50) NOT NULL, `source_order_id` varchar(64) NOT NULL,
  `source_period` varchar(40) NOT NULL, `content` varchar(2000) NOT NULL,
  `enabled` bit(1) NOT NULL DEFAULT b'1', `stopped_at` datetime NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_lucky5_player_follow_active` (`tenant_id`,`user_id`,`enabled`,`member_id`,`channel`),
  KEY `idx_lucky5_player_follow_source` (`tenant_id`,`user_id`,`member_id`,`channel`,`source_order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 玩家固定指令跟单';

CREATE TABLE IF NOT EXISTS `lucky5_player_follow_execution` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `follow_id` varchar(64) NOT NULL,
  `member_id` varchar(64) NOT NULL, `period` varchar(40) NOT NULL,
  `status` varchar(30) NOT NULL, `order_id` varchar(64) NULL,
  `error` varchar(1000) NOT NULL DEFAULT '', `next_attempt_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `completed_at` datetime NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_lucky5_player_follow_period` (`tenant_id`,`user_id`,`follow_id`,`period`,`deleted`),
  KEY `idx_lucky5_player_follow_retry` (`status`,`next_attempt_at`,`create_time`),
  KEY `idx_lucky5_player_follow_owner` (`tenant_id`,`user_id`,`member_id`,`period`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 玩家跟单每期执行';

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_player_follow_execution' AND column_name='next_attempt_at')=0,
  'ALTER TABLE `lucky5_player_follow_execution` ADD COLUMN `next_attempt_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP AFTER `error`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='lucky5_player_follow_execution' AND index_name='idx_lucky5_player_follow_retry')=0,
  'ALTER TABLE `lucky5_player_follow_execution` ADD KEY `idx_lucky5_player_follow_retry` (`status`,`next_attempt_at`,`create_time`)', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

-- 自动托模型兼容已初始化数据库；所有语句均可安全重复执行。
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_member' AND column_name='member_type')=0,
  'ALTER TABLE `lucky5_member` ADD COLUMN `member_type` varchar(20) NOT NULL DEFAULT ''REAL'' AFTER `profit_loss`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_member' AND column_name='auto_bet_enabled')=0,
  'ALTER TABLE `lucky5_member` ADD COLUMN `auto_bet_enabled` bit(1) NOT NULL DEFAULT b''0'' AFTER `auto_proxy`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_member' AND column_name='auto_top_up_amount')=0,
  'ALTER TABLE `lucky5_member` ADD COLUMN `auto_top_up_amount` decimal(18,2) NOT NULL DEFAULT 1000 AFTER `auto_bet_enabled`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_member' AND column_name='last_seen_at')=0,
  'ALTER TABLE `lucky5_member` ADD COLUMN `last_seen_at` datetime(6) NULL AFTER `avatar`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_order' AND column_name='order_type')=0,
  'ALTER TABLE `lucky5_order` ADD COLUMN `order_type` varchar(30) NOT NULL DEFAULT ''PLAYER'' AFTER `source`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_amount_record' AND column_name='record_source')=0,
  'ALTER TABLE `lucky5_amount_record` ADD COLUMN `record_source` varchar(30) NOT NULL DEFAULT ''PLAYER'' AFTER `status`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_message' AND column_name='message_type')=0,
  'ALTER TABLE `lucky5_message` ADD COLUMN `message_type` varchar(30) NOT NULL DEFAULT ''PLAYER'' AFTER `command_type`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_message' AND column_name='member_id')=0,
  'ALTER TABLE `lucky5_message` ADD COLUMN `member_id` varchar(64) NULL AFTER `channel`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT DATA_TYPE FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_message' AND column_name='reply')<>'mediumtext',
  'ALTER TABLE `lucky5_message` MODIFY COLUMN `reply` mediumtext NOT NULL', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_message' AND column_name='draw_image')=0,
  'ALTER TABLE `lucky5_message` ADD COLUMN `draw_image` mediumtext NULL AFTER `reply`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

-- 拉手返水比例与发放明细，兼容已经初始化的数据库。
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_member' AND column_name='partner_normal_rate')=0,
  'ALTER TABLE `lucky5_member` ADD COLUMN `partner_normal_rate` decimal(8,4) NOT NULL DEFAULT 0 AFTER `lhh_rate`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_member' AND column_name='partner_lhh_rate')=0,
  'ALTER TABLE `lucky5_member` ADD COLUMN `partner_lhh_rate` decimal(8,4) NOT NULL DEFAULT 0 AFTER `partner_normal_rate`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_rebate_record' AND column_name='partner_member_id')=0,
  'ALTER TABLE `lucky5_rebate_record` ADD COLUMN `partner_member_id` varchar(64) NULL AFTER `dragon_amount`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_rebate_record' AND column_name='partner_normal_amount')=0,
  'ALTER TABLE `lucky5_rebate_record` ADD COLUMN `partner_normal_amount` decimal(18,2) NOT NULL DEFAULT 0 AFTER `partner_member_id`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_rebate_record' AND column_name='partner_dragon_amount')=0,
  'ALTER TABLE `lucky5_rebate_record` ADD COLUMN `partner_dragon_amount` decimal(18,2) NOT NULL DEFAULT 0 AFTER `partner_normal_amount`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='lucky5_rebate_record' AND column_name='partner_total_amount')=0,
  'ALTER TABLE `lucky5_rebate_record` ADD COLUMN `partner_total_amount` decimal(18,2) NOT NULL DEFAULT 0 AFTER `partner_dragon_amount`', 'SELECT 1');
PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

UPDATE `lucky5_message` message
JOIN `lucky5_member` member ON member.`tenant_id`=message.`tenant_id`
  AND member.`user_id`=message.`user_id` AND member.`name`=message.`member` AND member.`deleted`=b'0'
SET message.`member_id`=member.`id`
WHERE message.`member_id` IS NULL;

UPDATE `lucky5_member`
SET `member_type`=IF(`auto_proxy`=b'1','BOT','REAL'), `auto_bet_enabled`=`auto_proxy`
WHERE (`auto_proxy`=b'1' AND (`member_type`<>'BOT' OR `auto_bet_enabled`=b'0'))
   OR (`auto_proxy`=b'0' AND `member_type` IS NULL);
UPDATE `lucky5_order` o
JOIN `lucky5_message` m ON m.`tenant_id`=o.`tenant_id` AND m.`user_id`=o.`user_id` AND m.`order_id`=o.`id`
SET o.`order_type`='AUTO_PROXY'
WHERE m.`external_id` LIKE 'auto-proxy:%';
UPDATE `lucky5_message` SET `message_type`='AUTO_PROXY'
WHERE `external_id` LIKE 'auto-proxy:%';

-- 所有存量业务数据归超级管理员（默认 user_id=1）；新数据由 MyBatis 自动填充当前登录用户。
-- 本段兼容已经初始化过的数据库，可重复执行。
DELIMITER $$
DROP PROCEDURE IF EXISTS `lucky5_add_user_scope`$$
CREATE PROCEDURE `lucky5_add_user_scope`()
BEGIN
  DECLARE finished int DEFAULT 0;
  DECLARE target_table varchar(64);
  DECLARE table_cursor CURSOR FOR
    SELECT `table_name` FROM `information_schema`.`tables`
    WHERE `table_schema`=DATABASE() AND `table_name` IN (
      'lucky5_config','lucky5_owner_initialization','lucky5_system_state','lucky5_market_connection','lucky5_link_config',
      'lucky5_chima_config','lucky5_switch_setting','lucky5_integration','lucky5_odd',
      'lucky5_member','lucky5_amount_record','lucky5_balance_ledger','lucky5_order','lucky5_bet_item','lucky5_draw',
      'lucky5_issue','lucky5_issue_transition','lucky5_preset_order','lucky5_quick_command',
      'lucky5_follow_order','lucky5_operation_log','lucky5_message','lucky5_rebate_record','lucky5_chima_record',
      'lucky5_auto_proxy_execution','lucky5_player_follow','lucky5_player_follow_execution'
    );
  DECLARE CONTINUE HANDLER FOR NOT FOUND SET finished=1;

  OPEN table_cursor;
  scope_loop: LOOP
    FETCH table_cursor INTO target_table;
    IF finished=1 THEN
      LEAVE scope_loop;
    END IF;

    IF NOT EXISTS (
      SELECT 1 FROM `information_schema`.`columns`
      WHERE `table_schema`=DATABASE() AND `table_name`=target_table AND `column_name`='user_id'
    ) THEN
      SET @lucky5_ddl=CONCAT('ALTER TABLE `',target_table,'` ADD COLUMN `user_id` bigint NULL AFTER `id`');
      PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
    END IF;

    SET @lucky5_ddl=CONCAT('UPDATE `',target_table,'` SET `user_id`=1 WHERE `user_id` IS NULL');
    PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
    SET @lucky5_ddl=CONCAT('ALTER TABLE `',target_table,'` MODIFY COLUMN `user_id` bigint NOT NULL');
    PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;

    IF NOT EXISTS (
      SELECT 1 FROM `information_schema`.`statistics`
      WHERE `table_schema`=DATABASE() AND `table_name`=target_table AND `index_name`='idx_lucky5_user_scope'
    ) THEN
      SET @lucky5_ddl=CONCAT('ALTER TABLE `',target_table,'` ADD KEY `idx_lucky5_user_scope` (`tenant_id`,`user_id`)');
      PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
    END IF;
  END LOOP;
  CLOSE table_cursor;
END$$
CALL `lucky5_add_user_scope`()$$
DROP PROCEDURE `lucky5_add_user_scope`$$

DROP PROCEDURE IF EXISTS `lucky5_rebuild_unique`$$
CREATE PROCEDURE `lucky5_rebuild_unique`(
  IN target_table varchar(64), IN target_index varchar(64), IN target_columns varchar(500)
)
BEGIN
  DECLARE current_columns varchar(500);
  DECLARE expected_columns varchar(500);
  DECLARE should_rebuild bit DEFAULT b'0';

  SET expected_columns=REPLACE(target_columns,'`','');
  SELECT GROUP_CONCAT(`column_name` ORDER BY `seq_in_index`) INTO current_columns
  FROM `information_schema`.`statistics`
  WHERE `table_schema`=DATABASE() AND `table_name`=target_table AND `index_name`=target_index;
  SET should_rebuild=(current_columns IS NULL OR current_columns<>expected_columns);

  IF should_rebuild AND current_columns IS NOT NULL THEN
    SET @lucky5_ddl=CONCAT('ALTER TABLE `',target_table,'` DROP INDEX `',target_index,'`');
    PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
  END IF;
  IF should_rebuild THEN
    SET @lucky5_ddl=CONCAT('ALTER TABLE `',target_table,'` ADD UNIQUE KEY `',target_index,'` (',target_columns,')');
    PREPARE lucky5_stmt FROM @lucky5_ddl; EXECUTE lucky5_stmt; DEALLOCATE PREPARE lucky5_stmt;
  END IF;
END$$
CALL `lucky5_rebuild_unique`('lucky5_config','uk_lucky5_config_user','`tenant_id`,`user_id`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_owner_initialization','uk_lucky5_owner_initialization','`tenant_id`,`user_id`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_system_state','uk_lucky5_state_tenant','`tenant_id`,`user_id`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_market_connection','uk_lucky5_market_user','`tenant_id`,`user_id`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_link_config','uk_lucky5_link_tenant','`tenant_id`,`user_id`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_chima_config','uk_lucky5_chima_config_tenant','`tenant_id`,`user_id`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_switch_setting','uk_lucky5_switch','`tenant_id`,`user_id`,`setting_key`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_integration','uk_lucky5_integration','`tenant_id`,`user_id`,`integration_key`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_odd','uk_lucky5_odd','`tenant_id`,`user_id`,`code`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_member','uk_lucky5_member_name','`tenant_id`,`user_id`,`name`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_member','uk_lucky5_member_open_id','`tenant_id`,`open_id`')$$
CALL `lucky5_rebuild_unique`('lucky5_order','uk_lucky5_order_sequence','`tenant_id`,`user_id`,`period`,`period_sequence`')$$
CALL `lucky5_rebuild_unique`('lucky5_draw','uk_lucky5_draw_period','`tenant_id`,`user_id`,`period`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_issue','uk_lucky5_issue_period','`tenant_id`,`user_id`,`period`,`deleted`')$$
CALL `lucky5_rebuild_unique`('lucky5_issue_transition','uk_lucky5_issue_transition_legacy','`tenant_id`,`user_id`,`legacy_id`')$$
CALL `lucky5_rebuild_unique`('lucky5_operation_log','uk_lucky5_operation_legacy','`tenant_id`,`user_id`,`legacy_id`')$$
CALL `lucky5_rebuild_unique`('lucky5_message','uk_lucky5_message_legacy','`tenant_id`,`user_id`,`legacy_id`')$$
CALL `lucky5_rebuild_unique`('lucky5_message','uk_lucky5_message_external','`tenant_id`,`user_id`,`external_id`')$$
CALL `lucky5_rebuild_unique`('lucky5_chima_record','uk_lucky5_chima_member','`tenant_id`,`user_id`,`member_id`,`deleted`')$$
DROP PROCEDURE `lucky5_rebuild_unique`$$
DELIMITER ;

INSERT IGNORE INTO `lucky5_config` (`tenant_id`,`user_id`,`creator`,`updater`) VALUES (1,1,'1','1');
INSERT IGNORE INTO `lucky5_system_state` (`tenant_id`,`user_id`,`operator_username`,`expire_at`,`creator`,`updater`) VALUES (1,1,'admin','2099-12-31 23:59:59','1','1');
INSERT IGNORE INTO `lucky5_market_connection` (`tenant_id`,`user_id`,`creator`,`updater`) VALUES (1,1,'1','1');
INSERT IGNORE INTO `lucky5_link_config` (`tenant_id`,`user_id`,`creator`,`updater`) VALUES (1,1,'1','1');
INSERT IGNORE INTO `lucky5_chima_config` (`tenant_id`,`user_id`,`creator`,`updater`) VALUES (1,1,'1','1');

INSERT IGNORE INTO `lucky5_switch_setting` (`tenant_id`,`user_id`,`setting_key`,`label`,`enabled`) VALUES
(1,1,'openCancel','开启退码',b'1'),(1,1,'groupImage','群发图',b'0'),
(1,1,'privateImage','私发图',b'0'),(1,1,'privateMode','开启私聊',b'0'),(1,1,'pullEnable','网页群',b'1'),
(1,1,'dailyClear','每天自动清理流水',b'0'),(1,1,'wangkaEnable','网咔模式',b'0'),(1,1,'delayOrder','延迟跟单',b'0'),
(1,1,'enableFingerCheck','校验指纹',b'0'),(1,1,'syncEnable','同步网盘',b'0'),
(1,1,'dragonTigerSeparateRebate','龙虎分开返水',b'0'),(1,1,'urlEncode','网址加密',b'0'),
(1,1,'delayOpen','延迟开',b'0'),(1,1,'linkToCode','拉发二维码',b'0'),(1,1,'prizeCard','刮刮卡',b'0'),
(1,1,'imageBold','图加粗',b'0'),(1,1,'autoDiscount','关盘后自动返水',b'0');

INSERT IGNORE INTO `lucky5_integration` (`tenant_id`,`user_id`,`integration_key`,`name`) VALUES
(1,1,'blueWhale','蓝鲸'),(1,1,'fish','飞鱼'),(1,1,'wechat','微信');

INSERT IGNORE INTO `lucky5_odd` (`tenant_id`,`user_id`,`code`,`play`,`item`,`rate`,`status`) VALUES
(1,1,'regex4x','四字现','',360,'启用'),(1,1,'regex3x','三字现','',45,'启用'),
(1,1,'regex2x','二字现','',9,'启用'),(1,1,'regex4d','四定位','',9600,'启用'),
(1,1,'regex4d4','四条','',7000,'启用'),(1,1,'regex3d','三定位','',960,'启用'),
(1,1,'regex2d','二定位','',96,'启用'),(1,1,'regex5d2','五位二定','',96,'启用'),
(1,1,'regex1d','一定位','',9,'启用'),
(1,1,'regexlh','龙虎','',0,'启用'),(1,1,'regexh','和','',0,'启用');

INSERT IGNORE INTO `lucky5_odd`
  (`tenant_id`,`user_id`,`code`,`play`,`item`,`rate`,`secondary_rate`,`min_limit`,`max_limit`,`status`,`creator`,`updater`)
SELECT `tenant_id`,`user_id`,'regex5d2','五位二定',`item`,`rate`,`secondary_rate`,`min_limit`,`max_limit`,`status`,
       `creator`,`updater`
FROM `lucky5_odd`
WHERE `code`='regex2d' AND `deleted`=b'0';

INSERT IGNORE INTO `lucky5_quick_command` (`id`,`tenant_id`,`user_id`,`label`,`content`,`sort`,`enabled`) VALUES
('QC01',1,1,'11335566778899倒四定各0.5','11335566778899倒四定各0.5',1,b'1'),
('QC02',1,1,'2456789百0245689个各20','2456789百0245689个各20',2,b'1'),
('QC03',1,1,'123456780头123467890百234567890十0123456789个。两数合012345除三重除三兄弟各0.5','123456780头123467890百234567890十0123456789个。两数合012345除三重除三兄弟各0.5',3,b'1'),
('QC04',1,1,'6789千13579百0123457十各5','6789千13579百0123457十各5',4,b'1'),
('QC05',1,1,'头13579百24680十1245789各0.5','头13579百24680十1245789各0.5',5,b'1'),
('QC06',1,1,'百13579十1245798尾02468各0.5','百13579十1245798尾02468各0.5',6,b'1'),
('QC07',1,1,'023456789千023456789百012345679十012345679个。含016789千十合01234579千个合23456789百十合01245679除三重除两双重各0.5','023456789千023456789百012345679十012345679个。含016789千十合01234579千个合23456789百十合01245679除三重除两双重各0.5',7,b'1'),
('QC08',1,1,'1243790头1234567百1234789尾各2','1243790头1234567百1234789尾各2',8,b'1'),
('QC09',1,1,'0123456789千百十个。含347两数合024取两兄弟各0.5','0123456789千百十个。含347两数合024取两兄弟各0.5',9,b'1'),
('QC10',1,1,'百02468十1245789尾13579各0.5','百02468十1245789尾13579各0.5',10,b'1');

INSERT INTO `system_menu` (`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`updater`,`deleted`) VALUES
(7000,'首页','lottery:dashboard:query',2,10,0,'/lucky5/dashboard','fa:dashboard','lottery/dashboard/index','LotteryDashboard',0,b'0',b'1',b'1','1','1',b'0'),
(7010,'配置管理','lottery:config:manage',2,20,0,'/lucky5/config','fa:cog','lottery/config/index','LotteryConfig',0,b'1',b'1',b'1','1','1',b'0'),
(7020,'赔率设置','lottery:odds:manage',2,30,0,'/lucky5/odds','fa:cog','lottery/odds/index','LotteryOdds',0,b'1',b'1',b'1','1','1',b'0'),
(7025,'飞鱼蓝鲸信息','lottery:dashboard:query',2,35,0,'/lucky5/fish-info','fa:dashboard','lottery/fishInfo/index','LotteryFishInfo',0,b'1',b'1',b'1','1','1',b'0'),
(7030,'链接配置','lottery:link:manage',2,40,0,'/lucky5/links','fa:link','lottery/linkConfig/index','LotteryLinkConfig',0,b'1',b'1',b'1','1','1',b'0'),
(7040,'预设订单管理','lottery:preset:manage',2,50,0,'/lucky5/presets','fa:gear','lottery/presetOrder/index','LotteryPresetOrder',0,b'1',b'1',b'1','1','1',b'0'),
(7050,'跟单列表','lottery:follow:manage',2,60,0,'/lucky5/follows','fa:clone','lottery/followOrder/index','LotteryFollowOrder',0,b'1',b'1',b'1','1','1',b'0'),
(7060,'会员管理','lottery:member:manage',2,70,0,'/lucky5/members','fa:users','lottery/member/index','LotteryMember',0,b'1',b'1',b'1','1','1',b'0'),
(7070,'会员操作管理','lottery:operator:query',2,80,0,'/lucky5/operators','fa:users','lottery/operator/index','LotteryOperator',0,b'1',b'1',b'1','1','1',b'0'),
(7080,'上下分审核','lottery:amount:manage',2,90,0,'/lucky5/amount-records','fa:cny','lottery/amountRecord/index','LotteryAmountRecord',0,b'1',b'1',b'1','1','1',b'0'),
(7090,'订单查询','lottery:order:manage',2,100,0,'/lucky5/orders','fa:shopping-cart','lottery/orderInfo/index','LotteryOrderInfo',0,b'1',b'1',b'1','1','1',b'0'),
(7100,'历史记录','lottery:history:query',2,110,0,'/lucky5/history','fa:history','lottery/orderHistory/index','LotteryOrderHistory',0,b'1',b'1',b'1','1','1',b'0'),
(7110,'开奖历史记录','lottery:draw:manage',2,120,0,'/lucky5/draws','fa:database','lottery/drawHistory/index','LotteryDrawHistory',0,b'1',b'1',b'1','1','1',b'0'),
(7120,'返水管理','lottery:rebate:manage',2,130,0,'/lucky5/rebates','fa:backward','lottery/memberDiscount/index','LotteryMemberDiscount',0,b'1',b'1',b'1','1','1',b'0'),
(7130,'吃码额度设定','lottery:chima-config:manage',2,140,0,'/lucky5/chima-config','fa:cog','lottery/chimaConfig/index','LotteryChimaConfig',0,b'1',b'1',b'1','1','1',b'0'),
(7140,'吃码盈亏','lottery:chima-record:manage',2,150,0,'/lucky5/chima-records','fa:balance-scale','lottery/chimaRecord/index','LotteryChimaRecord',0,b'1',b'1',b'1','1','1',b'0'),
(7150,'消息记录','lottery:message:manage',2,160,0,'/lucky5/messages','fa:wrench','lottery/messages/index','LotteryMessages',0,b'1',b'1',b'1','1','1',b'0'),
(7180,'代理统计','system:agent-statistics:query',2,880,0,'/system/agent-statistics','fa:bar-chart','system/agentStatistics/index','SystemAgentStatistics',0,b'1',b'1',b'1','1','1',b'0'),
(7190,'快捷指令','lottery:quick-command:manage',2,890,0,'/lucky5/quick-command','fa:bolt','lottery/quickCommand/index','LotteryQuickCommand',0,b'1',b'1',b'1','1','1',b'0')
ON DUPLICATE KEY UPDATE `name`=VALUES(`name`),`permission`=VALUES(`permission`),`type`=VALUES(`type`),`sort`=VALUES(`sort`),
`parent_id`=VALUES(`parent_id`),`path`=VALUES(`path`),`icon`=VALUES(`icon`),`component`=VALUES(`component`),
`component_name`=VALUES(`component_name`),`status`=0,`visible`=VALUES(`visible`),`deleted`=b'0';

UPDATE `system_menu` SET `sort`=900 WHERE `id`=1;
UPDATE `system_menu` SET `sort`=910 WHERE `id`=2;

DROP TEMPORARY TABLE IF EXISTS `lucky5_retained_menu`;
CREATE TEMPORARY TABLE `lucky5_retained_menu` (`id` bigint NOT NULL PRIMARY KEY);
INSERT IGNORE INTO `lucky5_retained_menu`
WITH RECURSIVE `retained` (`id`) AS (
  SELECT `id` FROM `system_menu` WHERE `id` IN (1,2,7000,7010,7020,7025,7030,7040,7050,7060,7070,7080,7090,7100,7110,7120,7130,7140,7150,7180,7190)
  UNION DISTINCT
  SELECT m.`id` FROM `system_menu` m JOIN `retained` p ON m.`parent_id`=p.`id`
)
SELECT `id` FROM `retained`;

UPDATE `system_menu` SET `deleted`=b'1' WHERE `id` NOT IN (SELECT `id` FROM `lucky5_retained_menu`);
UPDATE `system_menu` SET `deleted`=b'0' WHERE `id` IN (SELECT `id` FROM `lucky5_retained_menu`);
UPDATE `system_role_menu` rm LEFT JOIN `system_menu` m ON m.id=rm.menu_id SET rm.deleted=b'1' WHERE m.id IS NULL OR m.deleted=b'1';

-- 仅裁剪导航可见性：基础设施整组隐藏，系统管理只展示用户管理和角色管理。
-- 不禁用/删除菜单，不修改按钮权限、角色授权或租户套餐中的菜单 ID。
DROP TEMPORARY TABLE IF EXISTS `lucky5_admin_navigation`;
CREATE TEMPORARY TABLE `lucky5_admin_navigation` (`id` bigint NOT NULL PRIMARY KEY);
INSERT IGNORE INTO `lucky5_admin_navigation`
WITH RECURSIVE `navigation` (`id`) AS (
  SELECT `id` FROM `system_menu` WHERE `id` IN (1,2) AND `deleted`=b'0'
  UNION DISTINCT
  SELECT m.`id` FROM `system_menu` m JOIN `navigation` p ON m.`parent_id`=p.`id`
  WHERE m.`deleted`=b'0'
)
SELECT `id` FROM `navigation`;

UPDATE `system_menu` m JOIN `lucky5_admin_navigation` n ON n.`id`=m.`id`
SET m.`visible`=IF(m.`id` IN (1,100,101),b'1',b'0')
WHERE m.`type` IN (1,2)
  AND m.`visible`<>IF(m.`id` IN (1,100,101),b'1',b'0');
DROP TEMPORARY TABLE IF EXISTS `lucky5_admin_navigation`;

UPDATE `system_role` SET `name`='老板账号',`remark`='Lucky5 独立老板账号',`updater`='1'
WHERE `tenant_id`=1 AND `code`='crm_admin' AND `deleted`=b'0';

INSERT INTO `system_role_menu` (`role_id`,`menu_id`,`creator`,`updater`,`tenant_id`)
SELECT r.id,m.id,'1','1',r.tenant_id FROM system_role r JOIN system_menu m ON m.id BETWEEN 7000 AND 7190
WHERE r.deleted=b'0' AND r.code IN ('super_admin','tenant_admin','crm_admin')
AND (m.id<>7180 OR r.code='super_admin')
AND NOT EXISTS (SELECT 1 FROM system_role_menu rm WHERE rm.role_id=r.id AND rm.menu_id=m.id AND rm.deleted=b'0');

INSERT INTO `system_role_menu` (`role_id`,`menu_id`,`creator`,`updater`,`tenant_id`)
SELECT r.id,7180,'1','1',r.tenant_id FROM `system_role` r JOIN `system_menu` m ON m.id=7180
WHERE r.code='lottery_agent' AND r.deleted=b'0' AND m.deleted=b'0'
AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm WHERE rm.role_id=r.id AND rm.menu_id=7180 AND rm.deleted=b'0');

SET SESSION group_concat_max_len=1000000;
UPDATE `system_tenant_package` SET `menu_ids`=(SELECT CONCAT('[',GROUP_CONCAT(id ORDER BY id),']') FROM system_menu WHERE deleted=b'0')
WHERE `id`=111 AND `deleted`=b'0';
UPDATE `system_tenant_package` SET `menu_ids`='[]' WHERE `id`=113 AND `deleted`=b'0';
DROP TEMPORARY TABLE IF EXISTS `lucky5_retained_menu`;
