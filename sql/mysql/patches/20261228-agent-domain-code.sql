-- One stable, globally unique DNS label per agent account.
SET @agent_domain_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema = DATABASE() AND table_name = 'system_users' AND column_name = 'agent_domain_code') = 0,
  'ALTER TABLE system_users ADD COLUMN agent_domain_code VARCHAR(6) NULL COMMENT ''代理登录域名编号''',
  'DO 0');
PREPARE agent_domain_stmt FROM @agent_domain_ddl;
EXECUTE agent_domain_stmt;
DEALLOCATE PREPARE agent_domain_stmt;

SET @agent_domain_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = DATABASE() AND table_name = 'system_users'
     AND index_name = 'uk_system_users_agent_domain_code') = 0,
  'ALTER TABLE system_users ADD UNIQUE INDEX uk_system_users_agent_domain_code (agent_domain_code)',
  'DO 0');
PREPARE agent_domain_stmt FROM @agent_domain_ddl;
EXECUTE agent_domain_stmt;
DEALLOCATE PREPARE agent_domain_stmt;
