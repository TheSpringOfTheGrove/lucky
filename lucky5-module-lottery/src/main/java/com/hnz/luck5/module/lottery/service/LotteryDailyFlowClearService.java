package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hnz.luck5.framework.datapermission.core.util.DataPermissionUtils;
import com.hnz.luck5.module.lottery.dal.dataobject.ChimaRecordDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.SwitchSettingDO;
import com.hnz.luck5.module.lottery.dal.dataobject.SystemStateDO;
import com.hnz.luck5.module.lottery.dal.mysql.ChimaRecordMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import com.hnz.luck5.module.lottery.dal.mysql.SwitchSettingMapper;
import com.hnz.luck5.module.lottery.dal.mysql.SystemStateMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Resets only the current flow window. Orders, balance ledgers and member balances remain immutable.
 */
@Service
@RequiredArgsConstructor
public class LotteryDailyFlowClearService {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final String DAILY_CLEAR = "dailyClear";

    private final SwitchSettingMapper switchSettingMapper;
    private final SystemStateMapper systemStateMapper;
    private final MemberMapper memberMapper;
    private final ChimaRecordMapper chimaRecordMapper;
    private final LotteryMemberMaintenanceLogService memberMaintenanceLogService;

    /** Executes at most once for this owner and cutoff, and only while the switch is still enabled. */
    @Transactional(rollbackFor = Exception.class)
    public int clearDailyIfEnabled(Long userId, LocalDateTime cutoff) {
        SwitchSettingDO setting = DataPermissionUtils.executeIgnore(() -> switchSettingMapper.selectOne(
                new LambdaQueryWrapper<SwitchSettingDO>().eq(SwitchSettingDO::getUserId, userId)
                        .eq(SwitchSettingDO::getSettingKey, DAILY_CLEAR).last("LIMIT 1")));
        if (setting == null || !Boolean.TRUE.equals(setting.getEnabled())) return 0;

        SystemStateDO state = lockOwnerState(userId);
        if (state.getChimaClearedAt() != null && !state.getChimaClearedAt().isBefore(cutoff)) return 0;
        return clearLocked(userId, cutoff, state, "system", "清操作（自动）");
    }

    /** Password and operator authorization are checked by the caller. */
    @Transactional(rollbackFor = Exception.class)
    public int clearNow(Long userId, LocalDateTime cutoff, String operator) {
        return clearLocked(userId, cutoff, lockOwnerState(userId), operator, "清操作（批量）");
    }

    private int clearLocked(Long userId, LocalDateTime cutoff, SystemStateDO state, String operator,
                            String operation) {
        List<MemberDO> members = DataPermissionUtils.executeIgnore(() -> memberMapper.selectList(
                new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getUserId, userId)
                        .orderByAsc(MemberDO::getId).last("FOR UPDATE")));
        for (MemberDO member : members) {
            memberMaintenanceLogService.record(member, operator, operation);
            member.setTotalBet(ZERO);
            member.setProfitLoss(ZERO);
            member.setFlowClearedAt(cutoff);
            member.setVersion(value(member.getVersion(), 0) + 1);
            memberMapper.updateById(member);
        }

        List<ChimaRecordDO> chimaRecords = DataPermissionUtils.executeIgnore(() -> chimaRecordMapper.selectList(
                new LambdaQueryWrapper<ChimaRecordDO>().eq(ChimaRecordDO::getUserId, userId)
                        .orderByAsc(ChimaRecordDO::getId).last("FOR UPDATE")));
        for (ChimaRecordDO record : chimaRecords) {
            record.setFakeAmount(ZERO);
            record.setTotalWin(ZERO);
            chimaRecordMapper.updateById(record);
        }

        state.setChimaClearedAt(cutoff);
        systemStateMapper.updateById(state);
        return members.size();
    }

    private SystemStateDO lockOwnerState(Long userId) {
        SystemStateDO state = DataPermissionUtils.executeIgnore(() -> systemStateMapper.selectOne(
                new LambdaQueryWrapper<SystemStateDO>().eq(SystemStateDO::getUserId, userId)
                        .last("LIMIT 1 FOR UPDATE")));
        if (state == null) throw new IllegalStateException("老板盘口状态不存在: " + userId);
        return state;
    }

    private <T> T value(T current, T fallback) {
        return current == null ? fallback : current;
    }
}
