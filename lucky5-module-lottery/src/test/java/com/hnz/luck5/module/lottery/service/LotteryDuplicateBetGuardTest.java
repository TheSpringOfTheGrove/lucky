package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.framework.common.exception.ServiceException;
import com.hnz.luck5.framework.tenant.core.context.TenantContextHolder;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.BET_DUPLICATE_TOO_SOON;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LotteryDuplicateBetGuardTest {

    private LotteryDuplicateBetGuard guard;
    private ValueOperations<String, String> values;
    private MemberDO member;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        TenantContextHolder.setTenantId(1L);
        guard = new LotteryDuplicateBetGuard();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        ReflectionTestUtils.setField(guard, "stringRedisTemplate", redis);
        member = new MemberDO();
        member.setId("M-1");
        member.setUserId(7L);
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    void rejectsWhenTheSameMemberCommandKeyAlreadyExists() {
        when(values.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(10)))).thenReturn(false);

        assertThatThrownBy(() -> guard.check(member, "7799\n7999\n7779倒各0.1"))
                .isInstanceOfSatisfying(ServiceException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(BET_DUPLICATE_TOO_SOON.getCode()));
    }

    @Test
    void ignoresWhitespaceDifferencesWhenBuildingTheDuplicateKey() {
        when(values.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(10)))).thenReturn(true);

        guard.check(member, "7799\r\n7999\r\n7779倒各0.1");
        guard.check(member, " 7799 7999 7779倒各0.1 ");

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(values, times(2)).setIfAbsent(keys.capture(), eq("1"), eq(Duration.ofSeconds(10)));
        assertThat(keys.getAllValues()).hasSize(2).allMatch(keys.getAllValues().get(0)::equals);
    }
}
