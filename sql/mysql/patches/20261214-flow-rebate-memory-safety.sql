-- Cache per-order flow bases so rebate calculation never expands all historical compact snapshots in memory.
-- Existing rows intentionally remain NULL and are backfilled in bounded batches when first encountered.
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_order' AND column_name='normal_bet_amount')=0,
  'ALTER TABLE `lucky5_order` ADD COLUMN `normal_bet_amount` decimal(18,2) NULL AFTER `amount`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl;
EXECUTE lucky5_stmt;
DEALLOCATE PREPARE lucky5_stmt;

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_order' AND column_name='dragon_bet_amount')=0,
  'ALTER TABLE `lucky5_order` ADD COLUMN `dragon_bet_amount` decimal(18,2) NULL AFTER `normal_bet_amount`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl;
EXECUTE lucky5_stmt;
DEALLOCATE PREPARE lucky5_stmt;
