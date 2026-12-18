package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.controller.admin.vo.LotteryReqVO;
import com.hnz.luck5.module.lottery.dal.dataobject.AutoProxyExecutionDO;
import com.hnz.luck5.module.lottery.dal.dataobject.IssueDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MessageDO;
import com.hnz.luck5.module.lottery.dal.dataobject.PresetOrderDO;
import com.hnz.luck5.module.lottery.dal.mysql.AutoProxyExecutionMapper;
import com.hnz.luck5.module.lottery.dal.mysql.IssueMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MessageMapper;
import com.hnz.luck5.module.lottery.dal.mysql.PresetOrderMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LotteryAutoProxyServiceTest {

    @BeforeAll
    static void initializeTableMetadata() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "lottery-auto-proxy-test"),
                AutoProxyExecutionDO.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "lottery-preset-test"),
                PresetOrderDO.class);
    }

    @Mock private PresetOrderMapper presetOrderMapper;
    @Mock private MemberMapper memberMapper;
    @Mock private MessageMapper messageMapper;
    @Mock private AutoProxyExecutionMapper executionMapper;
    @Mock private IssueMapper issueMapper;
    @Mock private LotteryService lotteryService;

    @InjectMocks
    private LotteryAutoProxyService service;

    @Test
    void openingPeriodOnlyCreatesOneDurableDelayedTask() {
        IssueDO previous = new IssueDO();
        previous.setStatus("SETTLED");
        when(issueMapper.selectOne(any())).thenReturn(previous);
        when(memberMapper.selectList(any())).thenReturn(List.of(member()));
        when(messageMapper.selectOne(any())).thenReturn(null);
        when(executionMapper.insert(any(AutoProxyExecutionDO.class))).thenReturn(1);
        LocalDateTime before = LocalDateTime.now();

        LotteryAutoProxyService.RunResult result = service.run(10L, "20260809001");

        assertThat(result.attempted()).isEqualTo(1);
        assertThat(result.scheduled()).isEqualTo(1);
        ArgumentCaptor<AutoProxyExecutionDO> captor = ArgumentCaptor.forClass(AutoProxyExecutionDO.class);
        verify(executionMapper).insert(captor.capture());
        AutoProxyExecutionDO task = captor.getValue();
        assertThat(task.getMemberId()).isEqualTo("M-1");
        assertThat(task.getStatus()).isEqualTo("SCHEDULED");
        assertThat(task.getScheduledAt()).isBetween(before.plusSeconds(4), LocalDateTime.now().plusSeconds(31));
        verify(lotteryService, never()).placeAutoBet(anyLong(), any(), anyString());
    }

    @Test
    void openingEventCannotScheduleBotBeforePreviousOpenedIssueSettles() {
        IssueDO previous = new IssueDO();
        previous.setStatus("DRAWN");
        when(issueMapper.selectOne(any())).thenReturn(previous);

        LotteryAutoProxyService.RunResult result = service.run(10L, "20260809002");

        assertThat(result.scheduled()).isZero();
        verify(executionMapper, never()).insert(any(AutoProxyExecutionDO.class));
    }

    @Test
    void settlementSchedulesAlreadyOpenFollowingIssueWithRandomDelay() {
        IssueDO open = new IssueDO();
        open.setPeriod("20260809002");
        IssueDO settled = new IssueDO();
        settled.setStatus("SETTLED");
        when(issueMapper.selectOne(any())).thenReturn(open, settled);
        when(memberMapper.selectList(any())).thenReturn(List.of(member()));
        when(executionMapper.insert(any(AutoProxyExecutionDO.class))).thenReturn(1);
        LocalDateTime before = LocalDateTime.now();

        LotteryAutoProxyService.RunResult result = service.runAfterSettlement(10L, "20260809001");

        assertThat(result.scheduled()).isEqualTo(1);
        ArgumentCaptor<AutoProxyExecutionDO> captor = ArgumentCaptor.forClass(AutoProxyExecutionDO.class);
        verify(executionMapper).insert(captor.capture());
        assertThat(captor.getValue().getScheduledAt()).isBetween(before.plusSeconds(4),
                LocalDateTime.now().plusSeconds(31));
    }

    @Test
    void turningRoomOnSchedulesThisPeriodImmediately() {
        when(memberMapper.selectList(any())).thenReturn(List.of(member()));
        when(messageMapper.selectOne(any())).thenReturn(null);
        when(executionMapper.insert(any(AutoProxyExecutionDO.class))).thenReturn(1);
        LocalDateTime before = LocalDateTime.now();

        LotteryAutoProxyService.RunResult result = service.runNow(10L, "20260809001");

        assertThat(result.scheduled()).isEqualTo(1);
        ArgumentCaptor<AutoProxyExecutionDO> captor = ArgumentCaptor.forClass(AutoProxyExecutionDO.class);
        verify(executionMapper).insert(captor.capture());
        assertThat(captor.getValue().getScheduledAt()).isBetween(before, LocalDateTime.now());
        verify(lotteryService, never()).placeAutoBet(anyLong(), any(), anyString());
    }

    @Test
    void turningRoomOnExecutesCurrentPeriodTaskWithoutWaitingForPolling() {
        mockDueTask(new BigDecimal("100"), new BigDecimal("10"));
        when(memberMapper.selectList(any())).thenReturn(List.of(member()));
        when(executionMapper.insert(any(AutoProxyExecutionDO.class))).thenReturn(1);
        when(lotteryService.placeAutoBet(anyLong(), any(), anyString())).thenReturn(Map.of("orderId", "O-1"));

        service.runNow(10L, "20260809001");

        verify(lotteryService).placeAutoBet(anyLong(), any(), anyString());
    }

    @Test
    void turningRoomOnRunsOnlyFirstBotAndSpacesRemainingSlotsByFiveToThirtySeconds() {
        mockDueTask(new BigDecimal("100"), new BigDecimal("10"));
        MemberDO second = member();
        second.setId("M-2");
        MemberDO third = member();
        third.setId("M-3");
        when(memberMapper.selectList(any())).thenReturn(List.of(member(), second, third));
        when(executionMapper.insert(any(AutoProxyExecutionDO.class))).thenReturn(1);
        when(lotteryService.placeAutoBet(anyLong(), any(), anyString())).thenReturn(Map.of("orderId", "O-1"));
        LocalDateTime before = LocalDateTime.now();

        LotteryAutoProxyService.RunResult result = service.runNow(10L, "20260809001");

        assertThat(result.scheduled()).isEqualTo(3);
        ArgumentCaptor<AutoProxyExecutionDO> captor = ArgumentCaptor.forClass(AutoProxyExecutionDO.class);
        verify(executionMapper, times(3)).insert(captor.capture());
        List<AutoProxyExecutionDO> tasks = captor.getAllValues();
        assertThat(tasks.get(0).getScheduledAt()).isBetween(before, LocalDateTime.now());
        for (int index = 1; index < tasks.size(); index++) {
            long gap = Duration.between(tasks.get(index - 1).getScheduledAt(),
                    tasks.get(index).getScheduledAt()).toSeconds();
            assertThat(gap).isBetween(5L, 30L);
        }
        verify(lotteryService, times(1)).placeAutoBet(anyLong(), any(), anyString());
    }

    @Test
    void turningRoomOnReschedulesAnUnfinishedTaskFromBeforeItOpened() {
        when(memberMapper.selectList(any())).thenReturn(List.of(member()));
        when(messageMapper.selectOne(any())).thenReturn(null);
        when(executionMapper.insert(any(AutoProxyExecutionDO.class)))
                .thenThrow(new DuplicateKeyException("existing member-period task"));
        when(executionMapper.update(any(), any())).thenReturn(1);

        LotteryAutoProxyService.RunResult result = service.runNow(10L, "20260809001");

        assertThat(result.scheduled()).isEqualTo(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<AutoProxyExecutionDO>> captor =
                ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(executionMapper).update(any(), captor.capture());
        captor.getValue().getSqlSegment();
        assertThat(captor.getValue().getParamNameValuePairs().values())
                .contains("SCHEDULED", "FAILED", "SKIPPED");
    }

    @Test
    void turningRoomOnExecutesPreviouslyQueuedCurrentPeriodTask() {
        mockDueTask(new BigDecimal("100"), new BigDecimal("10"));
        when(memberMapper.selectList(any())).thenReturn(List.of(member()));
        when(executionMapper.insert(any(AutoProxyExecutionDO.class)))
                .thenThrow(new DuplicateKeyException("existing member-period task"));
        when(lotteryService.placeAutoBet(anyLong(), any(), anyString())).thenReturn(Map.of("orderId", "O-1"));

        LotteryAutoProxyService.RunResult result = service.runNow(10L, "20260809001");

        assertThat(result.scheduled()).isEqualTo(1);
        verify(lotteryService).placeAutoBet(anyLong(), any(), anyString());
    }

    @Test
    void dueTaskPlacesLocalVirtualOrderWithoutTopUpWhenBalanceIsEnough() {
        mockDueTask(new BigDecimal("100"), new BigDecimal("10"));
        when(lotteryService.placeAutoBet(anyLong(), any(), anyString())).thenReturn(Map.of("orderId", "O-1"));

        service.execute("T-1", 10L);

        verify(lotteryService, never()).autoTopUpProxy(anyLong(), anyString(), anyString(), any());
        ArgumentCaptor<LotteryReqVO.PlaceBet> betCaptor = ArgumentCaptor.forClass(LotteryReqVO.PlaceBet.class);
        verify(lotteryService).placeAutoBet(anyLong(), betCaptor.capture(), anyString());
        assertThat(betCaptor.getValue().getMemberId()).isEqualTo("M-1");
        assertThat(betCaptor.getValue().getPeriod()).isEqualTo("20260809001");
        assertThat(betCaptor.getValue().getExternalId()).startsWith("auto-proxy:")
                .endsWith(":20260809001");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<PresetOrderDO>> queryCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(presetOrderMapper).selectList(queryCaptor.capture());
        assertThat(queryCaptor.getValue().getSqlSegment().toLowerCase()).doesNotContain("enabled");
        verify(executionMapper, times(2)).update(any(), any());
    }

    @Test
    void dueTaskWaitsWhenPreviousBotOnlyJustCompleted() {
        AutoProxyExecutionDO task = new AutoProxyExecutionDO();
        task.setId("T-1");
        task.setUserId(10L);
        task.setPeriod("20260809001");
        task.setStatus("SCHEDULED");
        task.setVersion(0);
        task.setScheduledAt(LocalDateTime.now().minusSeconds(1));
        AutoProxyExecutionDO completed = new AutoProxyExecutionDO();
        completed.setId("T-previous");
        completed.setCompletedAt(LocalDateTime.now().minusSeconds(1));
        when(executionMapper.selectOne(any())).thenReturn(task);
        when(executionMapper.selectList(any())).thenReturn(List.of(), List.of(completed));
        when(executionMapper.update(any(), any())).thenReturn(1);

        service.execute("T-1", 10L);

        verify(lotteryService, never()).placeAutoBet(anyLong(), any(), anyString());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<AutoProxyExecutionDO>> captor =
                ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(executionMapper).update(any(), captor.capture());
        assertThat(captor.getValue().getParamNameValuePairs().values().stream()
                .filter(LocalDateTime.class::isInstance).map(LocalDateTime.class::cast))
                .anySatisfy(next -> assertThat(next).isAfter(LocalDateTime.now()));
    }

    @Test
    void dueTaskRandomlyChoosesExactlyOneUsablePreset() {
        mockDueTask();
        PresetOrderDO first = preset("P-1", "大10");
        PresetOrderDO second = preset("P-2", "小10");
        when(presetOrderMapper.selectList(any())).thenReturn(List.of(first, second));
        when(lotteryService.prepareAutoProxyBet(anyLong(), anyString(), anyString()))
                .thenReturn(Map.of("balance", new BigDecimal("100"), "requiredAmount", new BigDecimal("10")));
        when(lotteryService.placeAutoBet(anyLong(), any(), anyString())).thenReturn(Map.of("orderId", "O-1"));

        service.execute("T-1", 10L);

        ArgumentCaptor<LotteryReqVO.PlaceBet> betCaptor = ArgumentCaptor.forClass(LotteryReqVO.PlaceBet.class);
        verify(lotteryService, times(1)).placeAutoBet(anyLong(), betCaptor.capture(), anyString());
        assertThat(betCaptor.getValue().getContent()).isIn(Set.of("大10", "小10"));
    }

    @Test
    void nineHundredFiftyShortageUsesTheMinimumOneThousandTopUp() {
        mockDueTask(new BigDecimal("50"), new BigDecimal("1000"));
        when(lotteryService.autoTopUpProxy(10L, "M-1", "20260809001", new BigDecimal("1000.00")))
                .thenReturn(Map.of("duplicate", false));
        LocalDateTime before = LocalDateTime.now();

        service.execute("T-1", 10L);

        verify(lotteryService).autoTopUpProxy(10L, "M-1", "20260809001", new BigDecimal("1000.00"));
        verify(lotteryService, never()).placeAutoBet(anyLong(), any(), anyString());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<AutoProxyExecutionDO>> captor =
                ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(executionMapper, times(2)).update(any(), captor.capture());
        LambdaUpdateWrapper<AutoProxyExecutionDO> deferred = captor.getAllValues().get(1);
        deferred.getSqlSegment();
        assertThat(deferred.getParamNameValuePairs().values()).contains("SCHEDULED", "P-1", "大1");
        assertThat(deferred.getParamNameValuePairs().values().stream()
                .filter(LocalDateTime.class::isInstance).map(LocalDateTime.class::cast))
                .anySatisfy(next -> assertThat(next).isBetween(before.plusSeconds(4),
                        LocalDateTime.now().plusSeconds(31)));
    }

    @Test
    void topUpRoundsAThreeThousandSixHundredShortageUpToFourThousand() {
        mockDueTask(new BigDecimal("1400"), new BigDecimal("5000"));
        when(lotteryService.autoTopUpProxy(10L, "M-1", "20260809001", new BigDecimal("4000.00")))
                .thenReturn(Map.of("duplicate", false));

        service.execute("T-1", 10L);

        verify(lotteryService).autoTopUpProxy(10L, "M-1", "20260809001", new BigDecimal("4000.00"));
        verify(lotteryService, never()).placeAutoBet(anyLong(), any(), anyString());
    }

    @Test
    void deferredTopUpTaskPlacesTheSamePresetAfterItsDelay() {
        AutoProxyExecutionDO task = mockDueTask(new BigDecimal("1000"), new BigDecimal("25"));
        task.setPresetOrderId("P-1");
        task.setContent("大1");
        task.setRequiredAmount(new BigDecimal("25.00"));
        task.setTopUpAmount(new BigDecimal("1000.00"));
        when(lotteryService.placeAutoBet(anyLong(), any(), anyString())).thenReturn(Map.of("orderId", "O-1"));

        service.execute("T-1", 10L);

        verify(lotteryService, never()).autoTopUpProxy(anyLong(), anyString(), anyString(), any());
        ArgumentCaptor<LotteryReqVO.PlaceBet> betCaptor = ArgumentCaptor.forClass(LotteryReqVO.PlaceBet.class);
        verify(lotteryService).placeAutoBet(anyLong(), betCaptor.capture(), anyString());
        assertThat(betCaptor.getValue().getContent()).isEqualTo("大1");
        assertThat(betCaptor.getValue().getPeriod()).isEqualTo("20260809001");
    }

    @Test
    void openingPeriodSkipsBotWhenCompletedOrderAlreadyExists() {
        IssueDO previous = new IssueDO();
        previous.setStatus("SETTLED");
        when(issueMapper.selectOne(any())).thenReturn(previous);
        when(memberMapper.selectList(any())).thenReturn(List.of(member()));
        MessageDO completed = new MessageDO();
        completed.setOrderId("O-1");
        when(messageMapper.selectOne(any())).thenReturn(completed);

        LotteryAutoProxyService.RunResult result = service.run(10L, "20260809001");

        assertThat(result.attempted()).isEqualTo(1);
        assertThat(result.scheduled()).isZero();
        verify(executionMapper, never()).insert(any(AutoProxyExecutionDO.class));
        verify(lotteryService, never()).placeAutoBet(anyLong(), any(), anyString());
    }

    private AutoProxyExecutionDO mockDueTask(BigDecimal balance, BigDecimal required) {
        AutoProxyExecutionDO task = mockDueTask();
        when(lotteryService.prepareAutoProxyBet(10L, "M-1", "大1"))
                .thenReturn(Map.of("balance", balance, "requiredAmount", required));
        return task;
    }

    private AutoProxyExecutionDO mockDueTask() {
        AutoProxyExecutionDO task = new AutoProxyExecutionDO();
        task.setId("T-1");
        task.setUserId(10L);
        task.setMemberId("M-1");
        task.setPeriod("20260809001");
        task.setStatus("SCHEDULED");
        task.setVersion(0);
        task.setAttemptCount(0);
        task.setScheduledAt(LocalDateTime.now().minusSeconds(1));
        when(executionMapper.selectOne(any())).thenReturn(task);
        when(executionMapper.update(any(), any())).thenReturn(1);
        when(memberMapper.selectOne(any())).thenReturn(member());
        when(messageMapper.selectOne(any())).thenReturn(null);
        lenient().when(presetOrderMapper.selectList(any())).thenReturn(List.of(preset()));
        return task;
    }

    private PresetOrderDO preset() {
        PresetOrderDO preset = new PresetOrderDO();
        preset.setId("P-1");
        preset.setContent("大1");
        preset.setEnabled(false);
        return preset;
    }

    private PresetOrderDO preset(String id, String content) {
        PresetOrderDO preset = new PresetOrderDO();
        preset.setId(id);
        preset.setContent(content);
        preset.setEnabled(false);
        return preset;
    }

    private MemberDO member() {
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setName("自动托1");
        member.setUserId(10L);
        member.setMemberType("BOT");
        member.setAutoProxy(true);
        member.setAutoBetEnabled(true);
        member.setAutoTopUpAmount(new BigDecimal("1000"));
        return member;
    }

}
