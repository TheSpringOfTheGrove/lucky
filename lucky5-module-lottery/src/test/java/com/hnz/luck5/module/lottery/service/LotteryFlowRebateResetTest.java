package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LotteryFlowRebateResetTest {

    @Test
    void flowRebateResetsAccumulatedFlowSoTheNextBetStartsFromZero() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(),
                "flow-rebate-reset-member-test"), MemberDO.class);
        LotteryServiceImpl service = new LotteryServiceImpl();
        MemberMapper memberMapper = mock(MemberMapper.class);
        ReflectionTestUtils.setField(service, "memberMapper", memberMapper);
        when(memberMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setUserId(7L);
        member.setTotalBet(new BigDecimal("4581.70"));
        member.setVersion(3);

        ReflectionTestUtils.invokeMethod(service, "resetAccumulatedFlow", member);

        assertThat(member.getTotalBet()).isEqualByComparingTo("0.00");
        assertThat(member.getVersion()).isEqualTo(4);
        verify(memberMapper).update(isNull(), any(LambdaUpdateWrapper.class));
    }
}
