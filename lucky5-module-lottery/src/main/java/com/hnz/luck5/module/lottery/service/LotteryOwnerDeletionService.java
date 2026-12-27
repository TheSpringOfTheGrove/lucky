package com.hnz.luck5.module.lottery.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.hnz.luck5.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.LOTTERY_OWNER_DELETE_BLOCKED;

@Service
@RequiredArgsConstructor
public class LotteryOwnerDeletionService {

    private static final String OWNER_SCOPE = " WHERE tenant_id = ? AND user_id = ?";
    private static final String IN_FLIGHT = " AND deleted = FALSE AND market_status IN ('SUBMITTING', 'CANCEL_PENDING')";
    private static final List<String> TASK_TABLES = List.of(
            "lucky5_auto_proxy_execution", "lucky5_player_follow_execution", "lucky5_player_follow");
    private static final List<String> OPTIONAL_TASK_TABLES = List.of("lucky5_martingale_execution", "lucky5_martingale_plan");
    private static final List<String> BUSINESS_TABLES = List.of(
            "lucky5_market_route_item", "lucky5_bet_item", "lucky5_follow_order", "lucky5_amount_record",
            "lucky5_rebate_record", "lucky5_chima_record", "lucky5_message", "lucky5_issue_transition",
            "lucky5_draw", "lucky5_issue", "lucky5_preset_order", "lucky5_quick_command", "lucky5_operation_log",
            "lucky5_member", "lucky5_market_connection", "lucky5_link_config", "lucky5_integration",
            "lucky5_switch_setting", "lucky5_chima_config", "lucky5_odd", "lucky5_owner_initialization");

    private final JdbcTemplate jdbcTemplate;

    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void deleteOwnerData(Long tenantId, Long userId) {
        // Retire the configuration first so queued draw updates cannot recreate the owner's data.
        deleteRows("lucky5_config", tenantId, userId);
        TASK_TABLES.forEach(table -> deleteRows(table, tenantId, userId));
        List<String> installedTaskTables = jdbcTemplate.queryForList("""
                SELECT TABLE_NAME FROM information_schema.tables WHERE table_schema = DATABASE()
                AND table_name IN (?, ?)
                """, String.class, OPTIONAL_TASK_TABLES.get(0), OPTIONAL_TASK_TABLES.get(1));
        OPTIONAL_TASK_TABLES.stream().filter(installedTaskTables::contains)
                .forEach(table -> deleteRows(table, tenantId, userId));
        deleteRows("lucky5_system_state", tenantId, userId);

        // An external request that already left this process must finish before its local tracking is removed.
        jdbcTemplate.update("DELETE FROM lucky5_order" + OWNER_SCOPE
                + " AND (deleted = TRUE OR market_status IS NULL OR market_status NOT IN ('SUBMITTING', 'CANCEL_PENDING'))",
                tenantId, userId);
        if (!jdbcTemplate.queryForList("SELECT 1 FROM lucky5_order" + OWNER_SCOPE + IN_FLIGHT + " LIMIT 1 FOR UPDATE",
                Integer.class, tenantId, userId).isEmpty()) {
            throw exception(LOTTERY_OWNER_DELETE_BLOCKED, "盘口正在提交或退码，请待处理完成后重试");
        }

        // Balance and gold ledgers remain immutable, even when their original business rows are retired.
        BUSINESS_TABLES.forEach(table -> deleteRows(table, tenantId, userId));
    }

    private void deleteRows(String table, Long tenantId, Long userId) {
        jdbcTemplate.update("DELETE FROM " + table + OWNER_SCOPE, tenantId, userId);
    }
}
