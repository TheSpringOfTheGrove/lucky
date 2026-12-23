package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.MartingalePlanDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OddDO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LotteryMartingaleServiceTest {

    private final LotteryMartingaleService service = new LotteryMartingaleService(
            null, null, null, null, new LotteryBettingService());

    @Test
    void shouldRewriteEverySubCommandWithoutMergingDuplicates() {
        String source = "千1百2二定各1，千1百2二定各1\n24567861倒二定/1";

        assertThat(service.rewriteContent(source, new BigDecimal("3.50"))).isEqualTo(
                "千1百2二定各3.5\n千1百2二定各3.5\n24567861倒二定/3.5");
    }

    @Test
    void shouldContinueMultiplierBeyondStoredDisplayLevels() {
        MartingalePlanDO plan = new MartingalePlanDO();
        plan.setMultiplier(2);
        plan.setAmountsJson("[1,2,4,8,16,32,64,128,256,512]");

        assertThat(service.amountFor(plan, 0)).isEqualByComparingTo("1.00");
        assertThat(service.amountFor(plan, 10)).isEqualByComparingTo("1024.00");
        assertThat(service.amountFor(plan, 11)).isEqualByComparingTo("2048.00");
    }

    @Test
    void shouldAllowAutoProxyMemberToPreviewMartingale() {
        MemberDO member = new MemberDO();
        member.setAutoProxy(true);
        member.setMemberType("BOT");
        OddDO odd = new OddDO();
        odd.setCode("regex1d");
        odd.setPlay("一定位");
        odd.setItem("");
        odd.setRate(new BigDecimal("9"));
        odd.setMinLimit(new BigDecimal("0.1"));
        odd.setMaxLimit(new BigDecimal("10000"));
        odd.setStatus("启用");

        Map<String, Object> preview = service.preview(member, "1各0.1", List.of(odd));

        assertThat(preview.get("count")).isEqualTo(1);
        assertThat(preview.get("baseAmount")).isEqualTo(new BigDecimal("0.10"));
    }
}
