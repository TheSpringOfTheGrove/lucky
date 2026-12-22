package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.ChimaRecordDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.SwitchSettingDO;
import com.hnz.luck5.module.lottery.dal.dataobject.SystemStateDO;
import com.hnz.luck5.module.lottery.dal.mysql.ChimaRecordMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import com.hnz.luck5.module.lottery.dal.mysql.SwitchSettingMapper;
import com.hnz.luck5.module.lottery.dal.mysql.SystemStateMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LotteryDailyFlowClearServiceTest {

    @Mock private SwitchSettingMapper switchSettingMapper;
    @Mock private SystemStateMapper systemStateMapper;
    @Mock private MemberMapper memberMapper;
    @Mock private ChimaRecordMapper chimaRecordMapper;
    @InjectMocks private LotteryDailyFlowClearService service;

    @Test
    void clearsStatisticsWithoutChangingBalanceAndIsIdempotentForTheSameCutoff() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 11, 18, 6, 50);
        SwitchSettingDO setting = new SwitchSettingDO();
        setting.setEnabled(true);
        SystemStateDO state = new SystemStateDO();
        state.setId(1L);
        state.setUserId(7L);
        state.setChimaClearedAt(cutoff.minusDays(1));
        MemberDO member = new MemberDO();
        member.setId("member-1");
        member.setUserId(7L);
        member.setBalance(new BigDecimal("123.45"));
        member.setTotalBet(new BigDecimal("88.00"));
        member.setProfitLoss(new BigDecimal("-12.00"));
        member.setVersion(3);
        ChimaRecordDO chima = new ChimaRecordDO();
        chima.setId("chima-1");
        chima.setUserId(7L);
        chima.setFakeAmount(new BigDecimal("30.00"));
        chima.setTotalWin(new BigDecimal("10.00"));

        when(switchSettingMapper.selectOne(any())).thenReturn(setting);
        when(systemStateMapper.selectOne(any())).thenReturn(state);
        when(memberMapper.selectList(any())).thenReturn(List.of(member));
        when(chimaRecordMapper.selectList(any())).thenReturn(List.of(chima));

        assertThat(service.clearDailyIfEnabled(7L, cutoff)).isEqualTo(1);
        assertThat(service.clearDailyIfEnabled(7L, cutoff)).isZero();

        assertThat(member.getBalance()).isEqualByComparingTo("123.45");
        assertThat(member.getTotalBet()).isEqualByComparingTo("0.00");
        assertThat(member.getProfitLoss()).isEqualByComparingTo("0.00");
        assertThat(member.getFlowClearedAt()).isEqualTo(cutoff);
        assertThat(member.getVersion()).isEqualTo(4);
        assertThat(chima.getFakeAmount()).isEqualByComparingTo("0.00");
        assertThat(chima.getTotalWin()).isEqualByComparingTo("0.00");
        assertThat(state.getChimaClearedAt()).isEqualTo(cutoff);
        verify(memberMapper, times(1)).selectList(any());
        verify(memberMapper, times(1)).updateById(member);
        verify(chimaRecordMapper, times(1)).updateById(chima);
        verify(systemStateMapper, times(1)).updateById(state);
    }

    @Test
    void doesNothingWhenSwitchIsDisabled() {
        SwitchSettingDO setting = new SwitchSettingDO();
        setting.setEnabled(false);
        when(switchSettingMapper.selectOne(any())).thenReturn(setting);

        assertThat(service.clearDailyIfEnabled(7L, LocalDateTime.now())).isZero();

        verifyNoInteractions(systemStateMapper, memberMapper, chimaRecordMapper);
    }

    @Test
    void manualClearAlwaysRunsEvenWhenDailyCutoffWasAlreadyRecorded() {
        LocalDateTime oldCutoff = LocalDateTime.of(2026, 11, 18, 6, 50);
        LocalDateTime manualCutoff = oldCutoff.plusHours(2);
        SystemStateDO state = new SystemStateDO();
        state.setId(1L);
        state.setUserId(7L);
        state.setChimaClearedAt(oldCutoff);
        when(systemStateMapper.selectOne(any())).thenReturn(state);
        when(memberMapper.selectList(any())).thenReturn(List.of());
        when(chimaRecordMapper.selectList(any())).thenReturn(List.of());

        assertThat(service.clearNow(7L, manualCutoff)).isZero();

        assertThat(state.getChimaClearedAt()).isEqualTo(manualCutoff);
        verify(systemStateMapper).updateById(state);
        verify(switchSettingMapper, never()).selectOne(any());
    }
}
