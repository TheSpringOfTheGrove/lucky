-- 玩家房间倍投计划。可安全重复执行，不修改已有计划或执行记录。
CREATE TABLE IF NOT EXISTS `lucky5_martingale_plan` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `member_id` varchar(64) NOT NULL,
  `channel` varchar(50) NOT NULL, `content` varchar(3000) NOT NULL,
  `selection_hash` varchar(64) NOT NULL, `selection_snapshot` mediumtext NOT NULL,
  `base_amount` decimal(18,2) NOT NULL, `item_count` int NOT NULL,
  `win_policy` varchar(20) NOT NULL, `multiplier` int NOT NULL,
  `max_executions` int NOT NULL DEFAULT 0, `end_policy` varchar(20) NOT NULL,
  `simulation_enabled` bit(1) NOT NULL DEFAULT b'0', `simulation_count` int NOT NULL DEFAULT 0,
  `simulation_completed` int NOT NULL DEFAULT 0, `amounts_json` varchar(1000) NOT NULL,
  `status` varchar(20) NOT NULL, `current_step` int NOT NULL DEFAULT 0,
  `cycle_executed` int NOT NULL DEFAULT 0, `total_executed` int NOT NULL DEFAULT 0,
  `reason` varchar(1000) NOT NULL DEFAULT '', `version` int NOT NULL DEFAULT 0,
  `started_at` datetime NULL, `stopped_at` datetime NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_lucky5_martingale_member` (`tenant_id`,`user_id`,`member_id`,`status`,`create_time`),
  KEY `idx_lucky5_martingale_running` (`tenant_id`,`user_id`,`status`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 玩家倍投计划';

CREATE TABLE IF NOT EXISTS `lucky5_martingale_execution` (
  `id` varchar(64) NOT NULL, `user_id` bigint NOT NULL, `plan_id` varchar(64) NOT NULL,
  `member_id` varchar(64) NOT NULL, `period` varchar(40) NOT NULL,
  `simulation` bit(1) NOT NULL DEFAULT b'0', `step_no` int NOT NULL,
  `per_bet_amount` decimal(18,2) NOT NULL, `total_amount` decimal(18,2) NOT NULL,
  `content` varchar(3000) NOT NULL, `status` varchar(30) NOT NULL,
  `order_id` varchar(64) NULL, `outcome` varchar(20) NOT NULL DEFAULT 'PENDING',
  `error` varchar(1000) NOT NULL DEFAULT '', `next_attempt_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `completed_at` datetime NULL,
  `creator` varchar(64) DEFAULT '', `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '', `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0', `tenant_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_lucky5_martingale_period` (`tenant_id`,`user_id`,`plan_id`,`period`,`deleted`),
  KEY `idx_lucky5_martingale_due` (`status`,`next_attempt_at`,`create_time`),
  KEY `idx_lucky5_martingale_owner` (`tenant_id`,`user_id`,`member_id`,`period`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Lucky5 玩家倍投每期执行';
