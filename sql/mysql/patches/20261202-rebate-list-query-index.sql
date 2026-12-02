-- Speed up recent settled-order lookups used by the rebate member list.
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema=DATABASE() AND table_name='lucky5_order'
     AND index_name='idx_lucky5_order_recent')=0,
  'ALTER TABLE `lucky5_order` ADD KEY `idx_lucky5_order_recent` (`tenant_id`,`user_id`,`deleted`,`create_time`,`id`)',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl;
EXECUTE lucky5_stmt;
DEALLOCATE PREPARE lucky5_stmt;

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema=DATABASE() AND table_name='lucky5_order'
     AND index_name='idx_lucky5_order_status_recent')=0,
  'ALTER TABLE `lucky5_order` ADD KEY `idx_lucky5_order_status_recent` (`tenant_id`,`user_id`,`deleted`,`status`,`create_time`,`id`)',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl;
EXECUTE lucky5_stmt;
DEALLOCATE PREPARE lucky5_stmt;
