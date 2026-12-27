package com.hnz.luck5.module.lottery.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LotteryOwnerDeletionServiceTest {

    private static final List<String> OWNER_TABLES = List.of(
            "lucky5_config", "lucky5_auto_proxy_execution", "lucky5_player_follow_execution", "lucky5_player_follow",
            "lucky5_martingale_execution", "lucky5_system_state", "lucky5_order", "lucky5_market_route_item",
            "lucky5_bet_item", "lucky5_follow_order", "lucky5_amount_record", "lucky5_rebate_record",
            "lucky5_chima_record", "lucky5_message", "lucky5_issue_transition", "lucky5_draw", "lucky5_issue",
            "lucky5_preset_order", "lucky5_quick_command", "lucky5_operation_log", "lucky5_member",
            "lucky5_market_connection", "lucky5_link_config", "lucky5_integration", "lucky5_switch_setting",
            "lucky5_chima_config", "lucky5_odd", "lucky5_owner_initialization");

    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private LotteryOwnerDeletionService service;

    @BeforeEach
    void setUp() {
        String name = "owner_deletion_" + UUID.randomUUID().toString().replace("-", "");
        DriverManagerDataSource source = new DriverManagerDataSource("jdbc:h2:mem:" + name
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;INIT=CREATE SCHEMA IF NOT EXISTS "
                + name + "\\;SET SCHEMA " + name, "sa", "");
        jdbc = new JdbcTemplate(source);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        service = new LotteryOwnerDeletionService(jdbc);
        OWNER_TABLES.forEach(this::createFixture);
        createFixture("lucky5_balance_ledger");
    }

    @AfterEach
    void closeDatabase() {
        jdbc.execute("SHUTDOWN");
    }

    @Test
    void removesAllOwnerDataAndKeepsTheOtherTenantAndImmutableLedger() {
        transaction.executeWithoutResult(status -> service.deleteOwnerData(1L, 42L));

        for (String table : OWNER_TABLES) {
            assertThat(count(table, 1L, 42L)).as(table).isZero();
            assertThat(count(table, 1L, 43L)).as(table).isEqualTo(1);
            assertThat(count(table, 2L, 42L)).as(table).isEqualTo(1);
        }
        assertThat(count("lucky5_balance_ledger", 1L, 42L)).isEqualTo(2);
    }

    @Test
    void rollsBackAllChangesIfAnExternalRequestIsStillInFlight() {
        jdbc.update("UPDATE lucky5_order SET market_status = 'SUBMITTING'"
                + " WHERE tenant_id = 1 AND user_id = 42 AND deleted = FALSE");

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> service.deleteOwnerData(1L, 42L)))
                .hasMessageContaining("盘口正在提交或退码");

        for (String table : OWNER_TABLES) {
            assertThat(count(table, 1L, 42L)).as(table).isEqualTo(2);
        }
    }

    private void createFixture(String table) {
        jdbc.execute("CREATE TABLE " + table
                + " (tenant_id BIGINT, user_id BIGINT, deleted BOOLEAN, market_status VARCHAR(32))");
        jdbc.update("INSERT INTO " + table + " VALUES (1,42,FALSE,'PENDING'),(1,42,TRUE,'CONFIRMED'),"
                + "(1,43,FALSE,'PENDING'),(2,42,FALSE,'PENDING')");
    }

    private int count(String table, long tenantId, long userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE tenant_id = ? AND user_id = ?",
                Integer.class, tenantId, userId);
    }
}
