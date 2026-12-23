-- Make the admin message-list count independent of the large content/reply fields.
-- Virtual columns stay consistent automatically when a message is inserted or updated;
-- the covering index lets the default count run without clustered-row or MEDIUMTEXT reads.
SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_message'
     AND column_name='display_robot')=0,
  'ALTER TABLE `lucky5_message` ADD COLUMN `display_robot` tinyint GENERATED ALWAYS AS (IF(CHAR_LENGTH(TRIM(`reply`)) > 0 OR `command_type` IN (''DRAW'',''DRAW_RESULT'',''LOTTERY_RESULT''), 1, 0)) VIRTUAL AFTER `draw_image`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl;
EXECUTE lucky5_stmt;
DEALLOCATE PREPARE lucky5_stmt;

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=DATABASE() AND table_name='lucky5_message'
     AND column_name='display_member')=0,
  'ALTER TABLE `lucky5_message` ADD COLUMN `display_member` tinyint GENERATED ALWAYS AS (IF(CHAR_LENGTH(TRIM(`content`)) > 0 AND `command_type` NOT IN (''DRAW'',''DRAW_RESULT'',''LOTTERY_RESULT''), 1, 0)) VIRTUAL AFTER `display_robot`',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl;
EXECUTE lucky5_stmt;
DEALLOCATE PREPARE lucky5_stmt;

SET @lucky5_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema=DATABASE() AND table_name='lucky5_message'
     AND index_name='idx_lucky5_message_display_count')=0,
  'ALTER TABLE `lucky5_message` ADD KEY `idx_lucky5_message_display_count` (`tenant_id`,`user_id`,`deleted`,`display_robot`,`display_member`,`period`)',
  'SELECT 1'
);
PREPARE lucky5_stmt FROM @lucky5_ddl;
EXECUTE lucky5_stmt;
DEALLOCATE PREPARE lucky5_stmt;
