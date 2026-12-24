package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OperationLogDO;
import com.hnz.luck5.module.lottery.dal.mysql.OperationLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
@RequiredArgsConstructor
public class LotteryMemberMaintenanceLogService {

    private final OperationLogMapper operationLogMapper;

    /** Called inside the maintenance transaction with the locked, pre-operation balances. */
    public void record(MemberDO member, String operator, String operation) {
        OperationLogDO log = new OperationLogDO();
        log.setUserId(member.getUserId());
        log.setOperator(operator);
        log.setMember(member.getName());
        log.setAction(operation + "，余分：" + points(member.getBalance())
                + "，投分：" + points(member.getTotalBet()) + "，盈亏：" + points(member.getProfitLoss()));
        operationLogMapper.insert(log);
    }

    private static String points(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
