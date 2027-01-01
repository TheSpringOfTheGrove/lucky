package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.framework.common.pojo.PageResult;
import com.hnz.luck5.module.lottery.controller.admin.vo.LotteryReqVO;
import com.hnz.luck5.module.lottery.controller.app.vo.LotteryRoomReqVO;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public interface LotteryService {

    Map<String, Object> getBootstrap();

    Map<String, Object> initializeOwner(Long userId);

    Map<String, Object> initializeAutoProxyData(Long userId);

    void setSwitch(String key, Boolean value);

    void setRoom(Boolean open);

    void saveConfig(LotteryReqVO.Config reqVO);

    Map<String, Object> testConfig(LotteryReqVO.Config reqVO);

    Map<String, Object> verifyMarketConnectionAsync();

    Map<String, Object> syncMarket();

    Map<String, Object> getMarketConnectionSnapshot();

    void saveLinks(LotteryReqVO.LinkConfig reqVO);

    void saveChimaConfig(LotteryReqVO.ChimaConfig reqVO);

    void bindIntegration(String key, LotteryReqVO.Integration reqVO);

    void unbindIntegration(String key);

    String saveMember(LotteryReqVO.Member reqVO);

    List<Map<String, Object>> getMembers();

    List<Map<String, Object>> getMemberSnapshots();

    List<Map<String, Object>> getMemberStatistics(Integer timeType);

    List<Map<String, Object>> getRebateMembers();

    void transferMember(String id, LotteryReqVO.Transfer reqVO);

    String createAmountRequest(String id, LotteryReqVO.Transfer reqVO);

    List<Map<String, Object>> getAmountRecords();

    Map<String, Object> getAmountRecordPage(LotteryReqVO.AmountRecordPage reqVO);

    PageResult<Map<String, Object>> getOrders(LotteryReqVO.OrderPage reqVO);

    Map<String, Object> getOrderItems(String id, LotteryReqVO.OrderItemPage reqVO);

    Map<String, Object> getOrderHistory(LotteryReqVO.OrderHistoryPage reqVO);

    List<Map<String, Object>> getDrawHistory(String period);

    Map<String, Object> getMemberDetails(String id);

    Map<String, String> getMemberLinks(String id, String origin);

    Map<String, String> rotateMemberLink(String id, String origin);

    /** Resolves the public short-link token to the group room URL, or null when it has expired. */
    String resolveMemberShortLink(String code, String origin);

    void clearMemberFingerprint(String id);

    int clearAllFingerprints();

    int changeMemberAvatar(String id);

    int clearAllMemberFlows(String password);

    void clearMember(String id);

    Map<String, Object> getMemberDeletionCheck(String id);

    void deleteMember(String id);

    void saveDiscounts(LotteryReqVO.Discounts reqVO);

    Map<String, Object> getDefaultRebateRates();

    void saveDefaultRebateRates(LotteryReqVO.RebateDefaults reqVO);

    Map<String, Object> applyRebates();

    List<Map<String, Object>> getChimaRecords();

    void clearChimaRecords(String password);

    void auditAmount(String id, LotteryReqVO.Audit reqVO);

    Map<String, Object> placeBet(LotteryReqVO.PlaceBet reqVO);

    Map<String, Object> placeAutoBet(Long userId, LotteryReqVO.PlaceBet reqVO, String actor);

    Map<String, Object> prepareAutoProxyBet(Long userId, String memberId, String content);

    Map<String, Object> autoTopUpProxy(Long userId, String memberId, String period, BigDecimal amount);

    Map<String, Object> cancelOrder(String id);

    Map<String, Object> reviewMarketOrder(String id, LotteryReqVO.MarketReview reqVO);

    Map<String, Object> settlePeriod(String period, LotteryReqVO.Settle reqVO);

    Map<String, Object> settlePeriodForUser(Long userId, String period, String result, String actor);

    void publishVerifiedDrawForUser(Long userId, String period, String result);

    void repairRecentSettledDrawMessagesForUser(Long userId);

    void handleMarketIssueOpened(Long userId, String period);

    Map<String, Object> getIssueStatus();

    void setIssueStatus(String period, String status);

    int settlePendingIssues();

    PageResult<Map<String, Object>> getMessages(LotteryReqVO.MessagePage reqVO);

    Map<String, Object> processIncomingMessage(LotteryReqVO.IncomingMessage reqVO);

    List<Map<String, Object>> getOdds();

    void saveOdds(LotteryReqVO.Odds reqVO);

    String savePresetOrder(LotteryReqVO.PresetOrder reqVO);

    void deletePresetOrder(String id);

    String saveQuickCommand(LotteryReqVO.QuickCommand reqVO);

    void deleteQuickCommand(String id);

    String saveFollowOrder(LotteryReqVO.FollowOrder reqVO);

    void deleteFollowOrder(String id);

    void markMessage(Long id, String status);

    Map<String, Object> getRoomSession(LotteryRoomReqVO.Credential reqVO);

    boolean getRoomDrawPushStatus(LotteryRoomReqVO.DrawPushEndpoint reqVO);

    void subscribeRoomDrawPush(LotteryRoomReqVO.DrawPushSubscription reqVO);

    void unsubscribeRoomDrawPush(LotteryRoomReqVO.DrawPushEndpoint reqVO);

    Map<String, Object> getRoomDrawState(LotteryRoomReqVO.Credential reqVO);

    Map<String, Object> getRoomMessageHistory(LotteryRoomReqVO.MessageHistory reqVO);

    String getRoomDrawImage(LotteryRoomReqVO.Credential reqVO, Long messageId);

    List<Map<String, Object>> getRoomBetReplies(LotteryRoomReqVO.BetReplies reqVO);

    Map<String, Object> roomPlaceBet(LotteryRoomReqVO.Bet reqVO);

    Map<String, Object> previewRoomBet(LotteryRoomReqVO.PreviewBet reqVO);

    Map<String, Object> processRoomMessage(LotteryRoomReqVO.Message reqVO);

    /** Internal real-player placement used by one durable fixed-instruction follow execution. */
    Map<String, Object> placePlayerFollowBet(Long userId, String memberId, String period,
                                             String content, String channel, String followId, String executionId);

    Map<String, Object> previewRoomMartingale(LotteryRoomReqVO.MartingalePreview reqVO);

    Map<String, Object> saveRoomMartingale(LotteryRoomReqVO.MartingaleSave reqVO);

    List<Map<String, Object>> getRoomMartingales(LotteryRoomReqVO.Credential reqVO);

    Map<String, Object> controlRoomMartingale(String id, LotteryRoomReqVO.MartingaleControl reqVO);

    void deleteRoomMartingale(String id, LotteryRoomReqVO.Credential reqVO);

    /** Internal durable martingale placement. It still uses the normal player order and finance path. */
    Map<String, Object> placeMartingaleBet(Long userId, String memberId, String period, String content,
                                           String channel, String planId, String executionId,
                                           String expectedSelectionHash);

    Map<String, Object> createRoomAmountRequest(LotteryRoomReqVO.Amount reqVO);

    Map<String, Object> cancelRoomOrder(String orderId, LotteryRoomReqVO.Credential reqVO);
}
