package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.LotteryConfigDO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.*;

class LotteryMarketBalanceServiceTest {

    private final Wa55MarketOrderClient marketClient = mock(Wa55MarketOrderClient.class);
    private final MarketCredentialService credentialService = mock(MarketCredentialService.class);
    private final LotteryMarketBalanceService service = new LotteryMarketBalanceService();
    private final LotteryConfigDO config = new LotteryConfigDO();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "marketClient", marketClient);
        ReflectionTestUtils.setField(service, "credentialService", credentialService);
        config.setUpstreamUrl("https://market.example");
        config.setUpstreamAccount("owner");
        config.setMarketPasswordEncrypted("encrypted");
        when(credentialService.decrypt("encrypted")).thenReturn("password");
    }

    @Test
    void rejectsBeforeOrderingWhenExternalBalanceIsInsufficient() {
        when(marketClient.readBalance(any())).thenReturn(snapshot("8.99"));

        assertThatThrownBy(() -> service.requireSufficient(config, new BigDecimal("9.00")))
                .isInstanceOfSatisfying(LotteryMarketBalanceService.InsufficientBalanceException.class, ex -> {
                    org.assertj.core.api.Assertions.assertThat(ex.getAvailableBalance())
                            .isEqualByComparingTo("8.99");
                    org.assertj.core.api.Assertions.assertThat(ex.getRequiredAmount())
                            .isEqualByComparingTo("9.00");
                });
    }

    @Test
    void allowsEqualBalanceAndSkipsReadForFullyLocalRouting() {
        when(marketClient.readBalance(any())).thenReturn(snapshot("9.00"));

        assertThatCode(() -> service.requireSufficient(config, new BigDecimal("9.00")))
                .doesNotThrowAnyException();
        verify(marketClient).readBalance(any());

        reset(marketClient);
        service.requireSufficient(config, BigDecimal.ZERO);
        verifyNoInteractions(marketClient);
    }

    private Wa55MarketOrderClient.AccountSnapshot snapshot(String balance) {
        return new Wa55MarketOrderClient.AccountSnapshot("https://market.example", "owner",
                new BigDecimal(balance));
    }
}
