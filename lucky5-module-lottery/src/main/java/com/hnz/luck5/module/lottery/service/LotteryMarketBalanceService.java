package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.module.lottery.dal.dataobject.LotteryConfigDO;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

import static com.hnz.luck5.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.MARKET_ACCOUNT_NOT_READY;

/** Performs a read-only, real-time balance check before an external-market order can be created. */
@Service
public class LotteryMarketBalanceService {

    @Resource private Wa55MarketOrderClient marketClient;
    @Resource private MarketCredentialService credentialService;

    public void requireSufficient(LotteryConfigDO config, BigDecimal requiredAmount) {
        if (requiredAmount == null || requiredAmount.signum() <= 0) {
            return;
        }
        Wa55MarketOrderClient.AccountSnapshot snapshot = marketClient.readBalance(new Wa55MarketOrderClient.Credentials(
                config.getUpstreamUrl(), config.getUpstreamAccount(),
                credentialService.decrypt(config.getMarketPasswordEncrypted())));
        BigDecimal balance = snapshot.balance();
        if (balance == null) {
            throw exception(MARKET_ACCOUNT_NOT_READY);
        }
        if (balance.compareTo(requiredAmount) < 0) {
            throw new InsufficientBalanceException(balance, requiredAmount);
        }
    }

    /** Carries the exact read-only market snapshot into the player-facing rejection without a second read. */
    public static final class InsufficientBalanceException extends RuntimeException {

        private final BigDecimal availableBalance;
        private final BigDecimal requiredAmount;

        public InsufficientBalanceException(BigDecimal availableBalance, BigDecimal requiredAmount) {
            super("External market balance is insufficient");
            this.availableBalance = availableBalance;
            this.requiredAmount = requiredAmount;
        }

        public BigDecimal getAvailableBalance() {
            return availableBalance;
        }

        public BigDecimal getRequiredAmount() {
            return requiredAmount;
        }
    }
}
