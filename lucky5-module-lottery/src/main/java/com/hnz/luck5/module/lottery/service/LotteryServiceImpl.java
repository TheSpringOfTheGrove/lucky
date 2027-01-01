package com.hnz.luck5.module.lottery.service;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONUtil;
import cn.hutool.json.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hnz.luck5.framework.common.exception.ServiceException;
import com.hnz.luck5.framework.datapermission.core.util.DataPermissionUtils;
import com.hnz.luck5.framework.common.pojo.PageResult;
import com.hnz.luck5.framework.mybatis.core.util.MyBatisUtils;
import com.hnz.luck5.framework.security.core.service.SecurityFrameworkService;
import com.hnz.luck5.framework.security.core.util.SecurityFrameworkUtils;
import com.hnz.luck5.framework.tenant.core.context.TenantContextHolder;
import com.hnz.luck5.framework.tenant.core.util.TenantUtils;
import com.hnz.luck5.module.lottery.controller.admin.vo.LotteryReqVO;
import com.hnz.luck5.module.lottery.controller.app.vo.LotteryRoomReqVO;
import com.hnz.luck5.module.lottery.dal.dataobject.*;
import com.hnz.luck5.module.lottery.dal.mysql.*;
import com.hnz.luck5.module.system.dal.dataobject.user.AdminUserDO;
import com.hnz.luck5.module.system.service.user.AdminGoldService;
import com.hnz.luck5.module.system.service.user.AdminUserService;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.hnz.luck5.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.*;

@Service
@Validated
public class LotteryServiceImpl implements LotteryService {

    private static final Logger LOGGER = LoggerFactory.getLogger(LotteryServiceImpl.class);
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final int LARGE_BET_LOG_ITEM_THRESHOLD = 1_000;
    private static final int REBATE_SNAPSHOT_BATCH_SIZE = 8;
    /** Local orders persist one immutable expanded-JSON snapshot per submitted sub-command. */
    private static final String COMPACT_SNAPSHOT_PLAY = "JSON快照";
    private static final int COMPACT_SNAPSHOT_VERSION = 1;
    private static final Long DEFAULT_OWNER_USER_ID = 1L;
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Set<String> INTEGRATION_KEYS = Set.of("blueWhale", "fish", "wechat");
    private static final String MEMBER_REAL = "REAL";
    private static final String MEMBER_BOT = "BOT";
    private static final String TYPE_PLAYER = "PLAYER";
    private static final String TYPE_AUTO_PROXY = "AUTO_PROXY";
    private static final String COMMAND_SETTLEMENT = "SETTLEMENT";
    private static final String COMMAND_PAYOUT_SUMMARY = "PAYOUT_SUMMARY";
    private static final String COMMAND_PERIOD_SUMMARY = "PERIOD_SUMMARY";
    private static final String COMMAND_DRAW_RESULT = "DRAW_RESULT";
    private static final String COMMAND_DAILY_CLOSING_GREETING = "DAILY_CLOSING_GREETING";
    private static final Set<String> DRAW_RESULT_COMMANDS = Set.of("DRAW", "DRAW_RESULT", "LOTTERY_RESULT");
    private static final String ROOM_MODE_GROUP = "GROUP";
    private static final String ROOM_MODE_PRIVATE = "PRIVATE";
    private static final String CHANNEL_WEB_GROUP = "网页群";
    private static final String CHANNEL_WEB_PRIVATE = "网页私聊";
    private static final String SHORT_LINK_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final int SHORT_LINK_LENGTH = 9;
    /** Each value maps to one bundled player-avatar image in the public room UI. */
    private static final int PLAYER_AVATAR_COUNT = LotteryMemberAvatar.COUNT;
    private static final Duration MEMBER_HEARTBEAT_WRITE_INTERVAL = Duration.ofSeconds(15);
    private static final Duration MEMBER_ONLINE_TIMEOUT = Duration.ofSeconds(90);
    private static final LocalTime MEMBER_STATISTICS_OPEN_TIME = LocalTime.of(8, 0);
    private static final LocalTime MEMBER_STATISTICS_CLOSE_TIME = LocalTime.of(5, 0);
    private static final Duration ROOM_CLIENT_TIME_TOLERANCE = Duration.ofMinutes(10);

    private static final Duration ROOM_SHARED_READ_TTL = Duration.ofMillis(500);
    private static final int ROOM_SHARED_READ_LIMIT = 256;

    // Only owner-wide read models are shared. Credential and command checks still hit their normal paths.
    private final Cache<RoomReadKey, RoomOwnerSnapshot> roomOwnerSnapshots = Caffeine.newBuilder()
            .maximumSize(ROOM_SHARED_READ_LIMIT).expireAfterWrite(ROOM_SHARED_READ_TTL).build();
    private final Cache<RoomReadKey, RoomGroupTimeline> roomGroupTimelines = Caffeine.newBuilder()
            .maximumSize(ROOM_SHARED_READ_LIMIT).expireAfterWrite(ROOM_SHARED_READ_TTL).build();

    private record RoomReadKey(Long tenantId, Long ownerId, String period, String status,
                       LocalDateTime openedAt, LocalDateTime settledAt) {
        static RoomReadKey forIssue(Long tenantId, Long ownerId, IssueDO issue) {
            return new RoomReadKey(tenantId, ownerId,
                    issue == null ? null : issue.getPeriod(), issue == null ? null : issue.getStatus(),
                    issue == null ? null : issue.getOpenedAt(), issue == null ? null : issue.getSettledAt());
        }
    }

    private record RoomOwnerSnapshot(long onlineMembers, Map<String, Integer> avatarsById,
                                     Map<String, Integer> avatarsByName, String latestDrawPeriod,
                                     List<Map<String, Object>> draws, List<MessageDO> drawMessages,
                                     List<Map<String, Object>> transitions, List<Map<String, Object>> commands) {
    }

    private record RoomGroupTimeline(List<MessageDO> messages, List<MessageDO> legacyTransfers) {
    }

    private record BetResult(Long messageId, String orderId, String member, String period, BigDecimal amount,
                             BigDecimal balance, int itemCount, int periodSequence,
                             List<LotteryBettingService.ParsedBet> items, String status, String deliveryMode,
                             String marketStatus, boolean duplicate, String reply) {
    }

    private record CancelResult(String id, String status, BigDecimal refunded) {
    }

    private record CurrentCancelResult(String period, int matched, int cancelled, int pending, int rejected) {
    }

    private record CompactBet(String play, String selection, BigDecimal amount, BigDecimal odds,
                              Boolean won, BigDecimal payout) {
    }

    private record SettlementOrderPlan(OrderDO order, List<BetItemDO> items, BigDecimal payout) {
    }

    private record RoomAccess(MemberDO member, String mode) {
        String channel() {
            return ROOM_MODE_PRIVATE.equals(mode) ? CHANNEL_WEB_PRIVATE : CHANNEL_WEB_GROUP;
        }
    }

    private record HistoryRange(LocalDateTime start, LocalDateTime end) {
    }

    @Resource private LotteryConfigMapper lotteryConfigMapper;
    @Resource private SystemStateMapper systemStateMapper;
    @Resource private MarketConnectionMapper marketConnectionMapper;
    @Resource private LinkConfigMapper linkConfigMapper;
    @Resource private ChimaConfigMapper chimaConfigMapper;
    @Resource private SwitchSettingMapper switchSettingMapper;
    @Resource private IntegrationMapper integrationMapper;
    @Resource private OddMapper oddMapper;
    @Resource private MemberMapper memberMapper;
    @Resource private AmountRecordMapper amountRecordMapper;
    @Resource private OrderMapper orderMapper;
    @Resource private BetItemMapper betItemMapper;
    @Resource private MarketRouteItemMapper marketRouteItemMapper;
    @Resource private DrawMapper drawMapper;
    @Resource private IssueMapper issueMapper;
    @Resource private IssueTransitionMapper issueTransitionMapper;
    @Resource private PresetOrderMapper presetOrderMapper;
    @Resource private QuickCommandMapper quickCommandMapper;
    @Resource private FollowOrderMapper followOrderMapper;
    @Resource private OperationLogMapper operationLogMapper;
    @Resource private LotteryMemberMaintenanceLogService memberMaintenanceLogService;
    @Resource private MessageMapper messageMapper;
    @Resource private RebateRecordMapper rebateRecordMapper;
    @Resource private BalanceLedgerMapper balanceLedgerMapper;
    @Resource private ChimaRecordMapper chimaRecordMapper;
    @Resource private LotteryBettingService bettingService;
    @Resource private LotteryRoomMessagePolicy roomMessagePolicy;
    @Resource private LotteryPlayerFollowService playerFollowService;
    @Resource private LotteryRobotReplyTemplate robotReplyTemplate;
    @Resource private LotteryDrawHistoryImageRenderer drawHistoryImageRenderer;
    @Resource private LotteryPeriodSummaryService periodSummaryService;
    @Resource private LotteryIssueFreshnessPolicy issueFreshnessPolicy;
    @Resource private LotteryRebateCalculator rebateCalculator;
    @Resource private LotteryChimaCalculator chimaCalculator;
    @Resource private LotteryOwnerInitializationService ownerInitializationService;
    @Resource private LotteryAutoProxySeedService autoProxySeedService;
    @Resource private LotteryDrawVerificationService drawVerificationService;
    @Resource private LotteryBalanceLedgerService balanceLedgerService;
    @Resource private LotteryDuplicateBetGuard duplicateBetGuard;
    @Resource private MarketCredentialService marketCredentialService;
    @Resource private LotteryMarketSyncService marketSyncService;
    @Resource private LotteryMarketRoutingService marketRoutingService;
    @Resource private LotteryMarketBalanceService marketBalanceService;
    @Resource private LotteryBatchInsertService batchInsertService;
    @Resource private LotteryMarketOrderStateService marketOrderStateService;
    @Resource private LotteryMemberDeletionGuard memberDeletionGuard;
    @Resource private LotteryDailyFlowClearService dailyFlowClearService;
    @Resource private LotteryPlayerLinkDomainPool playerLinkDomainPool;
    @Resource private PlatformTransactionManager transactionManager;
    @Resource private Wa55MarketOrderClient marketOrderClient;
    @Resource private SecurityFrameworkService securityFrameworkService;
    @Resource private AdminGoldService adminGoldService;
    @Resource private AdminUserService adminUserService;
    @Resource private ApplicationEventPublisher eventPublisher;

    @Override
    public Map<String, Object> getBootstrap() {
        Long loginUserId = SecurityFrameworkUtils.getLoginUserId();
        if (loginUserId != null && !securityFrameworkService.hasRole("super_admin")) {
            AdminUserDO loginUser = adminUserService.getUser(loginUserId);
            if (loginUser != null && !"AGENT".equals(loginUser.getAccountType())) {
                ownerInitializationService.initializeAutomatically(TenantContextHolder.getRequiredTenantId(),
                        loginUserId, loginUser.getUsername());
            }
        }
        LotteryConfigDO config = findUserConfig(loginUserId);
        SystemStateDO state = first(systemStateMapper.selectList(null));
        MarketConnectionDO market = findUserMarket(loginUserId);
        IssueDO currentIssue = loginUserId == null ? null : DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, loginUserId)
                        .orderByDesc(IssueDO::getPeriod).last("LIMIT 1")));
        List<IssueDO> drawAlerts = loginUserId == null ? List.of() : DataPermissionUtils.executeIgnore(() ->
                issueMapper.selectList(new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, loginUserId)
                        .and(wrapper -> wrapper.in(IssueDO::getStatus, "DRAW_ABNORMAL", "DRAW_PENDING")
                                .or().ne(IssueDO::getError, ""))
                        .orderByDesc(IssueDO::getPeriod).last("LIMIT 20")));
        LinkConfigDO links = loginUserId == null ? null : DataPermissionUtils.executeIgnore(() ->
                linkConfigMapper.selectOne(new LambdaQueryWrapper<LinkConfigDO>()
                        .eq(LinkConfigDO::getUserId, loginUserId).last("LIMIT 1")));
        ChimaConfigDO chimaConfig = first(chimaConfigMapper.selectList(null));
        List<SwitchSettingDO> switches = switchSettingMapper.selectList(new LambdaQueryWrapper<SwitchSettingDO>()
                .orderByAsc(SwitchSettingDO::getSettingKey));
        List<IntegrationDO> integrations = integrationMapper.selectList(new LambdaQueryWrapper<IntegrationDO>()
                .orderByAsc(IntegrationDO::getIntegrationKey));
        List<OddDO> odds = getEffectiveOdds(loginUserId);
        List<MemberDO> members = memberMapper.selectList(new LambdaQueryWrapper<MemberDO>().orderByAsc(MemberDO::getId));
        List<AmountRecordDO> amountRecords = amountRecordMapper.selectList(new LambdaQueryWrapper<AmountRecordDO>()
                .ne(AmountRecordDO::getRecordSource, TYPE_AUTO_PROXY)
                .orderByDesc(AmountRecordDO::getCreateTime).last("LIMIT 500"));
        List<DrawDO> draws = drawMapper.selectList(new LambdaQueryWrapper<DrawDO>()
                .orderByDesc(DrawDO::getPeriod).last("LIMIT 500"));
        Map<String, LocalDateTime> drawTimesByPeriod = drawTimesFor(loginUserId, draws);
        List<PresetOrderDO> presets = presetOrderMapper.selectList(new LambdaQueryWrapper<PresetOrderDO>()
                .orderByAsc(PresetOrderDO::getId));
        List<QuickCommandDO> commands = getEffectiveQuickCommands(loginUserId, false);
        List<FollowOrderDO> follows = followOrderMapper.selectList(new LambdaQueryWrapper<FollowOrderDO>()
                .orderByDesc(FollowOrderDO::getCreateTime));
        List<OperationLogDO> operators = operationLogMapper.selectList(new LambdaQueryWrapper<OperationLogDO>()
                .orderByDesc(OperationLogDO::getCreateTime).orderByDesc(OperationLogDO::getId).last("LIMIT 1000"));
        Map<String, Object> result = new LinkedHashMap<>();
        List<MemberDO> realMembers = members.stream().filter(item -> !isAutoProxy(item)).toList();
        LocalDateTime onlineCutoff = LocalDateTime.now().minus(MEMBER_ONLINE_TIMEOUT);
        long onlineMembers = realMembers.stream().filter(item -> isMemberOnline(item, onlineCutoff)).count();
        boolean dashboard = has("lottery:dashboard:query");
        result.put("operator", dashboard ? map("username", state == null ? loginName() : state.getOperatorUsername(),
                "expireAt", state == null ? "" : date(state.getExpireAt())) : map("username", "", "expireAt", ""));
        result.put("room", dashboard ? map("open", state != null && bool(state.getRoomOpen()),
                "online", onlineMembers) : map("open", false, "online", 0));
        result.put("dashboardStats", dashboard ? map("totalMembers", realMembers.size(),
                "onlineMembers", onlineMembers,
                "pendingDeposits", amountRecords.stream().filter(item -> "上分".equals(item.getType())
                        && "待审核".equals(item.getStatus())).count())
                : map("totalMembers", 0, "onlineMembers", 0, "pendingDeposits", 0));
        result.put("switches", dashboard ? switches.stream().collect(Collectors.toMap(SwitchSettingDO::getSettingKey,
                item -> bool(item.getEnabled()), (a, b) -> b, LinkedHashMap::new)) : Map.of());
        result.put("switchLabels", dashboard ? switches.stream().collect(Collectors.toMap(SwitchSettingDO::getSettingKey,
                SwitchSettingDO::getLabel, (a, b) -> b, LinkedHashMap::new)) : Map.of());
        result.put("integrations", dashboard ? integrations.stream().collect(Collectors.toMap(IntegrationDO::getIntegrationKey,
                item -> map("name", item.getName(), "account", value(item.getAccount(), ""),
                        "group", value(item.getGroupName(), ""), "status", value(item.getStatus(), "未登录")),
                (a, b) -> b, LinkedHashMap::new)) : Map.of());

        result.put("config", has("lottery:config:manage") ? configMap(config) : Map.of());
        result.put("market", has("lottery:config:manage") ? marketMap(market) : null);
        result.put("issue", has("lottery:draw:manage") && currentIssue != null ? issueMap(currentIssue) : null);
        result.put("drawAlerts", has("lottery:draw:manage")
                ? drawAlerts.stream().map(this::issueMap).toList() : List.of());
        result.put("links", has("lottery:link:manage") ? map(
                "groupLinkEnabled", links == null || links.getGroupLinkEnabled() == null || bool(links.getGroupLinkEnabled()),
                "privateLinkEnabled", links != null && links.getPrivateLinkEnabled() != null && bool(links.getPrivateLinkEnabled()),
                "defaultRoomMode", links == null ? ROOM_MODE_GROUP
                        : value(links.getDefaultRoomMode(), ROOM_MODE_GROUP),
                "bound", links != null) : Map.of());
        result.put("odds", has("lottery:odds:manage") ? odds.stream().map(this::oddMap).toList() : List.of());

        result.put("members", hasAny("lottery:member:manage", "lottery:rebate:manage")
                ? members.stream().map(item -> memberMap(item, rebateCalculator.empty())).toList() : List.of());
        result.put("amountRecords", has("lottery:amount:manage") ? amountRecords.stream().map(this::amountRecordMap).toList() : List.of());
        // 订单查询和历史记录使用独立接口，bootstrap 不携带可能达到数十万条的下注明细。
        result.put("orders", List.of());
        result.put("drawHistory", has("lottery:draw:manage") ? draws.stream()
                .map(item -> drawMap(item, drawTimesByPeriod.get(item.getPeriod()))).toList() : List.of());
        result.put("fakeOrders", has("lottery:preset:manage") ? presets.stream().map(item -> presetMap(item, odds)).toList() : List.of());
        result.put("quickCommands", has("lottery:quick-command:manage") ? commands.stream().map(this::quickCommandMap).toList() : List.of());
        result.put("followOrders", has("lottery:follow:manage") ? follows.stream().map(this::followMap).toList() : List.of());
        result.put("operators", has("lottery:operator:query") ? operators.stream().map(this::operationMap).toList() : List.of());
        result.put("messages", List.of());
        result.put("chimaConfig", has("lottery:chima-config:manage") ? chimaConfigMap(chimaConfig) : Map.of());
        // 吃码盈亏使用独立接口按页面需要加载。
        result.put("chimaRecords", List.of());
        return result;
    }

    private Map<String, Object> configMap(LotteryConfigDO item) {
        return map("url", item == null ? "" : value(item.getUpstreamUrl(), ""),
                "account", item == null ? "" : value(item.getUpstreamAccount(), ""), "password", "",
                "hasPassword", item != null && StrUtil.isNotBlank(item.getMarketPasswordEncrypted()),
                "alertValue", item == null ? ZERO : money(item.getAlertValue()),
                "bossMode", item != null && bool(item.getBossMode()), "playType", item == null ? 2 : value(item.getPlayType(), 2),
                "useProxy", item == null || bool(item.getUseProxy()), "bound", item != null,
                "realMarketWritesEnabled", marketOrderClient.isRealWritesEnabled());
    }

    private Map<String, Object> marketMap(MarketConnectionDO item) {
        return map("status", item == null ? "未配置" : value(item.getStatus(), "未配置"),
                "lineUrl", item == null ? "" : value(item.getLineUrl(), ""),
                "displayAccount", item == null ? "" : value(item.getDisplayAccount(), ""),
                "balance", item == null ? null : money(item.getBalance()), "error", item == null ? "" : value(item.getError(), ""),
                "lastLoginAt", item == null ? "" : date(item.getLastLoginAt()), "lastSyncAt", item == null ? "" : date(item.getLastSyncAt()));
    }

    private Map<String, Object> oddMap(OddDO item) {
        return map("id", item.getCode(), "play", item.getPlay(), "item", item.getItem(), "rate", money(item.getRate()),
                "secondaryRate", money(item.getSecondaryRate()), "minLimit", money(item.getMinLimit()),
                "maxLimit", money(item.getMaxLimit()), "status", item.getStatus());
    }

    private Map<String, Object> memberMap(MemberDO item, LotteryRebateCalculator.RebateResult rebate) {
        String displayStatus = isAutoProxy(item) ? value(item.getStatus(), "离线")
                : isMemberOnline(item, LocalDateTime.now().minus(MEMBER_ONLINE_TIMEOUT)) ? "在线" : "离线";
        Map<String, Object> result = map("id", item.getId(), "name", item.getName(), "balance", money(item.getBalance()),
                "status", displayStatus, "lastSeenAt", date(item.getLastSeenAt()),
                "partner", item.getPartner(), "normalRate", money(item.getNormalRate()),
                "lhhRate", money(item.getLhhRate()), "partnerNormalRate", money(item.getPartnerNormalRate()),
                "partnerLhhRate", money(item.getPartnerLhhRate()), "tag", item.getTag(),
                "isPuller", "拉手".equals(item.getTag()), "externalNickname", item.getExternalNickname(),
                "totalBet", money(item.getTotalBet()), "profitLoss", money(item.getProfitLoss()),
                "memberType", memberType(item), "autoProxy", isAutoProxy(item),
                "autoBetEnabled", isAutoProxy(item) && bool(item.getAutoBetEnabled()),
                "autoTopUpAmount", money(value(item.getAutoTopUpAmount(), new BigDecimal("1000"))),
                "eatEnabled", bool(item.getEatEnabled()),
                "searchable", bool(item.getSearchable()), "fingerprint", value(item.getFingerprint(), ""),
                "privateChat", bool(item.getPrivateChat()), "webOnly", bool(item.getWebOnly()),
                "blueWhalePassword", value(item.getBlueWhalePassword(), ""), "avatar", value(item.getAvatar(), 1),
                "avatarPath", value(item.getAvatarPath(), playerAvatarPath(value(item.getAvatar(), 1))),
                "normalBet", rebate.normalBet(), "dragonBet", rebate.dragonBet(),
                "normalRebate", rebate.normalAmount(), "dragonRebate", rebate.dragonAmount(),
                "partnerRebate", rebate.partnerTotalAmount(), "totalRebate", rebate.combinedAmount());
        return result;
    }

    @Override
    public List<Map<String, Object>> getMemberSnapshots() {
        LocalDateTime onlineCutoff = LocalDateTime.now().minus(MEMBER_ONLINE_TIMEOUT);
        return memberMapper.selectList(new LambdaQueryWrapper<MemberDO>().orderByAsc(MemberDO::getId)).stream()
                .map(item -> map("id", item.getId(), "balance", money(item.getBalance()),
                        "totalBet", money(item.getTotalBet()), "profitLoss", money(item.getProfitLoss()),
                        "status", isAutoProxy(item) ? value(item.getStatus(), "离线")
                                : isMemberOnline(item, onlineCutoff) ? "在线" : "离线",
                        "lastSeenAt", date(item.getLastSeenAt()), "version", value(item.getVersion(), 0)))
                .toList();
    }

    @Override
    public List<Map<String, Object>> getMemberStatistics(Integer timeType) {
        HistoryRange range = memberStatisticsRange(timeType);
        if (range.start() == null || range.end() == null) {
            return memberMapper.selectList(new LambdaQueryWrapper<MemberDO>().orderByAsc(MemberDO::getId)).stream()
                    .map(item -> map("id", item.getId(), "totalBet", money(item.getTotalBet()),
                            "profitLoss", money(item.getProfitLoss())))
                    .toList();
        }
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        return memberMapper.selectMemberStatistics(TenantContextHolder.getRequiredTenantId(), userId,
                        range.start(), range.end()).stream()
                .map(item -> map("id", String.valueOf(item.get("member_id")),
                        "totalBet", money(decimalValue(item.get("total_bet"))),
                        "profitLoss", money(decimalValue(item.get("profit_loss")))))
                .toList();
    }

    @Override
    public List<Map<String, Object>> getRebateMembers() {
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        List<MemberDO> members = memberMapper.selectList(new LambdaQueryWrapper<MemberDO>()
                .orderByAsc(MemberDO::getId));
        boolean separateDragonRebate = enabled("dragonTigerSeparateRebate", userId);
        return members.stream().map(item -> memberMap(item,
                calculateMemberRebate(item, separateDragonRebate, false, true))).toList();
    }

    @Override
    public Map<String, Object> initializeOwner(Long userId) {
        adminGoldService.assertManageableUser(userId);
        AdminUserDO user = adminUserService.getUser(userId);
        if (user == null) {
            throw exception(RECORD_NOT_FOUND);
        }
        LotteryOwnerInitializationService.InitializationResult result = ownerInitializationService.initializeManually(
                TenantContextHolder.getRequiredTenantId(), userId, user.getUsername(),
                SecurityFrameworkUtils.getLoginUserId());
        return map("userId", result.userId(), "username", user.getUsername(),
                "initializationCount", result.initializationCount(), "source", result.source(),
                "schemaVersion", result.schemaVersion());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> initializeAutoProxyData(Long userId) {
        adminGoldService.assertManageableUser(userId);
        AdminUserDO user = adminUserService.getUser(userId);
        if (user == null) {
            throw exception(RECORD_NOT_FOUND);
        }
        LotteryAutoProxySeedService.SeedResult result = autoProxySeedService.seedManually(
                TenantContextHolder.getRequiredTenantId(), userId);
        log("-", "补齐自动托数据 " + userId + "：新增" + result.botsCreated()
                + "个自动托、" + result.presetsCreated() + "条预设订单");
        return map("userId", userId, "username", user.getUsername(), "botsCreated", result.botsCreated(),
                "presetsCreated", result.presetsCreated(), "totalBots", result.totalBots());
    }

    private Map<String, Object> amountRecordMap(AmountRecordDO item) {
        return map("id", item.getId(), "member", item.getMemberName(), "type", item.getType(), "amount", money(item.getAmount()),
                "status", item.getStatus(), "recordSource", value(item.getRecordSource(), TYPE_PLAYER),
                "createdAt", date(item.getCreateTime()), "remark", value(item.getRemark(), ""),
                "auditedAt", item.getAuditedAt() == null ? null : date(item.getAuditedAt()));
    }

    private Map<String, Object> balanceLedgerMap(BalanceLedgerDO item) {
        return map("id", item.getId(), "businessType", item.getBusinessType(),
                "type", balanceBusinessLabel(item.getBusinessType()), "businessId", item.getBusinessId(),
                "direction", item.getDirection(), "amount", money(item.getAmount()),
                "balanceBefore", money(item.getBalanceBefore()), "balanceAfter", money(item.getBalanceAfter()),
                "actor", value(item.getActor(), ""), "remark", value(item.getRemark(), ""),
                "createdAt", date(item.getCreateTime()));
    }

    private Map<String, Object> orderSummaryMap(OrderDO item, String drawResult, int itemCount) {
        return orderSummaryMap(item, drawResult, itemCount, null);
    }

    private Map<String, Object> orderSummaryMap(OrderDO item, String drawResult, int itemCount, IssueDO issue) {
        return map("id", item.getId(), "member", item.getMemberName(), "period", item.getPeriod(), "content", item.getContent(),
                "amount", money(item.getAmount()), "win", money(item.getWin()), "status", item.getStatus(), "source", item.getSource(),
                "orderType", value(item.getOrderType(), TYPE_PLAYER), "autoProxy", isAutoProxyOrder(item),
                "deliveryMode", item.getDeliveryMode(), "marketStatus", item.getMarketStatus(), "marketOrderId", item.getMarketOrderId(),
                "marketError", item.getMarketError(), "marketAttempts", value(item.getMarketAttempts(), 0),
                "createdAt", date(item.getCreateTime()), "settledAt", date(item.getSettledAt()),
                "drawResult", value(drawResult, ""), "itemCount", itemCount,
                "cancelable", isOrderCancelable(item, issue));
    }

    private Map<String, Object> orderMap(OrderDO item, List<BetItemDO> bets) {
        return orderMap(item, bets, null);
    }

    private Map<String, Object> orderMap(OrderDO item, List<BetItemDO> bets, String drawResult) {
        Map<String, Object> result = orderSummaryMap(item, drawResult,
                value(item.getItemCount(), bets.size()));
        result.put("items", bets.stream().map(this::betItemMap).toList());
        return result;
    }

    private Map<String, Object> orderMapWithMarketStatistics(OrderDO order, List<BetItemDO> bets, String drawResult,
                                                              List<MarketRouteItemDO> routes) {
        Map<String, Object> result = orderMap(order, bets, drawResult);
        Map<String, BetItemDO> itemsById = bets.stream().collect(Collectors.toMap(BetItemDO::getId,
                Function.identity(), (first, ignored) -> first));
        BigDecimal marketBet = ZERO;
        BigDecimal marketWin = ZERO;
        for (MarketRouteItemDO route : routes) {
            BigDecimal amount = money(route.getMarketAmount());
            if (amount.signum() <= 0 || !isSuccessfulMarketRoute(route)) continue;
            marketBet = marketBet.add(amount);
            if (marketRoutingService.isCompactRoute(route)) {
                marketWin = marketWin.add(marketRoutingService.compactMarketPayout(route));
                continue;
            }
            BetItemDO bet = itemsById.get(route.getBetItemId());
            if (bet == null || !Boolean.TRUE.equals(bet.getWon())) continue;
            BigDecimal odds = route.getMarketOdds() != null && route.getMarketOdds().signum() > 0
                    ? route.getMarketOdds() : route.getOdds();
            marketWin = marketWin.add(amount.multiply(value(odds, ZERO)));
        }
        marketBet = money(marketBet);
        marketWin = money(marketWin);
        BigDecimal marketRebate = ZERO;
        result.put("marketBet", marketBet);
        result.put("marketWin", marketWin);
        result.put("marketRebate", marketRebate);
        result.put("marketProfit", money(marketWin.add(marketRebate).subtract(marketBet)));
        return result;
    }

    private boolean isSuccessfulMarketRoute(MarketRouteItemDO route) {
        return Set.of("CONFIRMED", "SETTLED", "CANCEL_PENDING", "CANCEL_FAILED")
                .contains(value(route.getStatus(), ""))
                || StrUtil.isNotBlank(route.getMarketBetId());
    }

    private Map<String, Object> roomOrderMap(OrderDO item, int itemCount, IssueDO issue) {
        Map<String, Object> result = orderSummaryMap(item, null, itemCount, issue);
        result.put("items", List.of());
        result.put("processing", false);
        result.remove("deliveryMode");
        result.remove("marketStatus");
        result.remove("marketOrderId");
        result.remove("marketError");
        result.remove("marketAttempts");
        return result;
    }

    private boolean isOrderCancelable(OrderDO order, IssueDO issue) {
        return "未开奖".equals(order.getStatus()) && isCancellationWindowOpen(order, issue);
    }

    private boolean isCancellationWindowOpen(OrderDO order, IssueDO issue) {
        return order != null && "未开奖".equals(order.getStatus())
                && issue != null && "OPEN".equals(issue.getStatus())
                && !issueFreshnessPolicy.isStale(issue) && !issueFreshnessPolicy.isBettingClosed(issue);
    }

    private Map<String, IssueDO> issuesForOrders(Long userId, List<OrderDO> orders) {
        Set<String> periods = orders.stream().map(OrderDO::getPeriod).filter(StrUtil::isNotBlank)
                .collect(Collectors.toSet());
        if (userId == null || periods.isEmpty()) return Map.of();
        return DataPermissionUtils.executeIgnore(() -> issueMapper.selectList(new LambdaQueryWrapper<IssueDO>()
                        .eq(IssueDO::getUserId, userId).in(IssueDO::getPeriod, periods)))
                .stream().collect(Collectors.toMap(IssueDO::getPeriod, Function.identity(),
                        (first, ignored) -> first));
    }

    private Map<String, String> drawResultsForOrders(Long userId, List<OrderDO> orders) {
        Set<String> periods = orders.stream().map(OrderDO::getPeriod).filter(StrUtil::isNotBlank).collect(Collectors.toSet());
        if (userId == null || periods.isEmpty()) {
            return Map.of();
        }
        return drawMapper.selectList(new LambdaQueryWrapper<DrawDO>()
                        .eq(DrawDO::getUserId, userId).in(DrawDO::getPeriod, periods))
                .stream().filter(item -> drawVerificationService.isTrusted(item.getResult()))
                .collect(Collectors.toMap(DrawDO::getPeriod, item -> value(item.getResult(), ""),
                        (first, ignored) -> first));
    }

    private Map<String, Object> betItemMap(BetItemDO item) {
        return map("id", item.getId(), "play", item.getPlay(), "selection", item.getSelection(), "amount", money(item.getAmount()),
                "odds", money(item.getOdds()), "won", item.getWon(), "payout", money(item.getPayout()));
    }

    private Map<String, Object> betItemMap(BetItemDO item, List<Integer> drawDigits) {
        Map<String, Object> result = betItemMap(item);
        result.put("displaySelection", robotReplyTemplate.displayResultSelection(item.getSelection(), drawDigits,
                Boolean.TRUE.equals(item.getWon())));
        return result;
    }

    private List<Integer> drawDigitsForDisplay(String drawResult) {
        if (StrUtil.isBlank(drawResult)) return List.of();
        return drawResult.chars().filter(Character::isDigit).map(value -> value - '0').boxed().toList();
    }

    private Map<String, LocalDateTime> drawTimesFor(Long userId, List<DrawDO> draws) {
        if (userId == null || draws == null || draws.isEmpty()) {
            return Map.of();
        }
        Set<String> periods = draws.stream().map(DrawDO::getPeriod).filter(StrUtil::isNotBlank)
                .collect(Collectors.toSet());
        if (periods.isEmpty()) {
            return Map.of();
        }
        return DataPermissionUtils.executeIgnore(() -> issueMapper.selectList(new LambdaQueryWrapper<IssueDO>()
                        .eq(IssueDO::getUserId, userId).in(IssueDO::getPeriod, periods)))
                .stream().filter(item -> item.getDrawTime() != null)
                .collect(Collectors.toMap(IssueDO::getPeriod, IssueDO::getDrawTime,
                        (first, ignored) -> first));
    }

    private Map<String, Object> drawMap(DrawDO item) {
        return drawMap(item, null);
    }

    private Map<String, Object> drawMap(DrawDO item, LocalDateTime officialDrawTime) {
        boolean trusted = drawVerificationService.isTrusted(item.getResult());
        LocalDateTime displayDrawTime = item.getDrawTime() != null ? item.getDrawTime() : officialDrawTime;
        return map("period", item.getPeriod(), "result", item.getResult(), "bigSmall", item.getBigSmall(),
                "oddEven", item.getOddEven(), "dragonTiger", item.getDragonTiger(),
                "status", trusted ? item.getStatus() : "异常", "valid", trusted,
                "drawTime", trusted ? date(displayDrawTime == null ? item.getSettledAt() : displayDrawTime) : "",
                "settledAt", trusted ? date(item.getSettledAt()) : "");
    }

    private Map<String, Object> presetMap(PresetOrderDO item, List<OddDO> odds) {
        int count = 0;
        BigDecimal total = ZERO;
        String error = "";
        try {
            List<LotteryBettingService.ParsedBet> parsed = bettingService.parse(item.getContent(), odds);
            count = parsed.size();
            total = parsed.stream().map(LotteryBettingService.ParsedBet::amount).reduce(ZERO, BigDecimal::add);
        } catch (RuntimeException ex) {
            error = "格式无法识别";
        }
        return map("id", item.getId(), "member", item.getMember(), "content", item.getContent(),
                "createdAt", date(item.getCreateTime()), "parsedCount", count, "parsedAmount", money(total), "validationError", error);
    }

    private Map<String, Object> quickCommandMap(QuickCommandDO item) {
        return map("id", item.getId(), "label", item.getLabel(), "content", item.getContent(), "sort", item.getSort(),
                "enabled", bool(item.getEnabled()), "createdAt", date(item.getCreateTime()));
    }

    private Map<String, Object> followMap(FollowOrderDO item) {
        return map("id", item.getId(), "source", item.getSource(), "target", item.getTarget(), "ratio", money(item.getRatio()),
                "enabled", bool(item.getEnabled()), "createdAt", date(item.getCreateTime()));
    }

    private Map<String, Object> operationMap(OperationLogDO item) {
        return map("id", item.getId(), "operator", item.getOperator(), "member", item.getMember(),
                "action", item.getAction(), "time", date(item.getCreateTime()));
    }

    private Map<String, Object> messageMap(MessageDO item) {
        return map("id", item.getId(), "channel", item.getChannel(), "memberId", item.getMemberId(),
                "member", item.getMember(), "period", item.getPeriod(),
                "content", item.getContent(), "status", item.getStatus(), "orderId", item.getOrderId(), "error", item.getError(),
                "commandType", item.getCommandType(), "messageType", value(item.getMessageType(), TYPE_PLAYER),
                "reply", storedRobotReply(item), "processedAt", date(item.getProcessedAt()),
                "createdAt", date(item.getCreateTime()), "sentAt", date(item.getCreateTime()),
                "replyUpdatedAt", StrUtil.isBlank(item.getReply()) ? null : date(item.getUpdateTime()),
                "time", date(item.getCreateTime()));
    }

    private List<Map<String, Object>> messageDisplayRows(MessageDO item) {
        String sourceMember = StrUtil.blankToDefault(item.getMember(), "未知会员");
        boolean drawResult = DRAW_RESULT_COMMANDS.contains(value(item.getCommandType(), ""));
        List<Map<String, Object>> rows = new ArrayList<>(2);
        if (StrUtil.isNotBlank(item.getReply()) || drawResult) {
            rows.add(map("id", "robot-" + item.getId(), "sender", "机器人", "sourceMember", sourceMember,
                    "period", value(item.getPeriod(), ""), "content", roomRobotReply(item), "kind", "robot",
                    "commandType", value(item.getCommandType(), ""), "drawImage", "",
                    "time", date(value(item.getProcessedAt(), item.getCreateTime()))));
        }
        if (StrUtil.isNotBlank(item.getContent()) && !drawResult) {
            rows.add(map("id", "member-" + item.getId(), "sender", sourceMember, "sourceMember", sourceMember,
                    "period", value(item.getPeriod(), ""), "content", item.getContent(), "kind", "member",
                    "time", date(item.getCreateTime())));
        }
        return rows;
    }

    private String messageDrawImage(MessageDO item) {
        return StrUtil.isBlank(item.getDrawImage()) ? "" : "data:image/svg+xml;base64,"
                + Base64.getEncoder().encodeToString(LotteryDrawHistoryImageRenderer.completeSnapshot(item.getDrawImage())
                        .getBytes(StandardCharsets.UTF_8));
    }

    /** The audit view and room replay the same receipt, including its current cancel state. */
    private String roomRobotReply(MessageDO item) {
        String reply = value(storedRobotReply(item), "");
        if ("BET".equals(item.getCommandType()) && reply.endsWith("提交中")) return "";
        if (DRAW_RESULT_COMMANDS.contains(value(item.getCommandType(), ""))
                && value(item.getContent(), "").replaceAll("\\D", "").matches("\\d{5}")) {
            return robotReplyTemplate.drawResult(item.getPeriod(), item.getContent());
        }
        if (!"BET".equals(item.getCommandType())) return reply;
        if (StrUtil.isNotBlank(item.getOrderId()) && StrUtil.isNotBlank(reply)
                && !reply.contains("下注失败") && !reply.contains("正在确认明细") && !reply.contains("提交中")
                && !reply.contains("点击退码") && !reply.contains("已退码")
                && !Set.of("退码处理中", "退码待确认", "退码失败").contains(value(item.getStatus(), ""))) {
            reply += "\n点击退码";
        }
        return reply;
    }

    private String normalizeCheckMarks(String text) {
        if (text == null) return null;
        return text.replace('√', '✓').replace("【户型审核成功】✓✓", "【户型审核成功】√√");
    }

    private String storedRobotReply(MessageDO item) {
        String reply = normalizeCheckMarks(item.getReply());
        return switch (value(item.getCommandType(), "")) {
            case "BET" -> robotReplyTemplate.normalizeAcceptedReceipt(reply);
            case "BET_REJECTED", LotteryCancelNoticePublisher.COMMAND_TYPE -> reply;
            default -> roomDisplayText(reply);
        };
    }

    /**
     * Format legacy robot summaries that contain several complete {@code 各金额} commands on one line.
     * Receipts format their command text in the template.
     */
    private String roomDisplayText(String text) {
        if (StrUtil.isBlank(text)) return text;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        List<String> displayed = new ArrayList<>(lines.length);
        for (String line : lines) {
            String[] candidates = line.split("[，,、；;]");
            List<String> commands = new ArrayList<>(candidates.length);
            for (String candidate : candidates) {
                String command = candidate.trim();
                if (!command.isEmpty()) commands.add(command);
            }
            boolean allCommands = commands.size() >= 2 && commands.stream().allMatch(command -> command.matches(
                    ".*(?:各\\d+(?:\\.\\d+)?|(?:倒[一二三四]定|[二三四]定倒)/\\d+(?:\\.\\d+)?)$"));
            displayed.add(allCommands ? String.join("\n", commands) : line);
        }
        return String.join("\n", displayed);
    }

    private Map<String, Object> chimaConfigMap(ChimaConfigDO item) {
        return map("siZiXian", item == null ? ZERO : money(item.getSiZiXian()),
                "sanZiXian", item == null ? ZERO : money(item.getSanZiXian()), "erZiXian", item == null ? ZERO : money(item.getErZiXian()),
                "danZiXian", item == null ? ZERO : money(item.getDanZiXian()), "siDingWei", item == null ? ZERO : money(item.getSiDingWei()),
                "sanDingWei", item == null ? ZERO : money(item.getSanDingWei()), "erDingWei", item == null ? ZERO : money(item.getErDingWei()),
                "yiDingWei", item == null ? ZERO : money(item.getYiDingWei()), "yinKuiMax", item == null ? ZERO : money(item.getYinKuiMax()),
                "yinKuiMin", item == null ? ZERO : money(item.getYinKuiMin()), "bound", item != null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void setSwitch(String key, Boolean value) {
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        SwitchSettingDO setting = DataPermissionUtils.executeIgnore(() -> switchSettingMapper.selectOne(
                new LambdaQueryWrapper<SwitchSettingDO>().eq(SwitchSettingDO::getUserId, userId)
                        .eq(SwitchSettingDO::getSettingKey, key)));
        if (setting == null) throw exception(SWITCH_NOT_FOUND);
        setting.setEnabled(value);
        switchSettingMapper.updateById(setting);
        if (Boolean.TRUE.equals(value) && ("wangkaEnable".equals(key) || "syncEnable".equals(key))) {
            String otherKey = "wangkaEnable".equals(key) ? "syncEnable" : "wangkaEnable";
            SwitchSettingDO other = DataPermissionUtils.executeIgnore(() -> switchSettingMapper.selectOne(
                    new LambdaQueryWrapper<SwitchSettingDO>().eq(SwitchSettingDO::getUserId, userId)
                            .eq(SwitchSettingDO::getSettingKey, otherKey)));
            if (other != null) {
                other.setEnabled(false);
                switchSettingMapper.updateById(other);
            }
        }
        log("-", "修改开关 " + key + "=" + value);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void setRoom(Boolean open) {
        if (Boolean.TRUE.equals(open)) {
            LotteryConfigDO config = requireConfig();
            if (Boolean.TRUE.equals(config.getBossMode())) {
                if (StrUtil.isBlank(config.getUpstreamUrl()) || StrUtil.isBlank(config.getUpstreamAccount())
                        || StrUtil.isBlank(config.getMarketPasswordEncrypted())) {
                    throw exception(BOSS_ROOM_LOGIN_REQUIRED);
                }
                // A stored connection status is insufficient: verify the current credentials with an authenticated,
                // read-only account request every time the room is opened. This never submits a market order.
                Map<String, Object> connection = marketSyncService.verifyCurrentConnection(
                        TenantContextHolder.getRequiredTenantId(), config.getUserId());
                if (!"已连接".equals(connection.get("status"))) throw exception(BOSS_ROOM_LOGIN_REQUIRED);
            } else {
                requireRealMarketReady(config.getUserId(), config, true);
            }
        }
        SystemStateDO state = requireState();
        boolean wasOpen = bool(state.getRoomOpen());
        state.setRoomOpen(open);
        systemStateMapper.updateById(state);
        log("-", Boolean.TRUE.equals(open) ? "开启房间" : "关闭房间");
        if (Boolean.TRUE.equals(open) && !wasOpen && state.getUserId() != null) {
            Long userId = state.getUserId();
            IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                    new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, userId)
                            .eq(IssueDO::getStatus, "OPEN").isNotNull(IssueDO::getOpenedAt)
                            .orderByDesc(IssueDO::getPeriod).last("LIMIT 1")));
            if (issue != null && !issueFreshnessPolicy.isStale(issue)
                    && !issueFreshnessPolicy.isBettingClosed(issue)) {
                eventPublisher.publishEvent(new LotteryRoomStartedEvent(
                        TenantContextHolder.getRequiredTenantId(), userId, issue.getPeriod()));
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveConfig(LotteryReqVO.Config reqVO) {
        LotteryConfigDO config = requireConfig();
        boolean modeChanged = !Objects.equals(config.getBossMode(), reqVO.getBossMode());
        String url = value(reqVO.getUrl(), "").trim();
        String account = value(reqVO.getAccount(), "").trim();
        boolean hasNewPassword = StrUtil.isNotBlank(reqVO.getPassword()) && !"********".equals(reqVO.getPassword());
        String encrypted = hasNewPassword ? marketCredentialService.encrypt(reqVO.getPassword().trim())
                : value(config.getMarketPasswordEncrypted(), "");
        boolean credentialsChanged = !Objects.equals(value(config.getUpstreamUrl(), ""), url)
                || !Objects.equals(value(config.getUpstreamAccount(), ""), account)
                || !Objects.equals(value(config.getMarketPasswordEncrypted(), ""), encrypted);
        config.setUpstreamUrl(url);
        config.setUpstreamAccount(account);
        config.setMarketPasswordEncrypted(encrypted);
        config.setAlertValue(value(reqVO.getAlertValue(), ZERO));
        config.setBossMode(reqVO.getBossMode());
        config.setPlayType(reqVO.getPlayType());
        config.setUseProxy(reqVO.getUseProxy());
        lotteryConfigMapper.updateById(config);
        if (credentialsChanged || modeChanged) {
            // Previously opened rooms must pass the new credentials/mode guard before accepting another bet.
            systemStateMapper.update(null, new LambdaUpdateWrapper<SystemStateDO>()
                    .eq(SystemStateDO::getUserId, config.getUserId())
                    .set(SystemStateDO::getRoomOpen, false));
        }
        if (credentialsChanged) {
            marketConnectionMapper.update(null, new LambdaUpdateWrapper<MarketConnectionDO>()
                    .eq(MarketConnectionDO::getUserId, config.getUserId())
                    .set(MarketConnectionDO::getStatus, "连接中").set(MarketConnectionDO::getError, ""));
        }
        log("-", "保存配置管理");
    }

    @Override
    public Map<String, Object> testConfig(LotteryReqVO.Config reqVO) {
        return marketSyncService.test(reqVO, findUserConfig(SecurityFrameworkUtils.getLoginUserId()));
    }

    @Override
    public Map<String, Object> verifyMarketConnection() {
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        return marketSyncService.verifyCurrentConnection(TenantContextHolder.getRequiredTenantId(), userId);
    }

    @Override
    public Map<String, Object> syncMarket() {
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        return marketSyncService.syncCurrent(TenantContextHolder.getRequiredTenantId(), userId);
    }

    @Override
    public Map<String, Object> getMarketConnectionSnapshot() {
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        return marketSyncService.connectionSnapshot(TenantContextHolder.getRequiredTenantId(), userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveLinks(LotteryReqVO.LinkConfig reqVO) {
        // 当前房间只对群聊开放。页面上的短链接单选仅用于兼容旧后台外观，
        // 不能把任何玩家链接切换为私聊或关闭所有入口。
        boolean groupEnabled = true;
        boolean privateEnabled = false;
        String defaultMode = ROOM_MODE_GROUP;
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        LinkConfigDO links = DataPermissionUtils.executeIgnore(() -> linkConfigMapper.selectOne(
                new LambdaQueryWrapper<LinkConfigDO>().eq(LinkConfigDO::getUserId, userId).last("LIMIT 1")));
        if (links == null) {
            links = new LinkConfigDO();
            links.setUserId(userId);
            links.setDeviceId("");
            links.setDealerUrl("");
            links.setRoomUrl("");
            links.setShortUrl("");
            links.setQrMode("");
            links.setShortUrlMode(2);
            links.setGroupLinkEnabled(groupEnabled);
            links.setPrivateLinkEnabled(privateEnabled);
            links.setDefaultRoomMode(defaultMode);
            linkConfigMapper.insert(links);
        } else {
            links.setGroupLinkEnabled(groupEnabled);
            links.setPrivateLinkEnabled(privateEnabled);
            links.setDefaultRoomMode(defaultMode);
            linkConfigMapper.updateById(links);
        }
        log("-", "保存链接配置");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveChimaConfig(LotteryReqVO.ChimaConfig reqVO) {
        ChimaConfigDO item = first(chimaConfigMapper.selectList(null));
        boolean create = item == null;
        if (create) item = new ChimaConfigDO();
        item.setSiZiXian(value(reqVO.getSiZiXian(), ZERO));
        item.setSanZiXian(value(reqVO.getSanZiXian(), ZERO));
        item.setErZiXian(value(reqVO.getErZiXian(), ZERO));
        item.setDanZiXian(value(reqVO.getDanZiXian(), ZERO));
        item.setSiDingWei(value(reqVO.getSiDingWei(), ZERO));
        item.setSanDingWei(value(reqVO.getSanDingWei(), ZERO));
        item.setErDingWei(value(reqVO.getErDingWei(), ZERO));
        item.setYiDingWei(value(reqVO.getYiDingWei(), ZERO));
        item.setYinKuiMax(value(reqVO.getYinKuiMax(), ZERO));
        item.setYinKuiMin(value(reqVO.getYinKuiMin(), ZERO));
        if (create) chimaConfigMapper.insert(item); else chimaConfigMapper.updateById(item);
        log("-", "保存吃码额度配置");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void bindIntegration(String key, LotteryReqVO.Integration reqVO) {
        requireIntegrationKey(key);
        IntegrationDO item = integrationMapper.selectOne(new LambdaQueryWrapper<IntegrationDO>()
                .eq(IntegrationDO::getIntegrationKey, key));
        if (item == null) {
            item = new IntegrationDO();
            item.setIntegrationKey(key);
            item.setName(key);
            item.setStatus("待验证");
            item.setAccount(value(reqVO.getAccount(), ""));
            item.setGroupName(value(reqVO.getGroup(), ""));
            integrationMapper.insert(item);
        } else {
            item.setAccount(value(reqVO.getAccount(), ""));
            item.setGroupName(value(reqVO.getGroup(), ""));
            item.setStatus("待验证");
            integrationMapper.updateById(item);
        }
        log("-", "绑定第三方接入 " + key);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unbindIntegration(String key) {
        requireIntegrationKey(key);
        IntegrationDO item = integrationMapper.selectOne(new LambdaQueryWrapper<IntegrationDO>()
                .eq(IntegrationDO::getIntegrationKey, key));
        if (item != null) {
            item.setAccount("");
            item.setGroupName("");
            item.setStatus("未登录");
            integrationMapper.updateById(item);
        }
        log("-", "解绑第三方接入 " + key);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String saveMember(LotteryReqVO.Member reqVO) {
        MemberDO duplicate = memberMapper.selectOne(new LambdaQueryWrapper<MemberDO>()
                .eq(MemberDO::getName, reqVO.getName()).ne(StrUtil.isNotBlank(reqVO.getId()), MemberDO::getId, reqVO.getId()));
        if (duplicate != null) throw exception(MEMBER_NAME_EXISTS);
        MemberDO item = StrUtil.isBlank(reqVO.getId()) ? null : memberMapper.selectById(reqVO.getId());
        boolean create = item == null;
        boolean wasAutoProxy = !create && isAutoProxy(item);
        BigDecimal oldBalance = create ? ZERO : money(item.getBalance());
        BigDecimal requestedBalance = money(value(reqVO.getBalance(), oldBalance));
        if (create) {
            item = new MemberDO();
            item.setId(id());
            item.setOpenId(IdUtil.fastSimpleUUID());
            int avatar = randomPlayerAvatar();
            item.setAvatar(avatar);
            item.setAvatarPath(playerAvatarPath(avatar));
            item.setVersion(0);
        } else if (reqVO.getAvatar() != null && reqVO.getAvatar() >= 1 && reqVO.getAvatar() <= PLAYER_AVATAR_COUNT) {
            item.setAvatar(reqVO.getAvatar());
            item.setAvatarPath(playerAvatarPath(reqVO.getAvatar()));
        }
        item.setName(reqVO.getName());
        item.setBalance(oldBalance);
        item.setStatus(value(reqVO.getStatus(), "离线"));
        item.setPartner(value(reqVO.getPartner(), "无"));
        item.setNormalRate(value(reqVO.getNormalRate(), ZERO));
        item.setLhhRate(value(reqVO.getLhhRate(), ZERO));
        item.setPartnerNormalRate(value(reqVO.getPartnerNormalRate(), value(item.getPartnerNormalRate(), ZERO)));
        item.setPartnerLhhRate(value(reqVO.getPartnerLhhRate(), value(item.getPartnerLhhRate(), ZERO)));
        item.setTag(value(reqVO.getTag(), "普通"));
        item.setExternalNickname(value(reqVO.getExternalNickname(), ""));
        item.setTotalBet(value(reqVO.getTotalBet(), value(item.getTotalBet(), ZERO)));
        item.setProfitLoss(value(reqVO.getProfitLoss(), value(item.getProfitLoss(), ZERO)));
        String requestedType = reqVO.getAutoProxy() != null
                ? (Boolean.TRUE.equals(reqVO.getAutoProxy()) ? MEMBER_BOT : MEMBER_REAL)
                : StrUtil.isNotBlank(reqVO.getMemberType()) ? reqVO.getMemberType()
                : value(item.getMemberType(), MEMBER_REAL);
        requestedType = requestedType.trim().toUpperCase();
        if (!Set.of(MEMBER_REAL, MEMBER_BOT).contains(requestedType)) {
            requestedType = MEMBER_REAL;
        }
        boolean autoProxy = MEMBER_BOT.equals(requestedType);
        item.setMemberType(requestedType);
        item.setAutoProxy(autoProxy);
        if (create && !autoProxy) {
            LotteryConfigDO config = requireConfig();
            item.setNormalRate(value(config.getDefaultNormalRebateRate(), ZERO));
            item.setLhhRate(value(config.getDefaultLhhRebateRate(), ZERO));
        }
        item.setAutoBetEnabled(autoProxy && value(reqVO.getAutoBetEnabled(),
                reqVO.getAutoProxy() != null ? true
                        : create || !wasAutoProxy || item.getAutoBetEnabled() == null ? true : item.getAutoBetEnabled()));
        item.setAutoTopUpAmount(money(value(reqVO.getAutoTopUpAmount(),
                value(item.getAutoTopUpAmount(), new BigDecimal("1000")))));
        item.setEatEnabled(value(reqVO.getEatEnabled(), value(item.getEatEnabled(), false)));
        item.setSearchable(value(reqVO.getSearchable(), true));
        item.setFingerprint(value(reqVO.getFingerprint(), value(item.getFingerprint(), "")));
        item.setPrivateChat(value(reqVO.getPrivateChat(), false));
        item.setWebOnly(value(reqVO.getWebOnly(), false));
        item.setBlueWhalePassword(value(reqVO.getBlueWhalePassword(), ""));
        normalizeSelfPartner(item);
        if (create) {
            memberMapper.insert(item);
            if (requestedBalance.signum() > 0) {
                balanceLedgerService.change(item, requestedBalance, LotteryBalanceLedgerService.OPENING_BALANCE,
                        item.getId(), loginName(), "新建会员初始积分");
            }
        } else {
            int version = value(item.getVersion(), 0);
            item.setVersion(version + 1);
            int updated = memberMapper.update(item, new LambdaUpdateWrapper<MemberDO>().eq(MemberDO::getId, item.getId())
                    .eq(MemberDO::getUserId, item.getUserId()).eq(MemberDO::getVersion, version));
            if (updated != 1) throw exception(BET_STATE_CHANGED);
            BigDecimal delta = requestedBalance.subtract(oldBalance);
            if (delta.signum() != 0) {
                balanceLedgerService.change(item, delta, LotteryBalanceLedgerService.MANUAL_ADJUSTMENT,
                        "member-adjustment:" + id(), loginName(), "编辑会员资料调整积分");
            }
        }
        log(item.getName(), create ? "新增会员" : "修改会员");
        return item.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void transferMember(String id, LotteryReqVO.Transfer reqVO) {
        MemberDO member = requireMember(id);
        requireTransferType(reqVO.getType());
        String recordId = id();
        BigDecimal delta;
        if ("下分".equals(reqVO.getType())) {
            delta = reqVO.getAmount().negate();
        } else {
            delta = reqVO.getAmount();
        }
        balanceLedgerService.change(member, delta, "上分".equals(reqVO.getType())
                        ? LotteryBalanceLedgerService.DEPOSIT : LotteryBalanceLedgerService.WITHDRAW,
                recordId, loginName(), value(reqVO.getRemark(), "后台即时操作"));
        AmountRecordDO record = new AmountRecordDO();
        record.setId(recordId);
        record.setMemberId(member.getId());
        record.setMemberName(member.getName());
        record.setType(reqVO.getType());
        record.setAmount(reqVO.getAmount());
        record.setStatus("已通过");
        record.setRecordSource(isAutoProxy(member) ? TYPE_AUTO_PROXY : "ADMIN");
        record.setRemark(value(reqVO.getRemark(), "后台即时操作"));
        record.setAuditedAt(LocalDateTime.now());
        record.setAuditedBy(loginName());
        record.setUserId(member.getUserId());
        amountRecordMapper.insert(record);
        MessageDO message = new MessageDO();
        message.setChannel(CHANNEL_WEB_GROUP);
        message.setMemberId(member.getId());
        message.setMember(member.getName());
        message.setPeriod("");
        // A backend balance operation is a completed administrative action, not a player request. Keep the
        // immutable amount record and ledger for auditing, but expose only the robot receipt in room timelines.
        message.setContent("");
        message.setStatus("已通过");
        message.setExternalId("admin-transfer:" + recordId);
        message.setError("");
        message.setCommandType("上分".equals(reqVO.getType()) ? "DEPOSIT_REQUEST" : "WITHDRAW_REQUEST");
        message.setMessageType(isAutoProxy(member) ? TYPE_AUTO_PROXY : TYPE_PLAYER);
        message.setReply(roomDisplayText(robotReplyTemplate.adminTransfer(member.getName(), reqVO.getType(),
                reqVO.getAmount(), member.getBalance())));
        message.setProcessedAt(LocalDateTime.now());
        message.setUserId(member.getUserId());
        messageMapper.insert(message);
        log(member.getName(), reqVO.getType() + " " + reqVO.getAmount());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String createAmountRequest(String id, LotteryReqVO.Transfer reqVO) {
        MemberDO member = requireMember(id);
        requireTransferType(reqVO.getType());
        if (isAutoProxy(member)) {
            Map<String, Object> result = approveAutoProxyTransfer(member, reqVO, "", "后台",
                    null, "自动托:" + member.getName());
            return String.valueOf(result.get("recordId"));
        }
        AmountRecordDO record = new AmountRecordDO();
        record.setId(id());
        record.setMemberId(member.getId());
        record.setMemberName(member.getName());
        record.setType(reqVO.getType());
        record.setAmount(reqVO.getAmount());
        record.setStatus("待审核");
        record.setRecordSource(isAutoProxy(member) ? TYPE_AUTO_PROXY : TYPE_PLAYER);
        record.setRemark(value(reqVO.getRemark(), ""));
        record.setUserId(member.getUserId());
        amountRecordMapper.insert(record);
        log(member.getUserId(), member.getName(), "提交" + reqVO.getType() + "申请 " + reqVO.getAmount());
        return record.getId();
    }

    @Override
    public List<Map<String, Object>> getAmountRecords() {
        return amountRecordMapper.selectList(new LambdaQueryWrapper<AmountRecordDO>()
                        .eq(AmountRecordDO::getUserId, SecurityFrameworkUtils.getLoginUserId())
                        .ne(AmountRecordDO::getRecordSource, TYPE_AUTO_PROXY)
                        .orderByDesc(AmountRecordDO::getCreateTime).last("LIMIT 500"))
                .stream().map(this::amountRecordMap).toList();
    }

    @Override
    public List<Map<String, Object>> getPendingAmountReviewNotices() {
        return amountRecordMapper.selectList(new LambdaQueryWrapper<AmountRecordDO>()
                        .eq(AmountRecordDO::getUserId, SecurityFrameworkUtils.getLoginUserId())
                        .eq(AmountRecordDO::getStatus, "待审核")
                        .ne(AmountRecordDO::getRecordSource, TYPE_AUTO_PROXY)
                        .orderByDesc(AmountRecordDO::getCreateTime)
                        .orderByDesc(AmountRecordDO::getId)
                        .last("LIMIT 100"))
                .stream()
                .map(item -> map("id", item.getId(), "type", item.getType(),
                        "createdAt", item.getCreateTime()))
                .toList();
    }

    @Override
    public Map<String, Object> getAmountRecordPage(LotteryReqVO.AmountRecordPage reqVO) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        List<AmountRecordDO> summaryRecords = amountRecordMapper.selectList(amountRecordQuery(userId, reqVO));
        BigDecimal topup = summaryRecords.stream()
                .filter(item -> "上分".equals(item.getType()))
                .map(AmountRecordDO::getAmount).filter(Objects::nonNull)
                .reduce(ZERO, BigDecimal::add);
        BigDecimal withdraw = summaryRecords.stream()
                .filter(item -> "下分".equals(item.getType()))
                .map(AmountRecordDO::getAmount).filter(Objects::nonNull)
                .reduce(ZERO, BigDecimal::add);

        PageResult<AmountRecordDO> page = amountRecordMapper.selectPage(reqVO,
                amountRecordQuery(userId, reqVO).orderByDesc(AmountRecordDO::getCreateTime)
                        .orderByDesc(AmountRecordDO::getId));
        return map("items", page.getList().stream().map(this::amountRecordMap).toList(), "total", page.getTotal(),
                "summary", map("topup", money(topup), "withdraw", money(withdraw),
                        "balance", money(topup.subtract(withdraw))));
    }

    private LambdaQueryWrapper<AmountRecordDO> amountRecordQuery(Long userId, LotteryReqVO.AmountRecordPage reqVO) {
        LambdaQueryWrapper<AmountRecordDO> query = new LambdaQueryWrapper<AmountRecordDO>()
                .eq(AmountRecordDO::getUserId, userId)
                .ne(AmountRecordDO::getRecordSource, TYPE_AUTO_PROXY)
                .like(StrUtil.isNotBlank(StrUtil.trim(reqVO.getNickname())), AmountRecordDO::getMemberName,
                        StrUtil.trim(reqVO.getNickname()));
        int timeType = reqVO.getTimeType() == null ? 1 : reqVO.getTimeType();
        LocalDate today = LocalDate.now();
        if (timeType == 1) {
            query.ge(AmountRecordDO::getCreateTime, today.atStartOfDay())
                    .lt(AmountRecordDO::getCreateTime, today.plusDays(1).atStartOfDay());
        } else if (timeType == 2) {
            LocalDate yesterday = today.minusDays(1);
            query.ge(AmountRecordDO::getCreateTime, yesterday.atStartOfDay())
                    .lt(AmountRecordDO::getCreateTime, today.atStartOfDay());
        } else if (timeType == 3) {
            LocalDate weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            query.ge(AmountRecordDO::getCreateTime, weekStart.atStartOfDay())
                    .lt(AmountRecordDO::getCreateTime, today.plusDays(1).atStartOfDay());
        }
        return query;
    }

    @Override
    public PageResult<Map<String, Object>> getOrders(LotteryReqVO.OrderPage reqVO) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        LambdaQueryWrapper<OrderDO> query = new LambdaQueryWrapper<OrderDO>()
                .eq(OrderDO::getUserId, userId)
                .like(StrUtil.isNotBlank(StrUtil.trim(reqVO.getNickname())), OrderDO::getMemberName,
                        StrUtil.trim(reqVO.getNickname()))
                .like(StrUtil.isNotBlank(StrUtil.trim(reqVO.getPeriod())), OrderDO::getPeriod,
                        StrUtil.trim(reqVO.getPeriod()))
                .orderByDesc(OrderDO::getCreateTime).orderByDesc(OrderDO::getId);
        if (TYPE_AUTO_PROXY.equals(reqVO.getOrderType())) {
            query.eq(OrderDO::getOrderType, TYPE_AUTO_PROXY);
        } else if (TYPE_PLAYER.equals(reqVO.getOrderType())) {
            query.and(wrapper -> wrapper.isNull(OrderDO::getOrderType)
                    .or().ne(OrderDO::getOrderType, TYPE_AUTO_PROXY));
        }
        PageResult<OrderDO> page = orderMapper.selectPage(reqVO, query);
        List<OrderDO> orders = page.getList();
        Map<String, Integer> itemCounts = betItemCountsByOrder(userId, orders);
        Map<String, String> drawResultsByPeriod = drawResultsForOrders(userId, orders);
        Map<String, IssueDO> issuesByPeriod = issuesForOrders(userId, orders);
        List<Map<String, Object>> rows = orders.stream().map(item -> orderSummaryMap(item,
                drawResultsByPeriod.get(item.getPeriod()), itemCounts.getOrDefault(item.getId(), 0),
                issuesByPeriod.get(item.getPeriod()))).toList();
        return new PageResult<>(rows, page.getTotal());
    }

    @Override
    public Map<String, Object> getOrderItems(String id, LotteryReqVO.OrderItemPage reqVO) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        OrderDO order = orderMapper.selectOne(new LambdaQueryWrapper<OrderDO>()
                .eq(OrderDO::getUserId, userId).eq(OrderDO::getId, id));
        if (order == null) throw exception(RECORD_NOT_FOUND);
        List<BetItemDO> snapshots = betItemMapper.selectList(new LambdaQueryWrapper<BetItemDO>()
                .eq(BetItemDO::getUserId, userId).eq(BetItemDO::getOrderId, id)
                .eq(BetItemDO::getPlay, COMPACT_SNAPSHOT_PLAY).orderByAsc(BetItemDO::getId));
        if (!snapshots.isEmpty()) {
            List<BetItemDO> logicalItems = expandCompactSnapshotItems(snapshots);
            logicalItems.sort(Comparator.comparing((BetItemDO item) -> Boolean.TRUE.equals(item.getWon())).reversed()
                    .thenComparing(BetItemDO::getId));
            int total = logicalItems.size();
            int from = Math.min((reqVO.getPageNo() - 1) * reqVO.getPageSize(), total);
            int to = Math.min(from + reqVO.getPageSize(), total);
            String drawResult = drawResultsForOrders(userId, List.of(order)).get(order.getPeriod());
            List<Integer> drawDigits = drawDigitsForDisplay(drawResult);
            IssueDO issue = issuesForOrders(userId, List.of(order)).get(order.getPeriod());
            return map("order", orderSummaryMap(order, drawResult, total, issue),
                    "list", logicalItems.subList(from, to).stream().map(item -> betItemMap(item, drawDigits)).toList(),
                    "total", total);
        }
        PageResult<BetItemDO> page = betItemMapper.selectPage(reqVO, new LambdaQueryWrapper<BetItemDO>()
                .eq(BetItemDO::getUserId, userId).eq(BetItemDO::getOrderId, id)
                .orderByDesc(BetItemDO::getWon).orderByAsc(BetItemDO::getId));
        String drawResult = drawResultsForOrders(userId, List.of(order)).get(order.getPeriod());
        List<Integer> drawDigits = drawDigitsForDisplay(drawResult);
        IssueDO issue = issuesForOrders(userId, List.of(order)).get(order.getPeriod());
        return map("order", orderSummaryMap(order, drawResult, Math.toIntExact(page.getTotal()), issue),
                "list", page.getList().stream().map(item -> betItemMap(item, drawDigits)).toList(),
                "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getOrderHistory(LotteryReqVO.OrderHistoryPage reqVO) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        HistoryRange range = historyRange(reqVO.getTimeType());
        QueryWrapper<OrderDO> pageQuery = historyOrderQuery(userId, reqVO, range)
                .select("period AS periods", "COALESCE(SUM(amount), 0) AS zongTou",
                        "COALESCE(SUM(win), 0) AS zhongJiang",
                        "COALESCE(SUM(win), 0) - COALESCE(SUM(amount), 0) AS yinKui",
                        "COALESCE(SUM(amount), 0) AS shiTou")
                .groupBy("period").orderByDesc("period");
        IPage<Map<String, Object>> page = MyBatisUtils.buildPage(reqVO);
        orderMapper.selectMapsPage(page, pageQuery);
        List<Map<String, Object>> rows = new ArrayList<>(page.getRecords());
        List<String> periods = rows.stream().map(item -> String.valueOf(item.get("periods"))).toList();
        Map<String, Map<String, Object>> marketByPeriod = periods.isEmpty() ? Map.of()
                : marketRouteItemMapper.selectHistoryStatistics(TenantContextHolder.getRequiredTenantId(), userId, periods)
                        .stream().collect(Collectors.toMap(item -> String.valueOf(item.get("period")), Function.identity()));
        rows.forEach(item -> applyHistoryMarketStatistics(item,
                marketByPeriod.get(String.valueOf(item.get("periods")))));

        Map<String, Object> orderSummary = first(orderMapper.selectMaps(historyOrderQuery(userId, reqVO, range)
                .select("COALESCE(SUM(amount), 0) AS total_bet", "COALESCE(SUM(win), 0) AS total_win")));
        Map<String, Object> marketSummary = marketRouteItemMapper.selectHistorySummary(
                TenantContextHolder.getRequiredTenantId(), userId, StrUtil.trim(reqVO.getPeriod()),
                range.start(), range.end());
        BigDecimal totalBet = decimalValue(orderSummary == null ? null : orderSummary.get("total_bet"));
        BigDecimal totalWin = decimalValue(orderSummary == null ? null : orderSummary.get("total_win"));
        BigDecimal marketBet = decimalValue(marketSummary == null ? null : marketSummary.get("bet_money"));
        BigDecimal marketWin = decimalValue(marketSummary == null ? null : marketSummary.get("market_win"));
        Map<String, Object> summary = map("bet", money(totalBet), "win", money(totalWin),
                "profit", money(totalWin.subtract(totalBet)), "real", money(totalBet),
                "marketBet", money(marketBet), "marketWin", money(marketWin),
                "marketRebate", ZERO, "marketProfit", money(marketWin.subtract(marketBet)));
        return map("list", rows, "total", page.getTotal(), "summary", summary);
    }

    private Map<String, Integer> betItemCountsByOrder(Long userId, List<OrderDO> orders) {
        if (orders.isEmpty()) return Map.of();
        Map<String, Integer> result = new HashMap<>();
        orders.stream().filter(item -> value(item.getItemCount(), 0) > 0)
                .forEach(item -> result.put(item.getId(), item.getItemCount()));
        List<String> missingOrderIds = orders.stream().filter(item -> value(item.getItemCount(), 0) <= 0)
                .map(OrderDO::getId).toList();
        if (missingOrderIds.isEmpty()) return result;
        List<Map<String, Object>> counts = DataPermissionUtils.executeIgnore(() -> betItemMapper.selectMaps(
                new QueryWrapper<BetItemDO>().select("order_id", "COUNT(*) AS item_count")
                        .eq("user_id", userId).in("order_id", missingOrderIds).groupBy("order_id")));
        counts.forEach(item -> result.put(String.valueOf(item.get("order_id")),
                Math.toIntExact(decimalValue(item.get("item_count")).longValue())));
        return result;
    }

    private QueryWrapper<OrderDO> historyOrderQuery(Long userId, LotteryReqVO.OrderHistoryPage reqVO,
                                                     HistoryRange range) {
        QueryWrapper<OrderDO> query = new QueryWrapper<OrderDO>()
                .eq("user_id", userId)
                .in("status", "已中奖", "未中奖")
                .and(wrapper -> wrapper.isNull("order_type").or().ne("order_type", TYPE_AUTO_PROXY));
        String period = StrUtil.trim(reqVO.getPeriod());
        if (StrUtil.isNotBlank(period)) query.like("period", period);
        if (range.start() != null) query.ge("create_time", range.start());
        if (range.end() != null) query.lt("create_time", range.end());
        return query;
    }

    private HistoryRange historyRange(Integer timeType) {
        int normalized = timeType == null ? 1 : timeType;
        LocalDate today = LocalDate.now();
        return switch (normalized) {
            case 1 -> new HistoryRange(today.atStartOfDay(), today.plusDays(1).atStartOfDay());
            case 2 -> new HistoryRange(today.minusDays(1).atStartOfDay(), today.atStartOfDay());
            case 3 -> new HistoryRange(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(),
                    today.plusDays(1).atStartOfDay());
            default -> new HistoryRange(null, null);
        };
    }

    /**
     * Member turnover follows the active market session rather than a calendar day:
     * the business date changes at 08:00 and closes at 05:00 on the following date.
     */
    private HistoryRange memberStatisticsRange(Integer timeType) {
        int normalized = timeType == null ? 1 : timeType;
        LocalDateTime now = LocalDateTime.now();
        LocalDate businessDate = now.toLocalTime().isBefore(MEMBER_STATISTICS_OPEN_TIME)
                ? now.toLocalDate().minusDays(1) : now.toLocalDate();
        LocalDate weekStart = businessDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        return switch (normalized) {
            case 1 -> new HistoryRange(businessDate.atTime(MEMBER_STATISTICS_OPEN_TIME),
                    businessDate.plusDays(1).atTime(MEMBER_STATISTICS_CLOSE_TIME));
            case 2 -> new HistoryRange(businessDate.minusDays(1).atTime(MEMBER_STATISTICS_OPEN_TIME),
                    businessDate.atTime(MEMBER_STATISTICS_CLOSE_TIME));
            case 3 -> new HistoryRange(weekStart.atTime(MEMBER_STATISTICS_OPEN_TIME),
                    businessDate.plusDays(1).atTime(MEMBER_STATISTICS_CLOSE_TIME));
            default -> new HistoryRange(null, null);
        };
    }

    private void applyHistoryMarketStatistics(Map<String, Object> row, Map<String, Object> market) {
        BigDecimal totalBet = decimalValue(row.get("zongTou"));
        BigDecimal totalWin = decimalValue(row.get("zhongJiang"));
        BigDecimal marketBet = decimalValue(market == null ? null : market.get("bet_money"));
        BigDecimal marketWin = decimalValue(market == null ? null : market.get("market_win"));
        row.put("zongTou", money(totalBet));
        row.put("zhongJiang", money(totalWin));
        row.put("yinKui", money(totalWin.subtract(totalBet)));
        row.put("shiTou", money(totalBet));
        row.put("betMoney", money(marketBet));
        row.put("marketWin", money(marketWin));
        row.put("marketRebate", ZERO);
        row.put("marketProfit", money(marketWin.subtract(marketBet)));
    }

    @Override
    public List<Map<String, Object>> getDrawHistory(String period) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        String normalizedPeriod = StrUtil.trim(period);
        List<DrawDO> draws = drawMapper.selectList(new LambdaQueryWrapper<DrawDO>()
                .eq(DrawDO::getUserId, userId)
                .like(StrUtil.isNotBlank(normalizedPeriod), DrawDO::getPeriod, normalizedPeriod)
                .orderByDesc(DrawDO::getPeriod).last("LIMIT 500"));
        Map<String, LocalDateTime> drawTimesByPeriod = drawTimesFor(userId, draws);
        return draws.stream().map(item -> drawMap(item, drawTimesByPeriod.get(item.getPeriod()))).toList();
    }

    @Override
    public Map<String, Object> getMemberDetails(String id, Integer timeType) {
        MemberDO member = requireMember(id);
        boolean autoProxy = isAutoProxy(member);
        int normalizedTimeType = timeType != null && Set.of(0, 1, 2, 3).contains(timeType) ? timeType : 0;
        HistoryRange requestedRange = memberStatisticsRange(normalizedTimeType);
        LocalDateTime rangeStart = requestedRange.start();
        if (member.getFlowClearedAt() != null
                && (rangeStart == null || member.getFlowClearedAt().isAfter(rangeStart))) {
            rangeStart = member.getFlowClearedAt();
        }
        LocalDateTime rangeEnd = requestedRange.end();
        boolean emptyRange = rangeStart != null && rangeEnd != null && !rangeStart.isBefore(rangeEnd);

        List<AmountRecordDO> amounts = autoProxy || emptyRange ? List.of()
                : amountRecordMapper.selectList(new LambdaQueryWrapper<AmountRecordDO>()
                        .eq(AmountRecordDO::getUserId, member.getUserId())
                        .eq(AmountRecordDO::getMemberId, id)
                        .and(query -> query.isNull(AmountRecordDO::getRecordSource)
                                .or().ne(AmountRecordDO::getRecordSource, TYPE_AUTO_PROXY))
                        .ge(rangeStart != null, AmountRecordDO::getCreateTime, rangeStart)
                        .lt(rangeEnd != null, AmountRecordDO::getCreateTime, rangeEnd)
                        .orderByDesc(AmountRecordDO::getCreateTime));
        List<OrderDO> orders = autoProxy || emptyRange ? List.of()
                : orderMapper.selectList(new LambdaQueryWrapper<OrderDO>()
                        .eq(OrderDO::getUserId, member.getUserId())
                        .eq(OrderDO::getMemberId, id)
                        .and(query -> query.isNull(OrderDO::getOrderType)
                                .or().ne(OrderDO::getOrderType, TYPE_AUTO_PROXY))
                        .ge(rangeStart != null, OrderDO::getCreateTime, rangeStart)
                        .lt(rangeEnd != null, OrderDO::getCreateTime, rangeEnd)
                        .orderByDesc(OrderDO::getCreateTime));
        List<BalanceLedgerDO> ledgers = autoProxy || emptyRange ? List.of()
                : balanceLedgerMapper.selectList(new LambdaQueryWrapper<BalanceLedgerDO>()
                        .eq(BalanceLedgerDO::getUserId, member.getUserId())
                        .eq(BalanceLedgerDO::getMemberId, id)
                        .ge(rangeStart != null, BalanceLedgerDO::getCreateTime, rangeStart)
                        .lt(rangeEnd != null, BalanceLedgerDO::getCreateTime, rangeEnd)
                        .orderByDesc(BalanceLedgerDO::getCreateTime).last("LIMIT 100"));

        BigDecimal topup = ZERO;
        BigDecimal withdraw = ZERO;
        for (AmountRecordDO record : amounts) {
            if (!"已通过".equals(record.getStatus()) || record.getAmount() == null) continue;
            if ("上分".equals(record.getType())) {
                topup = topup.add(record.getAmount());
            } else if ("下分".equals(record.getType())) {
                withdraw = withdraw.add(record.getAmount().abs());
            }
        }
        BigDecimal rangeTotalBet = money(orders.stream()
                .filter(item -> !"已退码".equals(item.getStatus()))
                .map(OrderDO::getAmount).filter(Objects::nonNull).reduce(ZERO, BigDecimal::add));
        BigDecimal rangeProfitLoss = money(orders.stream()
                .filter(item -> Set.of("已中奖", "未中奖").contains(item.getStatus()))
                .map(item -> value(item.getWin(), ZERO).subtract(value(item.getAmount(), ZERO)))
                .reduce(ZERO, BigDecimal::add));
        Map<String, Object> result = memberMap(member, rebateCalculator.empty());
        result.put("totalBet", rangeTotalBet);
        result.put("profitLoss", rangeProfitLoss);
        result.put("timeType", normalizedTimeType);
        result.put("amountRecords", amounts.stream().map(this::amountRecordMap).toList());
        result.put("amountSummary", map("topup", money(topup), "withdraw", money(withdraw)));
        Map<String, Integer> itemCounts = betItemCountsByOrder(member.getUserId(), orders);
        Map<String, String> drawResultsByPeriod = drawResultsForOrders(member.getUserId(), orders);
        result.put("orders", orders.stream().map(item -> orderSummaryMap(item,
                drawResultsByPeriod.get(item.getPeriod()), itemCounts.getOrDefault(item.getId(), 0))).toList());
        result.put("balanceLedgers", ledgers.stream().map(this::balanceLedgerMap).toList());
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, String> getMemberLinks(String id, String origin) {
        MemberDO member = requireMember(id);
        if (StrUtil.isBlank(member.getOpenId()) || StrUtil.isBlank(member.getShortLinkCode())) {
            if (StrUtil.isBlank(member.getOpenId())) {
                member.setOpenId(IdUtil.fastSimpleUUID());
            }
            if (StrUtil.isBlank(member.getShortLinkCode())) {
                member.setShortLinkCode(nextShortLinkCode());
            }
            memberMapper.updateById(member);
        }
        log(member.getName(), "生成会员链接");
        return linkPayload(member, origin);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, String> rotateMemberLink(String id, String origin) {
        MemberDO member = requireMember(id);
        member.setOpenId(IdUtil.fastSimpleUUID());
        member.setShortLinkCode(nextShortLinkCode());
        member.setVersion(value(member.getVersion(), 0) + 1);
        memberMapper.updateById(member);
        log(member.getName(), "更换会员链接");
        return linkPayload(member, origin);
    }

    @Override
    public String resolveMemberShortLink(String code, String origin) {
        if (StrUtil.isBlank(code) || !code.matches("[A-Za-z0-9]{" + SHORT_LINK_LENGTH + "}")) {
            return null;
        }
        MemberDO member = DataPermissionUtils.executeIgnore(() -> memberMapper.selectOne(
                new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getShortLinkCode, code).last("LIMIT 1")));
        if (member == null || StrUtil.isBlank(member.getOpenId()) || member.getTenantId() == null) {
            return null;
        }
        String base = StrUtil.removeSuffix(StrUtil.blankToDefault(origin, "http://localhost:8080"), "/");
        return base + "/g/" + member.getOpenId() + "?tenantId=" + member.getTenantId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void clearMemberFingerprint(String id) {
        MemberDO member = requireMember(id);
        member.setFingerprint("");
        member.setVersion(value(member.getVersion(), 0) + 1);
        memberMapper.updateById(member);
        log(member.getName(), "抹除会员标识");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int clearAllFingerprints() {
        List<MemberDO> members = memberMapper.selectList(new LambdaQueryWrapper<MemberDO>().ne(MemberDO::getFingerprint, ""));
        members.forEach(item -> {
            item.setFingerprint("");
            item.setVersion(value(item.getVersion(), 0) + 1);
            memberMapper.updateById(item);
        });
        log("-", "抹除全部会员标识 " + members.size() + " 条");
        return members.size();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int changeMemberAvatar(String id) {
        MemberDO member = requireMember(id);
        int avatar = randomPlayerAvatar();
        if (avatar == value(member.getAvatar(), 1)) {
            avatar = avatar == PLAYER_AVATAR_COUNT ? 1 : avatar + 1;
        }
        member.setAvatar(avatar);
        member.setAvatarPath(playerAvatarPath(avatar));
        member.setVersion(value(member.getVersion(), 0) + 1);
        memberMapper.updateById(member);
        log(member.getName(), "更换头像 " + avatar);
        return avatar;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int clearAllMemberFlows(String password) {
        verifyCurrentPassword(password);
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        int cleared = dailyFlowClearService.clearNow(userId, LocalDateTime.now(), loginName());
        if (cleared == 0) log("-", "清理全部会员流水 0 人");
        return cleared;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void clearMember(String id, String password) {
        verifyCurrentPassword(password);
        MemberDO current = requireMember(id);
        MemberDO member = lockMemberForMaintenance(current.getUserId(), id);
        memberMaintenanceLogService.record(member, loginName(), "清操作");
        member.setTotalBet(ZERO);
        member.setProfitLoss(ZERO);
        member.setFlowClearedAt(LocalDateTime.now());
        member.setVersion(value(member.getVersion(), 0) + 1);
        memberMapper.updateById(member);
    }

    @Override
    public Map<String, Object> getMemberDeletionCheck(String id) {
        MemberDO member = requireMember(id);
        return memberDeletionGuard.check(member.getUserId(), id, false).toMap();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMember(String id, String password) {
        verifyCurrentPassword(password);
        MemberDO current = requireMember(id);
        // Stop durable workers before taking the owner finance lock. This avoids a lock cycle with a worker that
        // already owns its task row and is waiting for the normal owner-state -> member lock sequence.
        memberDeletionGuard.stopDependentTasks(current.getUserId(), current);
        MemberDO member = lockMemberForMaintenance(current.getUserId(), id);
        memberMaintenanceLogService.record(member, loginName(), "删除操作");
        rejectPendingMemberAmounts(member);
        memberMapper.deleteById(id);
        normalizePullerRelations();
    }

    private MemberDO lockMemberForMaintenance(Long userId, String memberId) {
        lockOwnerFinance(userId);
        MemberDO member = DataPermissionUtils.executeIgnore(() -> memberMapper.selectOne(
                new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getUserId, userId)
                        .eq(MemberDO::getId, memberId).last("LIMIT 1 FOR UPDATE")));
        if (member == null) throw exception(MEMBER_NOT_FOUND);
        return member;
    }

    private void rejectPendingMemberAmounts(MemberDO member) {
        List<AmountRecordDO> pending = DataPermissionUtils.executeIgnore(() -> amountRecordMapper.selectList(
                new LambdaQueryWrapper<AmountRecordDO>().eq(AmountRecordDO::getUserId, member.getUserId())
                        .eq(AmountRecordDO::getMemberId, member.getId())
                        .eq(AmountRecordDO::getStatus, "待审核").orderByAsc(AmountRecordDO::getCreateTime)));
        LocalDateTime now = LocalDateTime.now();
        String actor = loginName();
        for (AmountRecordDO record : pending) {
            record.setStatus("已拒绝");
            record.setRemark("会员已删除，系统自动拒绝");
            record.setAuditedAt(now);
            record.setAuditedBy(actor);
            int updated = amountRecordMapper.update(record, new LambdaUpdateWrapper<AmountRecordDO>()
                    .eq(AmountRecordDO::getId, record.getId())
                    .eq(AmountRecordDO::getUserId, member.getUserId())
                    .eq(AmountRecordDO::getStatus, "待审核"));
            if (updated == 1) updateAmountRequestReply(record, member);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveDiscounts(LotteryReqVO.Discounts reqVO) {
        reqVO.getMembers().forEach(item -> {
            MemberDO member = requireMember(item.getId());
            if (isAutoProxy(member)) return;
            if (item.getNormalRate() != null) member.setNormalRate(item.getNormalRate());
            if (item.getLhhRate() != null) member.setLhhRate(item.getLhhRate());
            if (item.getPartnerNormalRate() != null) member.setPartnerNormalRate(item.getPartnerNormalRate());
            if (item.getPartnerLhhRate() != null) member.setPartnerLhhRate(item.getPartnerLhhRate());
            if (item.getPartner() != null) member.setPartner(StrUtil.blankToDefault(item.getPartner().trim(), "无"));
            if (item.getPuller() != null) member.setTag(Boolean.TRUE.equals(item.getPuller()) ? "拉手" : "普通");
            normalizeSelfPartner(member);
            memberMapper.updateById(member);
        });
        normalizePullerRelations();
        log("-", "保存会员返水及拉手设置");
    }

    @Override
    public Map<String, Object> getDefaultRebateRates() {
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        LotteryConfigDO config = findUserConfig(userId);
        return map("normalRate", value(config == null ? null : config.getDefaultNormalRebateRate(), ZERO),
                "lhhRate", value(config == null ? null : config.getDefaultLhhRebateRate(), ZERO));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveDefaultRebateRates(LotteryReqVO.RebateDefaults reqVO) {
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        BigDecimal normalRate = reqVO.getNormalRate();
        BigDecimal lhhRate = reqVO.getLhhRate();
        LotteryConfigDO config = requireConfig(userId);
        config.setDefaultNormalRebateRate(normalRate);
        config.setDefaultLhhRebateRate(lhhRate);
        lotteryConfigMapper.updateById(config);
        memberMapper.update(null, new LambdaUpdateWrapper<MemberDO>()
                .eq(MemberDO::getUserId, userId)
                .and(wrapper -> wrapper.isNull(MemberDO::getMemberType)
                        .or().ne(MemberDO::getMemberType, MEMBER_BOT))
                .and(wrapper -> wrapper.isNull(MemberDO::getAutoProxy)
                        .or().eq(MemberDO::getAutoProxy, false))
                .set(MemberDO::getNormalRate, normalRate)
                .set(MemberDO::getLhhRate, lhhRate));
        log("-", "一键设置默认反水比例：普通 " + normalRate + "% / 龙虎和 " + lhhRate + "%");
    }

    private void normalizeSelfPartner(MemberDO member) {
        if (StrUtil.isBlank(member.getPartner()) || "无".equals(member.getPartner())
                || Objects.equals(member.getName(), member.getPartner())) {
            member.setPartner("无");
        }
    }

    private void normalizePullerRelations() {
        List<MemberDO> members = memberMapper.selectList(new LambdaQueryWrapper<MemberDO>()
                .ne(MemberDO::getMemberType, MEMBER_BOT).eq(MemberDO::getAutoProxy, false));
        Set<String> pullerNames = members.stream().filter(member -> "拉手".equals(member.getTag()))
                .map(MemberDO::getName).collect(Collectors.toSet());
        for (MemberDO member : members) {
            String partner = value(member.getPartner(), "无");
            if (!pullerNames.contains(partner) || Objects.equals(member.getName(), partner)) {
                if (!"无".equals(partner)) {
                    member.setPartner("无");
                    memberMapper.updateById(member);
                }
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> applyRebates() {
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        return applyRebatesInternal(userId, loginName());
    }

    private Map<String, Object> applyRebatesInternal(Long userId, String actor) {
        long rebateStartedAt = System.nanoTime();
        lockOwnerFinance(userId);
        long lockMs = elapsedMillis(rebateStartedAt);
        List<MemberDO> members = DataPermissionUtils.executeIgnore(() -> memberMapper.selectList(
                new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getUserId, userId)
                        .ne(MemberDO::getMemberType, MEMBER_BOT).eq(MemberDO::getAutoProxy, false)
                        .last("FOR UPDATE")));
        long memberReadMs = elapsedMillis(rebateStartedAt) - lockMs;
        if (members.stream().noneMatch(rebateCalculator::hasAnyConfiguredRate)) {
            // No configured rate can produce a rebate. Avoid reading and expanding every historical bet
            // on each draw; large compact snapshots made this no-op path take several seconds per owner.
            logAs(userId, actor, "-", "发放返水 0 人，合计 0.00");
            LOGGER.info("Lucky5 rebate skipped zero rates user={} members={} lockMs={} memberReadMs={} totalMs={}",
                    userId, members.size(), lockMs, memberReadMs, elapsedMillis(rebateStartedAt));
            return map("count", 0, "amount", ZERO, "totalAmount", ZERO, "members", List.of());
        }
        boolean separateDragonRebate = enabled("dragonTigerSeparateRebate", userId);
        BigDecimal total = ZERO;
        int count = 0;
        List<Map<String, Object>> paidMembers = new ArrayList<>();
        Map<String, MemberDO> pullersByName = members.stream().filter(member -> "拉手".equals(member.getTag()))
                .collect(Collectors.toMap(MemberDO::getName, Function.identity(), (first, ignored) -> first));
        for (MemberDO member : members) {
            LotteryRebateCalculator.RebateResult rebate = calculateMemberRebate(member,
                    separateDragonRebate, true, true);
            BigDecimal ownAmount = rebate.totalAmount();
            MemberDO puller = pullersByName.get(member.getPartner());
            BigDecimal pullerAmount = puller == null || Objects.equals(puller.getId(), member.getId())
                    ? ZERO : rebate.partnerTotalAmount();
            BigDecimal amount = ownAmount.add(pullerAmount);
            if (amount.signum() <= 0) continue;
            RebateRecordDO record = new RebateRecordDO();
            record.setId(id());
            record.setMemberId(member.getId());
            record.setNormalBet(rebate.pendingNormalBet());
            record.setDragonBet(rebate.pendingDragonBet());
            record.setNormalAmount(rebate.normalAmount());
            record.setDragonAmount(rebate.dragonAmount());
            record.setPartnerMemberId(pullerAmount.signum() > 0 ? puller.getId() : null);
            record.setPartnerNormalAmount(pullerAmount.signum() > 0 ? rebate.partnerNormalAmount() : ZERO);
            record.setPartnerDragonAmount(pullerAmount.signum() > 0 ? rebate.partnerDragonAmount() : ZERO);
            record.setPartnerTotalAmount(pullerAmount);
            record.setTotalAmount(amount);
            record.setUserId(member.getUserId());
            rebateRecordMapper.insert(record);
            if (ownAmount.signum() > 0) {
                String remark = "普通 " + rebate.normalAmount() + " / 龙虎 " + rebate.dragonAmount();
                balanceLedgerService.change(member, ownAmount, LotteryBalanceLedgerService.REBATE,
                        record.getId(), actor, remark);
                insertRebateAmountRecord(record.getId(), member, ownAmount, remark, actor);
                count++;
                paidMembers.add(map("id", member.getId(), "name", member.getName(), "amount", ownAmount,
                        "role", "玩家"));
            }
            if (pullerAmount.signum() > 0) {
                String remark = "拉手返水，来源 " + member.getName() + "：普通 " + rebate.partnerNormalAmount()
                        + " / 龙虎 " + rebate.partnerDragonAmount();
                String amountRecordId = id();
                balanceLedgerService.change(puller, pullerAmount, LotteryBalanceLedgerService.REBATE,
                        amountRecordId, actor, remark);
                insertRebateAmountRecord(amountRecordId, puller, pullerAmount, remark, actor);
                count++;
                paidMembers.add(map("id", puller.getId(), "name", puller.getName(), "amount", pullerAmount,
                        "role", "拉手", "sourceMember", member.getName()));
            }
            total = total.add(amount);
        }
        long calculationAndWriteMs = elapsedMillis(rebateStartedAt) - lockMs - memberReadMs;
        logAs(userId, actor, "-", "发放返水 " + count + " 人，合计 " + money(total));
        LOGGER.info("Lucky5 rebate completed user={} members={} paid={} lockMs={} memberReadMs={} "
                        + "calculationAndWriteMs={} totalMs={}",
                userId, members.size(), count, lockMs, memberReadMs, calculationAndWriteMs,
                elapsedMillis(rebateStartedAt));
        return map("count", count, "amount", money(total), "totalAmount", money(total), "members", paidMembers);
    }

    private void insertRebateAmountRecord(String id, MemberDO member, BigDecimal amount, String remark, String actor) {
        AmountRecordDO amountRecord = new AmountRecordDO();
        amountRecord.setId(id);
        amountRecord.setMemberId(member.getId());
        amountRecord.setMemberName(member.getName());
        amountRecord.setType("返水");
        amountRecord.setAmount(amount);
        amountRecord.setStatus("已通过");
        amountRecord.setRecordSource("REBATE");
        amountRecord.setRemark(remark);
        amountRecord.setAuditedAt(LocalDateTime.now());
        amountRecord.setAuditedBy(actor);
        amountRecord.setUserId(member.getUserId());
        amountRecordMapper.insert(amountRecord);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void clearChimaRecords(String password) {
        verifyCurrentPassword(password);
        SystemStateDO state = requireState();
        state.setChimaClearedAt(LocalDateTime.now());
        systemStateMapper.updateById(state);
        chimaRecordMapper.selectList(null).forEach(item -> {
            item.setFakeAmount(ZERO);
            item.setTotalWin(ZERO);
            chimaRecordMapper.updateById(item);
        });
        log("-", "清理吃码记录");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void auditAmount(String id, LotteryReqVO.Audit reqVO) {
        AmountRecordDO record = amountRecordMapper.selectById(id);
        if (record == null) throw exception(RECORD_NOT_FOUND);
        if (!"待审核".equals(record.getStatus())) throw exception(RECORD_ALREADY_PROCESSED);
        if (!Set.of("已通过", "已拒绝").contains(reqVO.getStatus())) throw exception(RECORD_NOT_FOUND);
        requireTransferType(record.getType());
        MemberDO member = requireMember(record.getMemberId());
        record.setStatus(reqVO.getStatus());
        record.setRemark(StrUtil.blankToDefault(reqVO.getRemark(), value(record.getRemark(), "")));
        record.setAuditedAt(LocalDateTime.now());
        record.setAuditedBy(loginName());
        int audited = amountRecordMapper.update(record, new LambdaUpdateWrapper<AmountRecordDO>()
                .eq(AmountRecordDO::getId, id).eq(AmountRecordDO::getUserId, record.getUserId())
                .eq(AmountRecordDO::getStatus, "待审核"));
        if (audited != 1) throw exception(RECORD_ALREADY_PROCESSED);
        if ("已通过".equals(reqVO.getStatus())) {
            BigDecimal delta = "下分".equals(record.getType()) ? record.getAmount().negate() : record.getAmount();
            balanceLedgerService.change(member, delta, "上分".equals(record.getType())
                            ? LotteryBalanceLedgerService.DEPOSIT : LotteryBalanceLedgerService.WITHDRAW,
                    record.getId(), loginName(), value(record.getRemark(), "上下分审核"));
        }
        updateAmountRequestReply(record, member);
        log(member.getName(), record.getType() + reqVO.getStatus());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> placeBet(LotteryReqVO.PlaceBet reqVO) {
        try {
            return betResultMap(placeBetInternal(reqVO, loginName(), TYPE_PLAYER));
        } catch (LotteryMarketBalanceService.InsufficientBalanceException ex) {
            throw exception(MARKET_BALANCE_NOT_ENOUGH);
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Map<String, Object> placeAutoBet(Long userId, LotteryReqVO.PlaceBet reqVO, String actor) {
        return DataPermissionUtils.executeIgnore(() -> {
            MemberDO member = requireMember(reqVO.getMemberId(), userId);
            if (!isAutoProxy(member) || !bool(member.getAutoBetEnabled())) throw exception(RECORD_NOT_FOUND);
            reqVO.setMemberId(member.getId());
            BetResult result = placeBetInternal(reqVO, actor, TYPE_AUTO_PROXY);
            if (!result.duplicate()) {
                MessageDO message = messageMapper.selectById(result.messageId());
                if (message != null) {
                    message.setCommandType("BET");
                    message.setMessageType(TYPE_AUTO_PROXY);
                    message.setReply(robotReplyTemplate.betReceipt(result.member(), result.period(), reqVO.getContent(),
                            result.periodSequence(), result.itemCount(), result.amount(), result.balance()));
                    message.setProcessedAt(LocalDateTime.now());
                    messageMapper.updateById(message);
                }
            }
            return betResultMap(result);
        });
    }

    @Override
    public Map<String, Object> prepareAutoProxyBet(Long userId, String memberId, String content) {
        return DataPermissionUtils.executeIgnore(() -> {
            MemberDO member = requireMember(memberId, userId);
            if (!isAutoProxy(member) || !bool(member.getAutoBetEnabled())) throw exception(RECORD_NOT_FOUND);
            List<LotteryBettingService.ParsedBet> parsed = bettingService.parse(content, getEffectiveOdds(userId));
            BigDecimal required = money(parsed.stream().map(LotteryBettingService.ParsedBet::amount)
                    .reduce(ZERO, BigDecimal::add));
            return map("requiredAmount", required, "balance", money(member.getBalance()), "itemCount", parsed.size());
        });
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Map<String, Object> autoTopUpProxy(Long userId, String memberId, String period, BigDecimal amount) {
        return DataPermissionUtils.executeIgnore(() -> {
            MemberDO member = requireMember(memberId, userId);
            if (!isAutoProxy(member) || !bool(member.getAutoBetEnabled()) || amount == null || amount.signum() <= 0) {
                throw exception(RECORD_NOT_FOUND);
            }
            LotteryReqVO.Transfer transfer = new LotteryReqVO.Transfer();
            transfer.setType("上分");
            transfer.setAmount(money(amount));
            transfer.setRemark("自动托虚拟积分不足，系统自动审核");
            String memberKey = UUID.nameUUIDFromBytes(memberId.getBytes(StandardCharsets.UTF_8))
                    .toString().replace("-", "");
            return approveAutoProxyTransfer(member, transfer, period, CHANNEL_WEB_GROUP,
                    "auto-proxy-topup:" + memberKey + ":" + period, "自动托:" + member.getName(), true);
        });
    }

    private Map<String, Object> approveAutoProxyTransfer(MemberDO member, LotteryReqVO.Transfer transfer,
                                                          String period, String channel, String externalId,
                                                          String actor) {
        return approveAutoProxyTransfer(member, transfer, period, channel, externalId, actor, false);
    }

    private Map<String, Object> approveAutoProxyTransfer(MemberDO member, LotteryReqVO.Transfer transfer,
                                                          String period, String channel, String externalId,
                                                          String actor, boolean administrativeTransfer) {
        requireTransferType(transfer.getType());
        if (StrUtil.isNotBlank(externalId)) {
            MessageDO existing = DataPermissionUtils.executeIgnore(() -> messageMapper.selectOne(
                    new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, member.getUserId())
                            .eq(MessageDO::getExternalId, externalId).last("LIMIT 1")));
            if (existing != null) {
                return map("duplicate", true, "messageId", existing.getId(), "reply", existing.getReply(),
                        "balance", money(member.getBalance()), "commandType", existing.getCommandType());
            }
        }
        String recordId = id();
        BigDecimal delta = "下分".equals(transfer.getType()) ? transfer.getAmount().negate() : transfer.getAmount();
        LotteryBalanceLedgerService.BalanceChange change = balanceLedgerService.change(member, delta,
                "上分".equals(transfer.getType()) ? LotteryBalanceLedgerService.DEPOSIT
                        : LotteryBalanceLedgerService.WITHDRAW,
                recordId, actor, value(transfer.getRemark(), "自动托上下分自动审核"));
        AmountRecordDO record = new AmountRecordDO();
        record.setId(recordId);
        record.setMemberId(member.getId());
        record.setMemberName(member.getName());
        record.setType(transfer.getType());
        record.setAmount(money(transfer.getAmount()));
        record.setStatus("已通过");
        record.setRecordSource(TYPE_AUTO_PROXY);
        record.setRemark(value(transfer.getRemark(), "自动托上下分自动审核"));
        record.setAuditedAt(LocalDateTime.now());
        record.setAuditedBy(actor);
        record.setUserId(member.getUserId());
        amountRecordMapper.insert(record);

        MessageDO message = new MessageDO();
        message.setChannel(StrUtil.blankToDefault(channel, CHANNEL_WEB_GROUP));
        message.setMemberId(member.getId());
        message.setMember(member.getName());
        message.setPeriod(StrUtil.blankToDefault(period, ""));
        message.setContent(administrativeTransfer ? "" : ("上分".equals(transfer.getType()) ? "上" : "下")
                + robotReplyTemplate.number(transfer.getAmount()));
        message.setStatus("已通过");
        message.setExternalId(externalId);
        message.setError("");
        message.setCommandType("上分".equals(transfer.getType()) ? "DEPOSIT_REQUEST" : "WITHDRAW_REQUEST");
        message.setMessageType(TYPE_AUTO_PROXY);
        String reply = administrativeTransfer
                ? robotReplyTemplate.adminTransfer(member.getName(), transfer.getType(), transfer.getAmount(),
                        change.after())
                : robotReplyTemplate.amountAudited(member.getName(), transfer.getType(), transfer.getAmount(),
                        "已通过", change.after());
        message.setReply(roomDisplayText(reply));
        message.setProcessedAt(LocalDateTime.now());
        message.setUserId(member.getUserId());
        messageMapper.insert(message);
        return map("duplicate", false, "recordId", recordId, "messageId", message.getId(),
                "reply", message.getReply(), "balance", change.after(), "commandType", message.getCommandType());
    }

    private BetResult placeBetInternal(LotteryReqVO.PlaceBet reqVO, String actor) {
        return placeBetInternal(reqVO, actor, TYPE_PLAYER);
    }

    private BetResult placeBetInternal(LotteryReqVO.PlaceBet reqVO, String actor, String requestedOrderType) {
        return placeBetInternal(reqVO, actor, requestedOrderType, null);
    }

    private BetResult placeBetInternal(LotteryReqVO.PlaceBet reqVO, String actor, String requestedOrderType,
                                       String followId) {
        return placeBetInternal(reqVO, actor, requestedOrderType, followId, false);
    }

    private BetResult placeBetInternal(LotteryReqVO.PlaceBet reqVO, String actor, String requestedOrderType,
                                       String followId, boolean roomSubmission) {
        long placementStartedAt = System.nanoTime();
        MemberDO member = StrUtil.isNotBlank(reqVO.getMemberId()) ? requireMember(reqVO.getMemberId())
                : findMemberByName(reqVO.getMemberName());
        if (member == null) throw exception(MEMBER_NOT_FOUND);
        String orderType = isAutoProxy(member) ? TYPE_AUTO_PROXY : value(requestedOrderType, TYPE_PLAYER);
        if (StrUtil.isNotBlank(reqVO.getExternalId())) {
            MessageDO existing = DataPermissionUtils.executeIgnore(() -> messageMapper.selectOne(
                    new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, member.getUserId())
                            .eq(MessageDO::getExternalId, reqVO.getExternalId())));
            if (existing != null) {
                if (StrUtil.isNotBlank(existing.getOrderId())) return existingBetResult(existing, member);
                throw exception(EXTERNAL_MESSAGE_EXISTS);
            }
        }
        SystemStateDO state = lockOwnerFinance(member.getUserId());
        if (!bool(state.getRoomOpen())) throw exception(ROOM_CLOSED);
        String channel = StrUtil.blankToDefault(reqVO.getChannel(), CHANNEL_WEB_GROUP);
        if (CHANNEL_WEB_GROUP.equals(channel) && !enabled("pullEnable", member.getUserId())) throw exception(ROOM_CLOSED);

        LotteryConfigDO config = requireConfig(member.getUserId());
        boolean realMarketOrder = !TYPE_AUTO_PROXY.equals(orderType) && !bool(config.getBossMode());
        if (realMarketOrder) {
            requireRealMarketReady(member.getUserId(), config);
        }
        if (bool(member.getWebOnly()) && !Set.of(CHANNEL_WEB_GROUP, CHANNEL_WEB_PRIVATE).contains(channel)) {
            throw exception(ROOM_CLOSED);
        }
        if ("私聊".equals(channel) && (!enabled("privateMode", member.getUserId()) || !bool(member.getPrivateChat()))) {
            throw exception(PRIVATE_BET_DISABLED);
        }
        String integrationKey = Map.of("微信", "wechat", "飞鱼", "fish", "蓝鲸", "blueWhale").get(channel);
        if (integrationKey != null) {
            IntegrationDO integration = DataPermissionUtils.executeIgnore(() -> integrationMapper.selectOne(
                    new LambdaQueryWrapper<IntegrationDO>().eq(IntegrationDO::getUserId, member.getUserId())
                            .eq(IntegrationDO::getIntegrationKey, integrationKey)));
            if (integration == null || !"已登录".equals(integration.getStatus())) throw exception(INTEGRATION_NOT_READY);
        }

        DrawDO existingDraw = DataPermissionUtils.executeIgnore(() -> drawMapper.selectOne(new LambdaQueryWrapper<DrawDO>()
                .eq(DrawDO::getUserId, member.getUserId()).eq(DrawDO::getPeriod, reqVO.getPeriod())));
        if (existingDraw != null) throw exception(PERIOD_ALREADY_SETTLED);
        IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(new LambdaQueryWrapper<IssueDO>()
                .eq(IssueDO::getUserId, member.getUserId()).eq(IssueDO::getPeriod, reqVO.getPeriod())));
        if (issue == null || !"OPEN".equals(issue.getStatus()) || issue.getOpenedAt() == null) {
            throw exception(ISSUE_NOT_OPEN);
        }
        if (issueFreshnessPolicy.isStale(issue)) throw exception(ISSUE_SOURCE_STALE);
        if (issueFreshnessPolicy.isBettingClosed(issue)) throw exception(ISSUE_NOT_OPEN);
        List<OddDO> odds = getEffectiveOdds(member.getUserId());
        int playType = value(config.getPlayType(), 2);
        long parseStartedAt = System.nanoTime();
        LotteryBettingService.RoomCommands commands = roomSubmission
                ? bettingService.parseRoomCommands(reqVO.getContent(), odds, bet -> isPlayAllowed(playType, bet))
                : new LotteryBettingService.RoomCommands(bettingService.parseCommands(reqVO.getContent(), odds), List.of());
        List<LotteryBettingService.ParsedCommand> parsedCommands = commands.accepted();
        List<LotteryBettingService.ParsedBet> parsed = parsedCommands.stream()
                .flatMap(command -> command.items().stream()).toList();
        long parseElapsedMs = elapsedMillis(parseStartedAt);
        if (!roomSubmission && parsed.stream().anyMatch(bet -> !isPlayAllowed(playType, bet))) {
            throw exception(PLAY_TYPE_DISABLED);
        }
        String originalContent = reqVO.getContent().trim();
        String acceptedContent = commands.rejected().isEmpty() ? originalContent : parsedCommands.stream()
                .map(LotteryBettingService.ParsedCommand::content).collect(Collectors.joining("\n"));
        if (roomSubmission) duplicateBetGuard.check(member, acceptedContent);
        BigDecimal total = money(parsed.stream().map(LotteryBettingService.ParsedBet::amount).reduce(ZERO, BigDecimal::add));
        if (value(member.getBalance(), ZERO).compareTo(total) < 0) throw exception(MEMBER_BALANCE_NOT_ENOUGH);
        // A market capability rejection is shown as a normal robot reply by the room handler. Validate it
        // before allocating a sequence, debiting the member or inserting an order; otherwise catching that
        // rejection would commit an orphan order and its balance debit in the room transaction.
        OrderDO order = new OrderDO();
        order.setId(id());
        order.setUserId(member.getUserId());
        order.setPeriod(reqVO.getPeriod().trim());
        List<BetItemDO> expandedMarketItems = realMarketOrder ? materializedBetItems(order, parsed) : List.of();
        LotteryMarketRoutingService.CompactPlan marketPlan = realMarketOrder
                ? marketRoutingService.planCompact(member.getUserId(), member, expandedMarketItems)
                : null;
        // Reject before allocating a sequence, debiting the member or creating an order when the amount that must
        // reach the real market exceeds its current balance.  The balance reader shares the same reusable owner
        // session as BatchBet, so this guard does not create a second login or evict the pending write session.
        if (marketPlan != null) marketBalanceService.requireSufficient(config, marketPlan.marketTotal());

        int periodSequence = allocatePeriodSequence(member.getUserId(), reqVO.getPeriod().trim());

        int oldMemberVersion = value(member.getVersion(), 0);
        BigDecimal balanceBefore = money(member.getBalance());
        BigDecimal balance = money(balanceBefore.subtract(total));
        BigDecimal totalBet = money(value(member.getTotalBet(), ZERO).add(total));
        int memberUpdated = memberMapper.update(null, new LambdaUpdateWrapper<MemberDO>()
                .eq(MemberDO::getId, member.getId()).eq(MemberDO::getUserId, member.getUserId())
                .eq(MemberDO::getVersion, oldMemberVersion).ge(MemberDO::getBalance, total)
                .set(MemberDO::getBalance, balance).set(MemberDO::getTotalBet, totalBet)
                .set(MemberDO::getVersion, oldMemberVersion + 1));
        if (memberUpdated != 1) {
            MemberDO current = requireMember(member.getId(), member.getUserId());
            if (money(current.getBalance()).compareTo(total) < 0) throw exception(MEMBER_BALANCE_NOT_ENOUGH);
            throw exception(BET_STATE_CHANGED);
        }

        order.setMemberId(member.getId());
        order.setMemberName(member.getName());
        order.setContent(acceptedContent);
        order.setAmount(total);
        BigDecimal dragonBetAmount = money(parsed.stream().filter(item -> "龙虎".equals(item.play()))
                .map(LotteryBettingService.ParsedBet::amount).reduce(ZERO, BigDecimal::add));
        order.setDragonBetAmount(dragonBetAmount);
        order.setNormalBetAmount(money(total.subtract(dragonBetAmount)));
        order.setWin(ZERO);
        order.setStatus("未开奖");
        order.setSource(TYPE_AUTO_PROXY.equals(orderType) ? "自动托"
                : CHANNEL_WEB_PRIVATE.equals(channel) ? "私聊" : channel);
        order.setOrderType(orderType);
        order.setFollowId(followId);
        order.setDeliveryMode(realMarketOrder ? "MARKET_ADAPTER" : "LOCAL_ONLY");
        order.setMarketStatus(realMarketOrder ? "PENDING" : "NOT_REQUIRED");
        order.setMarketOrderId("");
        order.setMarketError("");
        order.setMarketAttempts(0);
        order.setItemCount(parsed.size());
        order.setPeriodSequence(periodSequence);
        order.setVersion(0);
        orderMapper.insert(order);
        member.setBalance(balance);
        member.setVersion(oldMemberVersion + 1);
        balanceLedgerService.recordAppliedChange(member, balanceBefore, balance,
                LotteryBalanceLedgerService.BET_DEBIT, order.getId(), actor,
                "期号 " + order.getPeriod() + " 下注 " + order.getContent());
        long itemBuildStartedAt = System.nanoTime();
        // Every order type persists one compact row per original sub-command. Real-market dispatch receives a
        // separate in-memory expansion only; persisting it first used to create thousands of rows and delay the
        // BatchBet by seconds (and its state update by up to a minute).
        List<BetItemDO> orderItems = compactSnapshotItems(order, parsedCommands);
        long itemBuildElapsedMs = elapsedMillis(itemBuildStartedAt);
        long itemInsertStartedAt = System.nanoTime();
        insertBetItems(orderItems);
        long itemInsertElapsedMs = elapsedMillis(itemInsertStartedAt);
        long postInsertStartedAt = System.nanoTime();
        if (realMarketOrder) {
            LotteryMarketRoutingService.RoutingResult routing = marketRoutingService.persistCompact(
                    order.getId(), order.getPeriod(), marketPlan);
            order.setDeliveryMode(routing.deliveryMode());
            order.setMarketStatus(routing.marketStatus());
            orderMapper.updateById(order);
            if (routing.marketAmount().signum() > 0) {
                eventPublisher.publishEvent(new LotteryMarketOrderDispatchEvent(
                        TenantContextHolder.getRequiredTenantId(), member.getUserId(), order.getId(),
                        LotteryMarketOrderDispatchEvent.Action.SUBMIT));
            }
        }
        MessageDO message = new MessageDO();
        message.setChannel(channel);
        message.setMemberId(member.getId());
        message.setMember(member.getName());
        message.setPeriod(order.getPeriod());
        message.setContent(originalContent);
        message.setStatus("已下单");
        message.setOrderId(order.getId());
        message.setExternalId(reqVO.getExternalId());
        message.setError("");
        message.setCommandType("BET");
        message.setMessageType(orderType);
        message.setReply(robotReplyTemplate.betReceipt(member.getName(), order.getPeriod(), order.getContent(),
                periodSequence, parsed.size(), total, balance, commands.rejected()));
        message.setProcessedAt(LocalDateTime.now());
        message.setCreateTime(roomMessageCreateTime(reqVO.getSentAt()));
        message.setUserId(member.getUserId());
        messageMapper.insert(message);
        if (!TYPE_AUTO_PROXY.equals(orderType)) {
            logAs(member.getUserId(), actor, member.getName(), "下注 " + total + "，期号 " + order.getPeriod());
        }
        logLargeBetTiming(parsed.size(), realMarketOrder, placementStartedAt, parseElapsedMs,
                itemBuildElapsedMs, itemInsertElapsedMs, postInsertStartedAt);
        return new BetResult(message.getId(), order.getId(), member.getName(), order.getPeriod(), total, balance,
                parsed.size(), periodSequence, parsed.stream().limit(20).toList(), order.getStatus(), order.getDeliveryMode(),
                order.getMarketStatus(), false, message.getReply());
    }

    private boolean isPlayAllowed(int playType, LotteryBettingService.ParsedBet bet) {
        boolean dragonTiger = "龙虎".equals(bet.play());
        return switch (playType) {
            case 0 -> !dragonTiger;
            case 1 -> dragonTiger;
            default -> true;
        };
    }

    private List<BetItemDO> materializedBetItems(OrderDO order, List<LotteryBettingService.ParsedBet> parsed) {
        List<BetItemDO> items = new ArrayList<>(parsed.size());
        for (LotteryBettingService.ParsedBet value : parsed) {
            BetItemDO item = new BetItemDO();
            item.setId(detailId());
            item.setOrderId(order.getId());
            item.setPlay(value.play());
            item.setSelection(value.selection());
            item.setAmount(value.amount());
            item.setOdds(value.odds());
            item.setPayout(ZERO);
            item.setUserId(order.getUserId());
            items.add(item);
        }
        return items;
    }

    private List<BetItemDO> compactSnapshotItems(OrderDO order,
                                                   List<LotteryBettingService.ParsedCommand> commands) {
        List<BetItemDO> items = new ArrayList<>(commands.size());
        for (LotteryBettingService.ParsedCommand command : commands) {
            List<LotteryBettingService.ParsedBet> parsed = command.items();
            BetItemDO item = new BetItemDO();
            item.setId(detailId());
            item.setOrderId(order.getId());
            item.setPlay(COMPACT_SNAPSHOT_PLAY);
            item.setSelection("已快照 " + parsed.size() + " 注");
            item.setSnapshotJson(compactSnapshotJson(command.content(), parsed));
            item.setAmount(money(parsed.stream().map(LotteryBettingService.ParsedBet::amount)
                    .reduce(ZERO, BigDecimal::add)));
            item.setOdds(ZERO);
            item.setPayout(ZERO);
            item.setUserId(order.getUserId());
            items.add(item);
        }
        return items;
    }

    private String compactSnapshotJson(String command, List<LotteryBettingService.ParsedBet> parsed) {
        BigDecimal dragonBetAmount = money(parsed.stream().filter(item -> "龙虎".equals(item.play()))
                .map(LotteryBettingService.ParsedBet::amount).reduce(ZERO, BigDecimal::add));
        BigDecimal normalBetAmount = money(parsed.stream().filter(item -> !"龙虎".equals(item.play()))
                .map(LotteryBettingService.ParsedBet::amount).reduce(ZERO, BigDecimal::add));
        List<Map<String, Object>> items = parsed.stream().map(item -> map(
                "play", item.play(), "selection", item.selection(), "amount", item.amount(), "odds", item.odds(),
                "won", null, "payout", ZERO)).toList();
        return JSONUtil.toJsonStr(map("version", COMPACT_SNAPSHOT_VERSION, "command", command,
                "normalBetAmount", normalBetAmount, "dragonBetAmount", dragonBetAmount, "items", items));
    }

    private boolean isCompactSnapshot(BetItemDO item) {
        return COMPACT_SNAPSHOT_PLAY.equals(item.getPlay()) && StrUtil.isNotBlank(item.getSnapshotJson());
    }

    private List<CompactBet> readCompactSnapshot(BetItemDO item) {
        if (!isCompactSnapshot(item)) return List.of();
        try {
            JSONObject snapshot = JSONUtil.parseObj(item.getSnapshotJson());
            if (value(snapshot.getInt("version"), 0) != COMPACT_SNAPSHOT_VERSION) {
                throw exception(BET_CONTENT_INVALID);
            }
            JSONArray values = snapshot.getJSONArray("items");
            if (values == null) throw exception(BET_CONTENT_INVALID);
            List<CompactBet> result = new ArrayList<>(values.size());
            for (Object value : values) {
                JSONObject parsed = JSONUtil.parseObj(value);
                String play = parsed.getStr("play");
                String selection = parsed.getStr("selection");
                BigDecimal amount = parsed.getBigDecimal("amount");
                BigDecimal odds = parsed.getBigDecimal("odds");
                if (StrUtil.isBlank(play) || StrUtil.isBlank(selection) || amount == null || odds == null) {
                    throw exception(BET_CONTENT_INVALID);
                }
                result.add(new CompactBet(play, selection, amount, odds, parsed.getBool("won"),
                        parsed.getBigDecimal("payout")));
            }
            return result;
        } catch (ServiceException serviceException) {
            throw serviceException;
        } catch (RuntimeException parseException) {
            LOGGER.error("Lucky5 compact bet snapshot is invalid: orderId={}, itemId={}", item.getOrderId(), item.getId(), parseException);
            throw exception(BET_CONTENT_INVALID);
        }
    }

    private String settledCompactSnapshotJson(BetItemDO item, List<CompactBet> bets) {
        JSONObject snapshot = JSONUtil.parseObj(item.getSnapshotJson());
        List<Map<String, Object>> values = bets.stream().map(bet -> map(
                "play", bet.play(), "selection", bet.selection(), "amount", bet.amount(), "odds", bet.odds(),
                "won", bet.won(), "payout", money(bet.payout()))).toList();
        snapshot.set("items", values);
        return snapshot.toString();
    }

    private List<BetItemDO> expandCompactSnapshotItems(List<BetItemDO> storedItems) {
        List<BetItemDO> result = new ArrayList<>();
        for (BetItemDO stored : storedItems) {
            if (!isCompactSnapshot(stored)) {
                result.add(stored);
                continue;
            }
            List<CompactBet> bets = readCompactSnapshot(stored);
            for (int index = 0; index < bets.size(); index++) {
                CompactBet bet = bets.get(index);
                BetItemDO item = new BetItemDO();
                item.setId(stored.getId() + ":" + index);
                item.setOrderId(stored.getOrderId());
                item.setUserId(stored.getUserId());
                item.setPlay(bet.play());
                item.setSelection(bet.selection());
                item.setAmount(bet.amount());
                item.setOdds(bet.odds());
                item.setWon(bet.won());
                item.setPayout(money(bet.payout()));
                result.add(item);
            }
        }
        return result;
    }

    private Map<String, List<BetItemDO>> itemsByOrderWithExpandedSnapshots(List<BetItemDO> items) {
        return items.stream().collect(Collectors.groupingBy(BetItemDO::getOrderId,
                Collectors.collectingAndThen(Collectors.toList(), this::expandCompactSnapshotItems)));
    }

    private void insertBetItems(List<BetItemDO> items) {
        batchInsertService.insertBetItems(TenantContextHolder.getRequiredTenantId(), items);
    }

    private void logLargeBetTiming(int itemCount, boolean realMarketOrder, long placementStartedAt,
                                   long parseElapsedMs, long itemBuildElapsedMs, long itemInsertElapsedMs,
                                   long postInsertStartedAt) {
        if (itemCount < LARGE_BET_LOG_ITEM_THRESHOLD) return;
        long serviceElapsedMs = elapsedMillis(placementStartedAt);
        LOGGER.info("Lucky5 large bet prepared: itemCount={}, realMarket={}, parseMs={}, itemBuildMs={}, "
                        + "itemInsertMs={}, postInsertMs={}, serviceMs={}",
                itemCount, realMarketOrder, parseElapsedMs, itemBuildElapsedMs, itemInsertElapsedMs,
                elapsedMillis(postInsertStartedAt), serviceElapsedMs);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                LOGGER.info("Lucky5 large bet transaction completed: itemCount={}, committed={}, totalMs={}",
                        itemCount, status == STATUS_COMMITTED, elapsedMillis(placementStartedAt));
            }
        });
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000L;
    }

    private int allocatePeriodSequence(Long userId, String period) {
        IssueDO lockedIssue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, userId).eq(IssueDO::getPeriod, period)
                        .last("FOR UPDATE")));
        if (lockedIssue == null || !"OPEN".equals(lockedIssue.getStatus())
                || issueFreshnessPolicy.isStale(lockedIssue) || issueFreshnessPolicy.isBettingClosed(lockedIssue)) {
            throw exception(ISSUE_NOT_OPEN);
        }
        List<Object> maxSequences = DataPermissionUtils.executeIgnore(() -> orderMapper.selectObjs(
                new QueryWrapper<OrderDO>().select("COALESCE(MAX(period_sequence), 0)")
                        .eq("user_id", userId).eq("period", period)));
        int maxPersistedSequence = maxSequences.isEmpty() ? 0
                : decimalValue(maxSequences.get(0)).intValue();
        int periodSequence = Math.max(value(lockedIssue.getOrderSequence(), 0), maxPersistedSequence) + 1;
        int issueUpdated = issueMapper.update(null, new LambdaUpdateWrapper<IssueDO>()
                .eq(IssueDO::getId, lockedIssue.getId()).eq(IssueDO::getUserId, userId)
                .eq(IssueDO::getStatus, "OPEN")
                .set(IssueDO::getOrderSequence, periodSequence));
        if (issueUpdated != 1) throw exception(BET_STATE_CHANGED);
        return periodSequence;
    }

    @Override
    public List<Map<String, Object>> getChimaRecords() {
        List<MemberDO> members = memberMapper.selectList(new LambdaQueryWrapper<MemberDO>()
                .orderByAsc(MemberDO::getId));
        List<OrderDO> orders = orderMapper.selectList(new LambdaQueryWrapper<OrderDO>()
                .orderByDesc(OrderDO::getCreateTime).last("LIMIT 1000"));
        SystemStateDO state = first(systemStateMapper.selectList(null));
        LotteryConfigDO config = requireConfig();
        return calculatePeriodChima(orders, members, state, bool(config.getBossMode()));
    }

    @Override
    public Map<String, Object> cancelOrder(String id) {
        return new TransactionTemplate(transactionManager).execute(status ->
                cancelResultMap(cancelOrderInternal(id, null, loginName(), false)));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> reviewMarketOrder(String id, LotteryReqVO.MarketReview reqVO) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        OrderDO order = orderMapper.selectOne(new LambdaQueryWrapper<OrderDO>()
                .eq(OrderDO::getId, id).eq(OrderDO::getUserId, userId).last("LIMIT 1"));
        if (order == null) throw exception(ORDER_NOT_FOUND);
        if (!"未开奖".equals(order.getStatus()) || !"MANUAL_REVIEW".equals(order.getMarketStatus())) {
            throw exception(BET_STATE_CHANGED);
        }
        String reason = StrUtil.trim(reqVO.getReason());
        LotteryMarketOrderStateService.ManualReviewResult result;
        if ("ACCEPTED".equals(reqVO.getDecision())) {
            String externalOrderId = StrUtil.trim(reqVO.getExternalOrderId());
            if (StrUtil.isBlank(externalOrderId)) throw exception(BET_CONTENT_INVALID);
            result = marketOrderStateService.confirmManualReviewAccepted(userId, id, externalOrderId);
            logAs(userId, loginName(), order.getMemberName(),
                    "人工核对盘口订单已受理，订单 " + id + "，依据：" + reason);
        } else {
            result = marketOrderStateService.confirmManualReviewNotAccepted(userId, id, loginName(), reason);
            logAs(userId, loginName(), order.getMemberName(),
                    "人工核对盘口订单未受理，玩家本地订单不变，订单 " + id + "，依据：" + reason);
        }
        return map("id", id, "decision", reqVO.getDecision(), "status", result.marketStatus(),
                "routeCount", result.routeCount(), "amount", result.amount());
    }

    private CancelResult cancelOrderInternal(String id, String expectedMemberId, String actor,
                                             boolean requireCancelEnabled) {
        OrderDO order = orderMapper.selectById(id);
        if (order == null || expectedMemberId != null && !expectedMemberId.equals(order.getMemberId())) {
            throw exception(ORDER_NOT_FOUND);
        }
        if (!"未开奖".equals(order.getStatus())) throw exception(ORDER_CAN_NOT_CANCEL);
        MemberDO member = requireMember(order.getMemberId());
        if (requireCancelEnabled && !enabled("openCancel", member.getUserId())) throw exception(ORDER_CAN_NOT_CANCEL);
        IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, order.getUserId())
                        .eq(IssueDO::getPeriod, order.getPeriod()).last("LIMIT 1")));
        if (!isCancellationWindowOpen(order, issue) || hasDrawResult(order.getUserId(), order.getPeriod())) {
            throw exception(ORDER_CAN_NOT_CANCEL);
        }
        boolean realMarketDelivery = Set.of("MARKET_ADAPTER", "MIXED_MARKET").contains(order.getDeliveryMode());
        // Player funds are authoritative locally. An external request or its result never delays a legal refund.
        // Only PENDING is known never to have reached the market. RETRY and FAILED can follow a
        // transport timeout, so retain the cancel intent instead of falsely marking those bets cancelled.
        boolean externalMayHaveBet = realMarketDelivery && !Set.of("PENDING", "NOT_REQUIRED",
                "LOCAL_ONLY", "CANCELLED").contains(value(order.getMarketStatus(), ""));
        order.setStatus("已退码");
        order.setCancelledAt(LocalDateTime.now());
        if (realMarketDelivery) order.setMarketStatus(externalMayHaveBet ? "CANCEL_REQUESTED" : "CANCELLED");
        int orderVersion = value(order.getVersion(), 0);
        order.setVersion(orderVersion + 1);
        int cancelled = orderMapper.update(order, new LambdaUpdateWrapper<OrderDO>().eq(OrderDO::getId, id)
                .eq(OrderDO::getUserId, order.getUserId()).eq(OrderDO::getStatus, "未开奖")
                .eq(OrderDO::getVersion, orderVersion));
        if (cancelled != 1) throw exception(ORDER_CAN_NOT_CANCEL);
        int memberVersion = value(member.getVersion(), 0);
        BigDecimal balanceBefore = money(member.getBalance());
        member.setBalance(money(balanceBefore.add(order.getAmount())));
        member.setTotalBet(money(value(member.getTotalBet(), ZERO).subtract(order.getAmount()).max(ZERO)));
        member.setVersion(memberVersion + 1);
        int refunded = memberMapper.update(member, new LambdaUpdateWrapper<MemberDO>()
                .eq(MemberDO::getId, member.getId()).eq(MemberDO::getUserId, member.getUserId())
                .eq(MemberDO::getVersion, memberVersion));
        if (refunded != 1) throw exception(BET_STATE_CHANGED);
        balanceLedgerService.recordAppliedChange(member, balanceBefore, member.getBalance(),
                LotteryBalanceLedgerService.BET_REFUND, order.getId(), actor, "退码订单 " + order.getId());
        LotteryCancelNoticePublisher.publish(messageMapper, robotReplyTemplate, order, member, member.getBalance());
        if (realMarketDelivery) {
            if (externalMayHaveBet) {
                eventPublisher.publishEvent(new LotteryMarketOrderDispatchEvent(
                        TenantContextHolder.getRequiredTenantId(), order.getUserId(), order.getId(),
                        LotteryMarketOrderDispatchEvent.Action.CANCEL));
            } else {
                marketRouteItemMapper.update(null, new LambdaUpdateWrapper<MarketRouteItemDO>()
                        .eq(MarketRouteItemDO::getUserId, order.getUserId())
                        .eq(MarketRouteItemDO::getOrderId, order.getId())
                        .in(MarketRouteItemDO::getStatus, "PENDING", "RETRY")
                        .set(MarketRouteItemDO::getStatus, "CANCELLED")
                        .set(MarketRouteItemDO::getCancelledAt, LocalDateTime.now()));
            }
        }
        logAs(member.getUserId(), actor, member.getName(), "退码订单 " + id);
        return new CancelResult(id, "已退码", money(order.getAmount()));
    }

    private boolean hasDrawResult(Long userId, String period) {
        IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, userId)
                        .eq(IssueDO::getPeriod, period).last("LIMIT 1")));
        return issue != null && Set.of("DRAWN", "SETTLING", "SETTLED").contains(issue.getStatus());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> settlePeriod(String period, LotteryReqVO.Settle reqVO) {
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        Map<String, Object> result = settlePeriodInternal(userId, period, reqVO, loginName());
        eventPublisher.publishEvent(new LotteryIssueSettledEvent(
                TenantContextHolder.getRequiredTenantId(), userId, period));
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> settlePeriodForUser(Long userId, String period, String result, String actor) {
        if (!lockActiveOwnerConfiguration(userId)) throw exception(ROOM_CLOSED);
        LotteryReqVO.Settle reqVO = new LotteryReqVO.Settle();
        reqVO.setResult(result);
        reqVO.setReason("首次有效开奖号自动结算");
        Map<String, Object> settled = settlePeriodInternal(userId, period, reqVO, actor);
        eventPublisher.publishEvent(new LotteryIssueSettledEvent(
                TenantContextHolder.getRequiredTenantId(), userId, period));
        return settled;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void publishVerifiedDrawForUser(Long userId, String period, String result) {
        if (!lockActiveOwnerConfiguration(userId)) return;
        String normalizedResult = normalizeFiveDigitDraw(result);
        if (LotteryDrawVerificationService.ZERO_RESULT.equals(normalizedResult)) {
            throw exception(DRAW_RESULT_ABNORMAL);
        }
        LotteryBettingService.DrawResult draw = bettingService.deriveDraw(normalizedResult);
        DrawDO record = DataPermissionUtils.executeIgnore(() -> drawMapper.selectOne(
                new LambdaQueryWrapper<DrawDO>().eq(DrawDO::getUserId, userId)
                        .eq(DrawDO::getPeriod, period).last("LIMIT 1")));
        if (record != null && !Objects.equals(record.getResult(), draw.result())) {
            throw exception(PERIOD_ALREADY_SETTLED);
        }
        IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, userId)
                        .eq(IssueDO::getPeriod, period).last("LIMIT 1")));
        boolean unopenedHistory = issue != null && issue.getOpenedAt() == null
                && value(issue.getDrawConfirmations(), 0) >= 1
                && Objects.equals(issue.getResult(), normalizedResult)
                && ("DRAWN".equals(issue.getStatus())
                        || ("SETTLED".equals(issue.getStatus())
                                && (record == null || !"已结算".equals(record.getStatus()))));
        boolean historicalWithoutOrders = unopenedHistory && Objects.equals(0L, DataPermissionUtils.executeIgnore(() ->
                orderMapper.selectCount(new LambdaQueryWrapper<OrderDO>().eq(OrderDO::getUserId, userId)
                        .eq(OrderDO::getPeriod, period))));
        if (historicalWithoutOrders && "DRAWN".equals(issue.getStatus())) {
            LocalDateTime settledAt = LocalDateTime.now();
            int updated = DataPermissionUtils.executeIgnore(() -> issueMapper.update(null,
                    new LambdaUpdateWrapper<IssueDO>().eq(IssueDO::getId, issue.getId())
                            .eq(IssueDO::getUserId, userId).eq(IssueDO::getStatus, "DRAWN")
                            .isNull(IssueDO::getOpenedAt).eq(IssueDO::getResult, normalizedResult)
                            .ge(IssueDO::getDrawConfirmations, 1)
                            .set(IssueDO::getStatus, "SETTLED").set(IssueDO::getSettledAt, settledAt)
                            .set(IssueDO::getError, "")));
            historicalWithoutOrders = updated == 1;
            if (historicalWithoutOrders) {
                transitionIssue(issue, "SETTLED", "无订单历史开奖自动完成");
                issue.setSettledAt(settledAt);
            }
        }
        // A previously settled issue is authoritative even if its draw row was inserted or left
        // pending by an older release. Do not reopen the result merely because this is an opened period.
        boolean settledIssue = issue != null && "SETTLED".equals(issue.getStatus())
                && issue.getSettledAt() != null && value(issue.getDrawConfirmations(), 0) >= 1
                && Objects.equals(issue.getResult(), normalizedResult);
        boolean settledDraw = historicalWithoutOrders || settledIssue;
        if (record == null) {
            record = new DrawDO();
            record.setUserId(userId);
            record.setPeriod(period);
            record.setResult(draw.result());
            record.setBigSmall(draw.bigSmall());
            record.setOddEven(draw.oddEven());
            record.setDragonTiger(draw.dragonTiger());
            record.setDrawTime(issue == null ? null : issue.getDrawTime());
            record.setStatus(settledDraw ? "已结算" : "待结算");
            if (settledDraw) record.setSettledAt(issue.getSettledAt());
            drawMapper.insert(record);
            return;
        }
        boolean updateRecord = false;
        if (record.getDrawTime() == null && issue != null && issue.getDrawTime() != null) {
            record.setDrawTime(issue.getDrawTime());
            updateRecord = true;
        }
        if (settledDraw && (!"已结算".equals(record.getStatus()) || record.getSettledAt() == null)) {
            record.setStatus("已结算");
            record.setSettledAt(issue.getSettledAt() == null ? LocalDateTime.now() : issue.getSettledAt());
            updateRecord = true;
        }
        if (updateRecord) {
            drawMapper.updateById(record);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void repairRecentSettledDrawMessagesForUser(Long userId) {
        List<IssueDO> issues = DataPermissionUtils.executeIgnore(() -> issueMapper.selectList(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, userId)
                        .eq(IssueDO::getStatus, "SETTLED").isNotNull(IssueDO::getOpenedAt)
                        .orderByDesc(IssueDO::getPeriod).last("LIMIT 10")));
        if (issues.isEmpty()) return;
        List<String> periods = issues.stream().map(IssueDO::getPeriod).toList();
        List<DrawDO> draws = DataPermissionUtils.executeIgnore(() -> drawMapper.selectList(
                new LambdaQueryWrapper<DrawDO>().eq(DrawDO::getUserId, userId)
                        .in(DrawDO::getPeriod, periods).isNotNull(DrawDO::getSettledAt)));
        for (DrawDO draw : draws) {
            publishDrawResultMessage(userId, draw);
        }
    }

    private Map<String, Object> settlePeriodInternal(Long userId, String period, LotteryReqVO.Settle reqVO, String actor) {
        long settlementStartedAt = System.nanoTime();
        if (reqVO == null || StrUtil.isBlank(reqVO.getResult())) throw exception(BET_CONTENT_INVALID);
        String normalizedResult = normalizeFiveDigitDraw(reqVO.getResult());
        if (LotteryDrawVerificationService.ZERO_RESULT.equals(normalizedResult)) throw exception(DRAW_RESULT_ABNORMAL);
        String reason = StrUtil.trim(reqVO.getReason());
        if (!"system".equals(actor) && StrUtil.isBlank(reason)) throw exception(DRAW_REASON_REQUIRED);
        boolean autoRebate = enabled("autoDiscount", userId);
        if (autoRebate) lockOwnerFinance(userId);
        if ("system".equals(actor)) {
            IssueDO verified = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(new LambdaQueryWrapper<IssueDO>()
                    .eq(IssueDO::getUserId, userId).eq(IssueDO::getPeriod, period).last("LIMIT 1")));
            if (verified == null || !"SETTLING".equals(verified.getStatus())
                    || value(verified.getDrawConfirmations(), 0) < 1
                    || !Objects.equals(verified.getResult(), normalizedResult)) {
                throw exception(DRAW_RESULT_NOT_VERIFIED);
            }
        }
        LotteryBettingService.DrawResult draw = bettingService.deriveDraw(normalizedResult);
        DrawDO oldDraw = DataPermissionUtils.executeIgnore(() -> drawMapper.selectOne(new LambdaQueryWrapper<DrawDO>()
                .eq(DrawDO::getUserId, userId).eq(DrawDO::getPeriod, period)));
        if (oldDraw != null && !Objects.equals(oldDraw.getResult(), draw.result())) throw exception(PERIOD_ALREADY_SETTLED);
        List<OrderDO> orders = DataPermissionUtils.executeIgnore(() -> orderMapper.selectList(new LambdaQueryWrapper<OrderDO>()
                .eq(OrderDO::getUserId, userId).eq(OrderDO::getPeriod, period).eq(OrderDO::getStatus, "未开奖")
                .orderByAsc(OrderDO::getCreateTime)));
        if (oldDraw != null && orders.isEmpty()) {
            if (!"已结算".equals(oldDraw.getStatus()) || oldDraw.getSettledAt() == null) {
                oldDraw.setStatus("已结算");
                oldDraw.setSettledAt(LocalDateTime.now());
                drawMapper.updateById(oldDraw);
            }
            IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                    new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, userId)
                            .eq(IssueDO::getPeriod, period).last("LIMIT 1")));
            if ("system".equals(actor)) {
                if (issue != null && !"SETTLED".equals(issue.getStatus())) {
                    transitionIssue(issue, "SETTLED", "自动结算幂等确认",
                            map("reason", reason, "result", normalizedResult));
                    issue.setResult(normalizedResult);
                    issue.setDrawConfirmations(Math.max(1, value(issue.getDrawConfirmations(), 0)));
                    issue.setSettledAt(LocalDateTime.now());
                    issueMapper.updateById(issue);
                }
            }
            if (shouldPublishSettlementArtifacts(actor, false, issue == null ? null : issue.getOpenedAt())) {
                publishPayoutSummaryIfMissing(userId, period, List.of(), ZERO);
            }
            publishDrawResultMessage(userId, oldDraw);
            return map("period", period, "result", oldDraw.getResult(), "bigSmall", oldDraw.getBigSmall(),
                    "oddEven", oldDraw.getOddEven(), "dragonTiger", oldDraw.getDragonTiger(), "orders", 0,
                    "totalBet", ZERO, "totalPayout", ZERO, "alreadySettled", true);
        }
        LotterySettlementTotals settlementTotals = new LotterySettlementTotals();
        List<Map<String, Object>> details = new ArrayList<>();
        Map<String, List<String>> winningLines = new LinkedHashMap<>();
        Map<String, BigDecimal> winningPayouts = new HashMap<>();
        Map<String, String> winningMemberIds = new HashMap<>();
        List<String> orderIds = orders.stream().map(OrderDO::getId).toList();
        List<BetItemDO> allItems = orderIds.isEmpty() ? List.of() : DataPermissionUtils.executeIgnore(() ->
                betItemMapper.selectList(new LambdaQueryWrapper<BetItemDO>().eq(BetItemDO::getUserId, userId)
                        .in(BetItemDO::getOrderId, orderIds).orderByAsc(BetItemDO::getId)));
        Map<String, List<BetItemDO>> itemsByOrder = allItems.stream()
                .collect(Collectors.groupingBy(BetItemDO::getOrderId, LinkedHashMap::new, Collectors.toList()));
        Map<String, MemberDO> membersById = orders.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(() ->
                memberMapper.selectIncludingDeletedForUpdate(TenantContextHolder.getRequiredTenantId(), userId,
                        orders.stream().map(OrderDO::getMemberId).distinct().toList()))
                .stream().collect(Collectors.toMap(MemberDO::getId, Function.identity(), (first, ignored) -> first,
                        LinkedHashMap::new));
        List<BetItemDO> settledItems = new ArrayList<>(allItems.size());
        Map<String, List<SettlementOrderPlan>> settlementPlansByMember = new LinkedHashMap<>();
        for (OrderDO order : orders) {
            List<BetItemDO> items = itemsByOrder.getOrDefault(order.getId(), List.of());
            BigDecimal payout = ZERO;
            for (BetItemDO item : items) {
                if (isCompactSnapshot(item)) {
                    List<CompactBet> settledBets = new ArrayList<>();
                    for (CompactBet compact : readCompactSnapshot(item)) {
                        LotteryBettingService.ParsedBet parsed = new LotteryBettingService.ParsedBet(compact.play(),
                                compact.selection(), compact.amount(), compact.odds());
                        boolean won = bettingService.isWinning(parsed, draw);
                        BigDecimal itemPayout = won ? money(compact.amount().multiply(compact.odds())) : ZERO;
                        settledBets.add(new CompactBet(compact.play(), compact.selection(), compact.amount(), compact.odds(),
                                won, itemPayout));
                        payout = payout.add(itemPayout);
                        if (won) {
                            winningLines.computeIfAbsent(order.getMemberName(), ignored -> new ArrayList<>())
                                    .add(robotReplyTemplate.settlementWinningLine(compact.play(), compact.selection(), draw.digits(),
                                            compact.amount(), itemPayout));
                            winningPayouts.merge(order.getMemberName(), itemPayout, BigDecimal::add);
                            winningMemberIds.put(order.getMemberName(), order.getMemberId());
                        }
                    }
                    item.setWon(settledBets.stream().anyMatch(bet -> Boolean.TRUE.equals(bet.won())));
                    item.setPayout(money(settledBets.stream().map(CompactBet::payout).reduce(ZERO, BigDecimal::add)));
                    item.setSnapshotJson(settledCompactSnapshotJson(item, settledBets));
                    settledItems.add(item);
                    continue;
                }
                LotteryBettingService.ParsedBet parsed = new LotteryBettingService.ParsedBet(item.getPlay(), item.getSelection(),
                        item.getAmount(), item.getOdds());
                boolean won = bettingService.isWinning(parsed, draw);
                item.setWon(won);
                item.setPayout(won ? money(item.getAmount().multiply(item.getOdds())) : ZERO);
                payout = payout.add(item.getPayout());
                settledItems.add(item);
                if (won) {
                    winningLines.computeIfAbsent(order.getMemberName(), ignored -> new ArrayList<>())
                            .add(robotReplyTemplate.settlementWinningLine(item.getPlay(), item.getSelection(), draw.digits(),
                                    item.getAmount(), item.getPayout()));
                    winningPayouts.merge(order.getMemberName(), item.getPayout(), BigDecimal::add);
                    winningMemberIds.put(order.getMemberName(), order.getMemberId());
                }
            }
            payout = money(payout);
            int orderVersion = value(order.getVersion(), 0);
            order.setWin(payout);
            order.setStatus(payout.signum() > 0 ? "已中奖" : "未中奖");
            order.setSettledAt(LocalDateTime.now());
            order.setVersion(orderVersion + 1);
            settlementPlansByMember.computeIfAbsent(order.getMemberId(), ignored -> new ArrayList<>())
                    .add(new SettlementOrderPlan(order, items, payout));
            boolean autoProxyOrder = isAutoProxyOrder(order);
            settlementTotals.add(order.getAmount(), payout, autoProxyOrder);
            if (!autoProxyOrder) {
                details.add(map("orderId", order.getId(), "member", order.getMemberName(), "amount", money(order.getAmount()),
                        "payout", payout, "status", order.getStatus()));
            }
        }
        batchInsertService.updateSettledBetItems(TenantContextHolder.getRequiredTenantId(), settledItems);
        Map<String, BigDecimal> balancesBeforePayout = new HashMap<>();
        for (SettlementOrderPlan plan : settlementPlansByMember.values().stream().flatMap(List::stream).toList()) {
            OrderDO order = plan.order();
            int settled = orderMapper.update(order, new LambdaUpdateWrapper<OrderDO>().eq(OrderDO::getId, order.getId())
                    .eq(OrderDO::getUserId, userId).eq(OrderDO::getStatus, "未开奖")
                    .eq(OrderDO::getVersion, value(order.getVersion(), 1) - 1));
            if (settled != 1) throw exception(BET_STATE_CHANGED);
            // Boss-mode orders never create route rows. Avoid one empty route lookup for every such order.
            if (requiresRouteSettlement(order)) {
                marketRoutingService.settle(userId, order.getId(), plan.items());
            }
        }
        for (Map.Entry<String, List<SettlementOrderPlan>> entry : settlementPlansByMember.entrySet()) {
            MemberDO member = membersById.get(entry.getKey());
            if (member == null) throw exception(MEMBER_NOT_FOUND);
            List<SettlementOrderPlan> memberPlans = entry.getValue();
            BigDecimal memberPayout = money(memberPlans.stream().map(SettlementOrderPlan::payout)
                    .reduce(ZERO, BigDecimal::add));
            // Clearing starts a new flow window without discarding a legitimate pending order. An older order
            // still pays into the current balance, but its result must not re-populate the cleared counters.
            List<SettlementOrderPlan> currentFlowPlans = memberPlans.stream()
                    .filter(plan -> countsTowardCurrentFlow(member, plan.order())).toList();
            BigDecimal currentFlowPayout = money(currentFlowPlans.stream().map(SettlementOrderPlan::payout)
                    .reduce(ZERO, BigDecimal::add));
            BigDecimal currentFlowBet = money(currentFlowPlans.stream().map(plan -> plan.order().getAmount())
                    .reduce(ZERO, BigDecimal::add));
            int memberVersion = value(member.getVersion(), 0);
            BigDecimal balanceBefore = money(member.getBalance());
            balancesBeforePayout.put(member.getId(), balanceBefore);
            member.setBalance(money(balanceBefore.add(memberPayout)));
            member.setProfitLoss(money(value(member.getProfitLoss(), ZERO)
                    .add(currentFlowPayout.subtract(currentFlowBet))));
            member.setVersion(memberVersion + 1);
            int memberUpdated = DataPermissionUtils.executeIgnore(() -> memberMapper.updateSettlementIncludingDeleted(
                    TenantContextHolder.getRequiredTenantId(), userId, member.getId(), memberVersion,
                    memberVersion + 1, member.getBalance(), member.getProfitLoss()));
            if (memberUpdated != 1) throw exception(BET_STATE_CHANGED);
            BigDecimal ledgerBalance = balanceBefore;
            for (SettlementOrderPlan plan : memberPlans) {
                if (plan.payout().signum() <= 0) continue;
                BigDecimal nextLedgerBalance = money(ledgerBalance.add(plan.payout()));
                balanceLedgerService.recordAppliedChange(member, ledgerBalance, nextLedgerBalance,
                        LotteryBalanceLedgerService.PAYOUT, plan.order().getId(), actor,
                        "期号 " + period + " 派奖");
                ledgerBalance = nextLedgerBalance;
            }
        }
        orders.stream().collect(Collectors.groupingBy(OrderDO::getStatus)).forEach((status, statusOrders) ->
                messageMapper.update(null, new LambdaUpdateWrapper<MessageDO>().eq(MessageDO::getUserId, userId)
                        .in(MessageDO::getOrderId, statusOrders.stream().map(OrderDO::getId).toList())
                        .set(MessageDO::getStatus, status)));
        LOGGER.info("Lucky5 period settlement applied: period={}, orders={}, members={}, storedItems={}, elapsedMs={}",
                period, orders.size(), settlementPlansByMember.size(), allItems.size(), elapsedMillis(settlementStartedAt));
        IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(new LambdaQueryWrapper<IssueDO>()
                .eq(IssueDO::getUserId, userId).eq(IssueDO::getPeriod, period)));
        DrawDO record = oldDraw;
        if (record == null) {
            record = new DrawDO();
            record.setUserId(userId);
            record.setPeriod(period);
            record.setResult(draw.result());
            record.setBigSmall(draw.bigSmall());
            record.setOddEven(draw.oddEven());
            record.setDragonTiger(draw.dragonTiger());
            record.setDrawTime(issue == null ? null : issue.getDrawTime());
            record.setStatus("已结算");
            record.setSettledAt(LocalDateTime.now());
            drawMapper.insert(record);
        } else {
            if (record.getDrawTime() == null && issue != null && issue.getDrawTime() != null) {
                record.setDrawTime(issue.getDrawTime());
            }
            record.setStatus("已结算");
            record.setSettledAt(LocalDateTime.now());
            drawMapper.updateById(record);
        }
        if (issue == null) {
            issue = new IssueDO();
            issue.setUserId(userId);
            issue.setPeriod(period);
            issue.setStatus("NEW");
            issue.setRemainingSeconds(0);
            issue.setNextPeriod("");
            issue.setResult(normalizedResult);
            issue.setSource("system".equals(actor) ? "系统开奖" : "手动");
            issue.setError("");
            issue.setOrderSequence(0);
            issueMapper.insert(issue);
        }
        if (!"SETTLED".equals(issue.getStatus())) {
            transitionIssue(issue, "SETTLED", "system".equals(actor) ? "自动结算" : "手动结算",
                    map("reason", StrUtil.blankToDefault(reason, "首次有效开奖号"), "result", normalizedResult));
            issue.setResult(normalizedResult);
            issue.setDrawConfirmations("system".equals(actor) ? Math.max(1, value(issue.getDrawConfirmations(), 0)) : 0);
            issue.setSettledAt(LocalDateTime.now());
            issueMapper.updateById(issue);
        }
        List<String> groupSettlementReplies = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : winningLines.entrySet()) {
            // These member objects were already owner-scoped, locked and updated in the same transaction.
            MemberDO member = membersById.get(winningMemberIds.get(entry.getKey()));
            if (member == null) throw exception(MEMBER_NOT_FOUND);
            BigDecimal payout = money(winningPayouts.get(entry.getKey()));
            BigDecimal afterBalance = money(member.getBalance());
            String settlementReply = robotReplyTemplate.settlement(entry.getKey(), entry.getValue(), payout,
                    balancesBeforePayout.get(member.getId()), afterBalance);
            groupSettlementReplies.add(settlementReply);
            MessageDO message = new MessageDO();
            message.setChannel(CHANNEL_WEB_PRIVATE);
            message.setMemberId(member.getId());
            message.setMember(entry.getKey());
            message.setPeriod(period);
            message.setContent("");
            message.setStatus("已结算");
            message.setCommandType(COMMAND_SETTLEMENT);
            message.setMessageType(isAutoProxy(member) ? TYPE_AUTO_PROXY : TYPE_PLAYER);
            message.setReply(roomDisplayText(settlementReply));
            message.setProcessedAt(LocalDateTime.now());
            message.setUserId(userId);
            messageMapper.insert(message);
        }
        if (shouldPublishSettlementArtifacts(actor, !orders.isEmpty(), issue.getOpenedAt())) {
            publishPayoutSummaryIfMissing(userId, period, groupSettlementReplies,
                    money(settlementTotals.roomPayout()));
            logAs(userId, actor, "-", "结算期号 " + period + "，真实订单 " + details.size() + " 笔，投额 "
                    + money(settlementTotals.realBet()) + "，派彩 " + money(settlementTotals.realPayout()) + "，原因 "
                    + StrUtil.blankToDefault(reason, "首次有效开奖号"));
        }
        publishDrawResultMessage(userId, record);
        Map<String, Object> result = map("period", period, "result", record.getResult(), "bigSmall", record.getBigSmall(),
                "oddEven", record.getOddEven(), "dragonTiger", record.getDragonTiger(), "orders", details.size(),
                "totalBet", money(settlementTotals.realBet()), "totalPayout", money(settlementTotals.realPayout()), "details", details,
                "alreadySettled", false);
        if (autoRebate) result.put("rebate", applyRebatesInternal(userId, actor));
        return result;
    }

    static boolean requiresRouteSettlement(OrderDO order) {
        return !"LOCAL_ONLY".equals(order.getDeliveryMode());
    }

    @Override
    public Map<String, Object> getIssueStatus() {
        IssueDO current = issueMapper.selectOne(new LambdaQueryWrapper<IssueDO>()
                .orderByDesc(IssueDO::getPeriod).last("LIMIT 1"));
        List<IssueTransitionDO> transitions = issueTransitionMapper.selectList(new LambdaQueryWrapper<IssueTransitionDO>()
                .orderByDesc(IssueTransitionDO::getCreateTime).last("LIMIT 20"));
        return map("current", current == null ? null : issueMap(current),
                "transitions", transitions.stream().map(this::issueTransitionMap).toList());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void setIssueStatus(String period, String status) {
        IssueDO issue = issueMapper.selectOne(new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getPeriod, period));
        if (issue == null) {
            issue = new IssueDO();
            issue.setPeriod(period);
            issue.setStatus("PENDING");
            issue.setRemainingSeconds(0);
            issue.setNextPeriod("");
            issue.setResult("");
            issue.setSource("手动");
            issue.setError("");
            issue.setOrderSequence(0);
            issueMapper.insert(issue);
        }
        String target = "open".equalsIgnoreCase(status) ? "OPEN" : "CLOSED";
        transitionIssue(issue, target, "后台手动");
        if ("OPEN".equals(target)) issue.setOpenedAt(LocalDateTime.now()); else issue.setClosedAt(LocalDateTime.now());
        issueMapper.updateById(issue);
        log("-", ("OPEN".equals(target) ? "开盘 " : "封盘 ") + period);
        if ("OPEN".equals(target)) {
            publishIssueOpened(issue.getUserId(), period);
        } else {
            periodSummaryService.publish(issue.getUserId(), period);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int settlePendingIssues() {
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        List<IssueDO> issues = DataPermissionUtils.executeIgnore(() -> issueMapper.selectList(new LambdaQueryWrapper<IssueDO>()
                .eq(IssueDO::getUserId, userId).in(IssueDO::getStatus, "DRAWN", "SETTLING")
                .isNotNull(IssueDO::getResult).ne(IssueDO::getResult, "")
                .ne(IssueDO::getResult, LotteryDrawVerificationService.ZERO_RESULT)
                .ge(IssueDO::getDrawConfirmations, 1)
                .orderByAsc(IssueDO::getPeriod).last("LIMIT 10")));
        int count = 0;
        for (IssueDO issue : issues) {
            settlePeriodInternal(userId, issue.getPeriod(), settleRequest(issue.getResult()), loginName());
            count++;
        }
        return count;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void handleMarketIssueOpened(Long userId, String period) {
        publishIssueOpened(userId, period);
    }

    @Override
    public PageResult<Map<String, Object>> getMessages(LotteryReqVO.MessagePage reqVO) {
        String period = StrUtil.emptyToNull(StrUtil.trim(reqVO.getPeriod()));
        String content = StrUtil.emptyToNull(StrUtil.trim(reqVO.getContent()));
        String nickname = StrUtil.emptyToNull(StrUtil.trim(reqVO.getNickname()));
        boolean nicknameCanMatchRobot = StrUtil.isNotBlank(nickname)
                && StrUtil.containsIgnoreCase("机器人", nickname);
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        long total = messageMapper.countDisplayRows(tenantId, userId, period, content, nickname,
                nicknameCanMatchRobot);
        if (total == 0) return new PageResult<>(List.of(), 0L);
        long offset = (long) (reqVO.getPageNo() - 1) * reqVO.getPageSize();
        List<MessageMapper.MessagePageEntry> entries = messageMapper.selectDisplayPage(tenantId, userId, period,
                content, nickname, nicknameCanMatchRobot, offset, reqVO.getPageSize());
        if (entries.isEmpty()) return new PageResult<>(List.of(), total);
        List<Long> ids = entries.stream().map(MessageMapper.MessagePageEntry::getMessageId).distinct().toList();
        Map<Long, MessageDO> messages = messageMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(MessageDO::getId, Function.identity()));
        List<Map<String, Object>> pageRows = new ArrayList<>(entries.size());
        for (MessageMapper.MessagePageEntry entry : entries) {
            MessageDO message = messages.get(entry.getMessageId());
            if (message == null) continue;
            List<Map<String, Object>> displayRows = messageDisplayRows(message);
            String rowId = (entry.getKind() == 0 ? "robot-" : "member-") + entry.getMessageId();
            displayRows.stream().filter(row -> Objects.equals(row.get("id"), rowId)).findFirst()
                    .ifPresent(pageRows::add);
        }
        // Encode/backfill only this page's images, preserving saved numbers and official draw times.
        Set<String> pageIds = pageRows.stream().map(row -> String.valueOf(row.get("id"))).collect(Collectors.toSet());
        for (MessageDO message : messages.values()) {
            if (DRAW_RESULT_COMMANDS.contains(value(message.getCommandType(), ""))
                    && pageIds.contains("robot-" + message.getId())) {
                ensureRoomDrawImages(message.getUserId(), List.of(message));
                pageRows.stream().filter(row -> Objects.equals(row.get("id"), "robot-" + message.getId()))
                        .forEach(row -> row.put("drawImage", messageDrawImage(message)));
            }
        }
        return new PageResult<>(pageRows, total);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> processIncomingMessage(LotteryReqVO.IncomingMessage reqVO) {
        return processIncomingMessageInternal(reqVO, loginName());
    }

    private CurrentCancelResult cancelCurrentRoomOrders(MemberDO member, String channel, String actor,
                                                        boolean onlyFollowOrders) {
        // Ignore unopened previews, but never trust the client-supplied period for a cancellation.
        IssueDO current = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, member.getUserId())
                        .isNotNull(IssueDO::getOpenedAt).orderByDesc(IssueDO::getPeriod).last("LIMIT 1")));
        if (current == null || !"OPEN".equals(current.getStatus())) {
            return new CurrentCancelResult(current == null ? null : current.getPeriod(), 0, 0, 0, 0);
        }
        LambdaQueryWrapper<OrderDO> query = new LambdaQueryWrapper<OrderDO>()
                .eq(OrderDO::getUserId, member.getUserId()).eq(OrderDO::getMemberId, member.getId())
                .eq(OrderDO::getPeriod, current.getPeriod()).eq(OrderDO::getStatus, "未开奖");
        if (onlyFollowOrders) {
            query.isNotNull(OrderDO::getFollowId);
        } else {
            query.eq(OrderDO::getSource, CHANNEL_WEB_PRIVATE.equals(channel) ? "私聊" : CHANNEL_WEB_GROUP);
        }
        List<OrderDO> orders = DataPermissionUtils.executeIgnore(() -> orderMapper.selectList(
                query.orderByAsc(OrderDO::getCreateTime).orderByAsc(OrderDO::getId)));
        int cancelled = 0;
        int pending = 0;
        int rejected = 0;
        for (OrderDO order : orders) {
            try {
                CancelResult result = cancelOrderInternal(order.getId(), member.getId(), actor, true);
                if ("已退码".equals(result.status())) cancelled++;
                else if ("退码处理中".equals(result.status())) pending++;
            } catch (ServiceException ex) {
                if (Set.of(ORDER_CAN_NOT_CANCEL.getCode(), ORDER_NOT_FOUND.getCode(),
                        MARKET_ORDER_RECONCILING.getCode(), MARKET_WRITE_DISABLED.getCode()).contains(ex.getCode())) {
                    rejected++;
                } else {
                    throw ex;
                }
            }
        }
        return new CurrentCancelResult(current.getPeriod(), orders.size(), cancelled, pending, rejected);
    }

    private Map<String, Object> processIncomingMessageInternal(LotteryReqVO.IncomingMessage reqVO, String actor) {
        MemberDO member = StrUtil.isNotBlank(reqVO.getMemberId()) ? requireMember(reqVO.getMemberId())
                : findMemberByName(reqVO.getMemberName());
        if (member == null) throw exception(MEMBER_NOT_FOUND);
        String content = reqVO.getContent().trim();
        if (StrUtil.isNotBlank(reqVO.getExternalId())) {
            MessageDO existing = DataPermissionUtils.executeIgnore(() -> messageMapper.selectOne(
                    new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, member.getUserId())
                            .eq(MessageDO::getExternalId, reqVO.getExternalId())));
            if (existing != null) {
                Map<String, Object> duplicate = map("duplicate", true, "messageId", existing.getId(),
                        "orderId", existing.getOrderId(), "status", existing.getStatus(), "reply", existing.getReply(),
                        "commandType", existing.getCommandType());
                if ("DRAW_REQUEST".equals(existing.getCommandType()) && StrUtil.isNotBlank(existing.getDrawImage())) {
                    duplicate.put("period", existing.getPeriod());
                    duplicate.put("drawImage", messageDrawImage(existing));
                }
                return duplicate;
            }
        }
        LotteryRoomMessagePolicy.MessageType messageType = roomMessagePolicy.classify(content);
        if (messageType == LotteryRoomMessagePolicy.MessageType.CHAT) {
            if (roomMessagePolicy.looksLikeBetIntent(content)) {
                if (!roomOperationAvailable(member.getUserId(), reqVO.getChannel())) {
                    return roomClosedReply(member, reqVO);
                }
                Map<String, Object> unavailable = issueUnavailableReply(member, reqVO);
                if (unavailable != null) return unavailable;
            }
            MessageDO message = saveCommandMessage(member, reqVO, "CHAT", "");
            return map("messageId", message.getId(), "reply", "", "commandType", "CHAT");
        }
        if (messageType == LotteryRoomMessagePolicy.MessageType.BALANCE) {
            List<OrderDO> activeOrders = DataPermissionUtils.executeIgnore(() -> orderMapper.selectList(
                    new LambdaQueryWrapper<OrderDO>().eq(OrderDO::getUserId, member.getUserId())
                            .eq(OrderDO::getMemberId, member.getId()).eq(OrderDO::getStatus, "未开奖")
                            .orderByAsc(OrderDO::getCreateTime)));
            List<LotteryRobotReplyTemplate.CurrentOrder> current = activeOrders.stream()
                    .map(order -> new LotteryRobotReplyTemplate.CurrentOrder(order.getPeriod(), order.getContent(),
                            true))
                    .toList();
            String reply = robotReplyTemplate.balance(member.getName(), current, member.getBalance());
            MessageDO message = saveCommandMessage(member, reqVO, "BALANCE", reply);
            return map("messageId", message.getId(), "reply", reply, "commandType", "BALANCE");
        }
        if (messageType == LotteryRoomMessagePolicy.MessageType.PROFIT_LOSS) {
            String reply = robotReplyTemplate.profitLoss(member.getName(), member.getProfitLoss());
            MessageDO message = saveCommandMessage(member, reqVO, "PROFIT_LOSS", reply);
            return map("messageId", message.getId(), "reply", reply, "commandType", "PROFIT_LOSS");
        }
        if (messageType == LotteryRoomMessagePolicy.MessageType.FLOW) {
            String reply = Boolean.FALSE.equals(member.getSearchable())
                    ? robotReplyTemplate.flowUnavailable(member.getName()) : flowReply(member);
            MessageDO message = saveCommandMessage(member, reqVO, "FLOW", reply);
            return map("messageId", message.getId(), "reply", reply, "commandType", "FLOW");
        }
        if (messageType == LotteryRoomMessagePolicy.MessageType.AMOUNT_HISTORY) {
            List<AmountRecordDO> records = DataPermissionUtils.executeIgnore(() -> amountRecordMapper.selectList(
                    new LambdaQueryWrapper<AmountRecordDO>().eq(AmountRecordDO::getUserId, member.getUserId())
                            .eq(AmountRecordDO::getMemberId, member.getId())
                            .in(AmountRecordDO::getType, "上分", "下分")
                            .and(query -> query.isNull(AmountRecordDO::getRecordSource)
                                    .or().ne(AmountRecordDO::getRecordSource, TYPE_AUTO_PROXY))
                            .orderByDesc(AmountRecordDO::getCreateTime)
                            .orderByDesc(AmountRecordDO::getId).last("LIMIT 10")));
            String reply = robotReplyTemplate.amountHistory(member.getName(), records);
            MessageDO message = saveCommandMessage(member, reqVO, "AMOUNT_HISTORY", reply);
            return map("messageId", message.getId(), "reply", reply, "commandType", "AMOUNT_HISTORY");
        }
        if (messageType == LotteryRoomMessagePolicy.MessageType.FLOW_REBATE) {
            // The owner finance row also serializes the admin and automatic rebate paths.
            lockOwnerFinance(member.getUserId());
            if (StrUtil.isNotBlank(reqVO.getExternalId())) {
                MessageDO existing = DataPermissionUtils.executeIgnore(() -> messageMapper.selectOne(
                        new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, member.getUserId())
                                .eq(MessageDO::getExternalId, reqVO.getExternalId()).last("LIMIT 1 FOR UPDATE")));
                if (existing != null) {
                    return map("duplicate", true, "messageId", existing.getId(), "reply", existing.getReply(),
                            "commandType", existing.getCommandType());
                }
            }
            MemberDO current = DataPermissionUtils.executeIgnore(() -> memberMapper.selectOne(
                    new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getId, member.getId())
                            .eq(MemberDO::getUserId, member.getUserId()).last("LIMIT 1 FOR UPDATE")));
            if (current == null) throw exception(MEMBER_NOT_FOUND);
            String reply = Boolean.FALSE.equals(current.getSearchable())
                    ? robotReplyTemplate.flowUnavailable(current.getName()) : flowRebateReply(current, actor);
            MessageDO message = saveCommandMessage(current, reqVO, "FLOW_REBATE", reply);
            return map("messageId", message.getId(), "reply", reply, "commandType", "FLOW_REBATE");
        }
        if (messageType == LotteryRoomMessagePolicy.MessageType.FOLLOW) {
            LotteryPlayerFollowService.BindResult bound = playerFollowService.bind(member, reqVO.getChannel());
            String reply = robotReplyTemplate.followResult(member.getName(), bound.text());
            MessageDO message = saveCommandMessage(member, reqVO, "FOLLOW", reply);
            return map("messageId", message.getId(), "reply", reply, "commandType", "FOLLOW");
        }
        if (messageType == LotteryRoomMessagePolicy.MessageType.STOP) {
            int stopped = playerFollowService.stop(member);
            CurrentCancelResult cancelled = cancelCurrentRoomOrders(member, reqVO.getChannel(), actor, true);
            String reply = robotReplyTemplate.followStopResult(member.getName(), stopped, cancelled.matched(),
                    cancelled.cancelled(), cancelled.pending(), cancelled.rejected());
            MessageDO message = saveCommandMessage(member, reqVO, "FOLLOW_STOP", reply);
            if (cancelled.period() != null) {
                message.setPeriod(cancelled.period());
                messageMapper.updateById(message);
            }
            return map("messageId", message.getId(), "reply", reply, "commandType", "FOLLOW_STOP");
        }
        if (messageType == LotteryRoomMessagePolicy.MessageType.CANCEL_CURRENT) {
            CurrentCancelResult cancelled = cancelCurrentRoomOrders(member, reqVO.getChannel(), actor, false);
            String reply = cancelled.matched() == 0 ? robotReplyTemplate.cancelCurrentNoRecord(member.getName())
                    : robotReplyTemplate.cancelCurrentResult(member.getName(), cancelled.cancelled(),
                    cancelled.pending(), cancelled.rejected());
            MessageDO message = saveCommandMessage(member, reqVO, "CANCEL_CURRENT", reply);
            if (cancelled.period() != null) {
                message.setPeriod(cancelled.period());
                messageMapper.updateById(message);
            }
            return map("messageId", message.getId(), "reply", reply, "commandType", "CANCEL_CURRENT");
        }
        if (messageType == LotteryRoomMessagePolicy.MessageType.DRAW_REQUEST) {
            MessageDO draw = DataPermissionUtils.executeIgnore(() -> messageMapper.selectOne(
                    new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, member.getUserId())
                            .eq(MessageDO::getCommandType, COMMAND_DRAW_RESULT)
                            .orderByDesc(MessageDO::getPeriod).last("LIMIT 1")));
            if (draw != null && StrUtil.isBlank(draw.getDrawImage())) ensureRoomDrawImages(member.getUserId(), List.of(draw));
            boolean available = draw != null && StrUtil.isNotBlank(draw.getDrawImage());
            String reply = available ? roomRobotReply(draw) : robotReplyTemplate.noDrawResult(member.getName());
            MessageDO message = saveCommandMessage(member, reqVO, "DRAW_REQUEST", reply);
            if (available) {
                message.setPeriod(draw.getPeriod());
                message.setDrawImage(LotteryDrawHistoryImageRenderer.forPlayMode(draw.getDrawImage(),
                        showDragonTigerInDrawImage(member.getUserId())));
                messageMapper.updateById(message);
            }
            return map("messageId", message.getId(), "reply", reply, "commandType", "DRAW_REQUEST",
                    "period", available ? draw.getPeriod() : "", "result", available ? draw.getContent() : "",
                    "drawImage", messageDrawImage(message));
        }
        java.util.regex.Matcher amount = java.util.regex.Pattern.compile("^(上|下)(?:分)?(\\d+(?:\\.\\d+)?)$").matcher(content);
        if (amount.matches()) {
            if (!roomOperationAvailable(member.getUserId(), reqVO.getChannel())) {
                return roomClosedReply(member, reqVO);
            }
            LotteryReqVO.Transfer transfer = new LotteryReqVO.Transfer();
            transfer.setType("上".equals(amount.group(1)) ? "上分" : "下分");
            transfer.setAmount(new BigDecimal(amount.group(2)));
            transfer.setRemark(StrUtil.blankToDefault(reqVO.getChannel(), "消息") + "消息申请");
            if (isAutoProxy(member)) {
                return approveAutoProxyTransfer(member, transfer, reqVO.getPeriod(), reqVO.getChannel(),
                        reqVO.getExternalId(), "自动托:" + member.getName());
            }
            String recordId = createAmountRequest(member.getId(), transfer);
            String commandType = "上分".equals(transfer.getType()) ? "DEPOSIT_REQUEST" : "WITHDRAW_REQUEST";
            String reply = robotReplyTemplate.amountPending(member.getName());
            MessageDO message = saveCommandMessage(member, reqVO, commandType, reply);
            return map("messageId", message.getId(), "reply", reply, "recordId", recordId, "commandType", commandType);
        }
        java.util.regex.Matcher cancel = java.util.regex.Pattern.compile("^退(?:码)?\\s*([A-Za-z0-9_-]+)$").matcher(content);
        if (cancel.matches()) {
            String orderId = cancel.group(1);
            MessageDO message = saveCommandMessage(member, reqVO, "CANCEL", "");
            CancelResult result = cancelOrderInternal(orderId, member.getId(), actor, true);
            String reply = Set.of("已退码", "退码处理中").contains(result.status())
                    ? "" : "@" + member.getName() + "\n" + result.status();
            if (StrUtil.isNotBlank(reply)) {
                message.setReply(roomDisplayText(reply));
                messageMapper.updateById(message);
            }
            return map("messageId", message.getId(), "orderId", orderId, "reply", reply, "commandType", "CANCEL",
                    "refunded", result.refunded());
        }
        String period = StrUtil.trim(reqVO.getPeriod());
        if (!roomOperationAvailable(member.getUserId(), reqVO.getChannel())) {
            return roomClosedReply(member, reqVO);
        }
        if (StrUtil.isBlank(period)) {
            IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(new LambdaQueryWrapper<IssueDO>()
                    .eq(IssueDO::getUserId, member.getUserId()).eq(IssueDO::getStatus, "OPEN")
                    .orderByDesc(IssueDO::getPeriod).last("LIMIT 1")));
            if (issue == null) return periodClosedReply(member, reqVO);
            if (issueFreshnessPolicy.isStale(issue)) return drawSourceStaleReply(member, reqVO);
            if (issueFreshnessPolicy.isBettingClosed(issue)) return periodClosedReply(member, reqVO);
            period = issue.getPeriod();
        } else {
            String requestedPeriod = period;
            IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(new LambdaQueryWrapper<IssueDO>()
                    .eq(IssueDO::getUserId, member.getUserId()).eq(IssueDO::getPeriod, requestedPeriod)
                    .eq(IssueDO::getStatus, "OPEN").last("LIMIT 1")));
            if (issue == null) return periodClosedReply(member, reqVO);
            if (issueFreshnessPolicy.isStale(issue)) return drawSourceStaleReply(member, reqVO);
            if (issueFreshnessPolicy.isBettingClosed(issue)) return periodClosedReply(member, reqVO);
        }
        LotteryReqVO.PlaceBet bet = new LotteryReqVO.PlaceBet();
        bet.setMemberId(member.getId());
        bet.setPeriod(period);
        bet.setContent(reqVO.getContent());
        bet.setChannel(reqVO.getChannel());
        bet.setExternalId(reqVO.getExternalId());
        bet.setSentAt(reqVO.getSentAt());
        BetResult result;
        try {
            result = placeBetInternal(bet, actor, TYPE_PLAYER, null, true);
        } catch (LotteryMarketBalanceService.InsufficientBalanceException ex) {
            return marketBalanceNotEnoughReply(member, reqVO, ex);
        } catch (ServiceException ex) {
            if (isMemberBalanceNotEnough(ex)) return balanceNotEnoughReply(member, reqVO);
            if (ISSUE_SOURCE_STALE.getCode().equals(ex.getCode())) return drawSourceStaleReply(member, reqVO);
            if (ROOM_CLOSED.getCode().equals(ex.getCode())) return roomClosedReply(member, reqVO);
            if (isPeriodClosed(ex)) return periodClosedReply(member, reqVO);
            if (isSafeBetRejection(ex)) return betRejectedReply(member, reqVO, ex);
            throw ex;
        }
        Map<String, Object> response = betResultMap(result);
        response.put("commandType", "BET");
        return response;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveOdds(LotteryReqVO.Odds reqVO) {
        for (LotteryReqVO.Odd value : reqVO.getOdds()) {
            OddDO item = oddMapper.selectOne(new LambdaQueryWrapper<OddDO>().eq(OddDO::getCode, value.getId()));
            if (item == null) {
                item = new OddDO();
                item.setCode(value.getId());
                item.setPlay(value(value.getPlay(), value.getId()));
                item.setItem(value(value.getItem(), value.getPlay()));
                item.setRate(value.getRate());
                item.setSecondaryRate(value.getSecondaryRate());
                item.setMinLimit(value.getMinLimit());
                item.setMaxLimit(value.getMaxLimit());
                item.setStatus(value(value.getStatus(), "启用"));
                oddMapper.insert(item);
            } else {
                item.setPlay(value(value.getPlay(), item.getPlay()));
                item.setItem(value(value.getItem(), item.getItem()));
                item.setRate(value.getRate());
                item.setSecondaryRate(value.getSecondaryRate());
                item.setMinLimit(value.getMinLimit());
                item.setMaxLimit(value.getMaxLimit());
                item.setStatus(value(value.getStatus(), "启用"));
                oddMapper.updateById(item);
            }
        }
        log("-", "保存赔率设置");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String savePresetOrder(LotteryReqVO.PresetOrder reqVO) {
        String content = reqVO.getContent().trim();
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        List<LotteryBettingService.ParsedBet> parsed = bettingService.parse(content, getEffectiveOdds(userId));
        if (parsed.size() > 10_000) throw exception(PRESET_BET_TOO_MANY);
        PresetOrderDO item = StrUtil.isBlank(reqVO.getId()) ? null : presetOrderMapper.selectById(reqVO.getId());
        boolean create = item == null;
        if (create) {
            item = new PresetOrderDO();
            item.setId(id());
        }
        item.setMember(value(reqVO.getMember(), ""));
        item.setContent(content);
        // Legacy databases still contain this column, but preset orders no longer have an enable/disable state.
        item.setEnabled(true);
        if (create) presetOrderMapper.insert(item); else presetOrderMapper.updateById(item);
        log("-", create ? "新增预设订单" : "修改预设订单");
        return item.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deletePresetOrder(String id) {
        if (presetOrderMapper.selectById(id) == null) throw exception(RECORD_NOT_FOUND);
        presetOrderMapper.deleteById(id);
        log("-", "删除预设订单 " + id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String saveQuickCommand(LotteryReqVO.QuickCommand reqVO) {
        QuickCommandDO item = StrUtil.isBlank(reqVO.getId()) ? null : quickCommandMapper.selectById(reqVO.getId());
        boolean create = item == null;
        if (create) {
            item = new QuickCommandDO();
            item.setId(id());
        }
        item.setLabel(reqVO.getLabel());
        item.setContent(reqVO.getContent());
        item.setSort(reqVO.getSort());
        item.setEnabled(reqVO.getEnabled());
        if (create) quickCommandMapper.insert(item); else quickCommandMapper.updateById(item);
        log("-", create ? "新增快捷指令" : "修改快捷指令");
        return item.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteQuickCommand(String id) {
        if (quickCommandMapper.selectById(id) == null) throw exception(RECORD_NOT_FOUND);
        quickCommandMapper.deleteById(id);
        log("-", "删除快捷指令 " + id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String saveFollowOrder(LotteryReqVO.FollowOrder reqVO) {
        FollowOrderDO item = StrUtil.isBlank(reqVO.getId()) ? null : followOrderMapper.selectById(reqVO.getId());
        boolean create = item == null;
        if (create) {
            item = new FollowOrderDO();
            item.setId(id());
        }
        item.setSource(reqVO.getSource());
        item.setTarget(reqVO.getTarget());
        item.setRatio(reqVO.getRatio());
        item.setEnabled(reqVO.getEnabled());
        if (create) followOrderMapper.insert(item); else followOrderMapper.updateById(item);
        log("-", create ? "新增跟单" : "修改跟单");
        return item.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteFollowOrder(String id) {
        if (followOrderMapper.selectById(id) == null) throw exception(RECORD_NOT_FOUND);
        followOrderMapper.deleteById(id);
        log("-", "删除跟单 " + id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markMessage(Long id, String status) {
        MessageDO item = messageMapper.selectById(id);
        if (item == null) throw exception(RECORD_NOT_FOUND);
        item.setStatus(status);
        messageMapper.updateById(item);
    }

    @Override
    public Map<String, Object> getRoomSession(LotteryRoomReqVO.Credential reqVO) {
        return TenantUtils.execute(reqVO.getTenantId(), () -> {
            RoomAccess access = requireRoomAccess(reqVO);
            touchMemberPresence(access.member());
            return getRoomSessionInternal(access.member(), access.mode());
        });
    }

    @Override
    public List<Map<String, Object>> getRoomBetReplies(LotteryRoomReqVO.BetReplies reqVO) {
        return TenantUtils.execute(reqVO.getTenantId(), () -> {
            MemberDO member = requireRoomAccess(reqVO).member();
            List<MessageDO> messages = DataPermissionUtils.executeIgnore(() -> messageMapper.selectList(
                    roomBetReplyQuery(member, reqVO.getMessageIds())));
            return messages.stream().map(item -> map("id", item.getId(), "orderId", item.getOrderId(),
                    "status", item.getStatus(), "reply", roomRobotReply(item),
                    "replyUpdatedAt", date(item.getUpdateTime()),
                    "processing", Set.of("处理中", "明细确认中").contains(value(item.getStatus(), ""))))
                    .toList();
        });
    }

    private LambdaQueryWrapper<MessageDO> roomBetReplyQuery(MemberDO member, List<Long> messageIds) {
        if (messageIds == null || messageIds.isEmpty() || messageIds.size() > 5) {
            throw new IllegalArgumentException("Expected between one and five message IDs");
        }
        // Poll only the requesting member's bounded BET receipts, never owner-wide messages or bet details.
        return new LambdaQueryWrapper<MessageDO>()
                .select(MessageDO::getId, MessageDO::getOrderId, MessageDO::getStatus,
                        MessageDO::getCommandType, MessageDO::getReply, MessageDO::getUpdateTime)
                .eq(MessageDO::getUserId, member.getUserId()).eq(MessageDO::getMemberId, member.getId())
                .eq(MessageDO::getCommandType, "BET").in(MessageDO::getId, messageIds)
                .orderByAsc(MessageDO::getId).last("LIMIT 5");
    }

    @Override
    public Map<String, Object> getRoomMessageHistory(LotteryRoomReqVO.MessageHistory reqVO) {
        return TenantUtils.execute(reqVO.getTenantId(), () -> {
            RoomAccess access = requireRoomAccess(reqVO);
            List<MemberDO> ownerMembers = DataPermissionUtils.executeIgnore(() -> memberMapper.selectList(
                    new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getUserId, access.member().getUserId())));
            Map<String, Integer> avatarByMemberId = ownerMembers.stream()
                    .filter(item -> StrUtil.isNotBlank(item.getId()))
                    .collect(Collectors.toMap(MemberDO::getId, item -> value(item.getAvatar(), 1), (left, right) -> left));
            Map<String, Integer> avatarByMemberName = ownerMembers.stream()
                    .filter(item -> StrUtil.isNotBlank(item.getName()))
                    .collect(Collectors.toMap(MemberDO::getName, item -> value(item.getAvatar(), 1), (left, right) -> left));
            List<MessageDO> messages = roomMessages(access.member(), access.mode(), reqVO.getBeforeId());
            ensureRoomDrawImages(access.member().getUserId(), messages);
            return map("messages", messages.stream().sorted(Comparator.comparing(MessageDO::getCreateTime))
                            .map(item -> roomMessageMap(item, access.member(), avatarByMemberId, avatarByMemberName)).toList(),
                    "hasMore", messages.size() >= 100);
        });
    }

    private Map<String, Object> getRoomSessionInternal(MemberDO member, String roomMode) {
        LotteryConfigDO config = requireConfig(member.getUserId());
        SystemStateDO state = requireState(member.getUserId());
        IssueDO current = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(new LambdaQueryWrapper<IssueDO>()
                .eq(IssueDO::getUserId, member.getUserId())
                .orderByDesc(IssueDO::getPeriod).orderByDesc(IssueDO::getUpdateTime).last("LIMIT 1")));
        RoomReadKey roomKey = RoomReadKey.forIssue(TenantContextHolder.getRequiredTenantId(), member.getUserId(), current);
        RoomOwnerSnapshot snapshot = roomOwnerSnapshots.get(roomKey, key -> loadRoomOwnerSnapshot(key.ownerId()));
        List<OrderDO> orders = DataPermissionUtils.executeIgnore(() -> orderMapper.selectList(new LambdaQueryWrapper<OrderDO>()
                .eq(OrderDO::getUserId, member.getUserId()).eq(OrderDO::getMemberId, member.getId())
                .orderByDesc(OrderDO::getCreateTime).last("LIMIT 30")));
        Map<String, Integer> itemCounts = betItemCountsByOrder(member.getUserId(), orders);
        Map<String, IssueDO> orderIssuesByPeriod = issuesForOrders(member.getUserId(), orders);
        List<AmountRecordDO> amounts = DataPermissionUtils.executeIgnore(() -> amountRecordMapper.selectList(
                roomAmountRecordQuery(member)));
        List<MessageDO> messages = roomMessages(member, roomMode, null, roomKey).stream()
                .filter(item -> !COMMAND_DRAW_RESULT.equals(item.getCommandType())
                        || LotteryMarketSessionPolicy.isTradablePeriod(item.getPeriod()))
                .toList();
        messages = mergeRecentDrawMessages(messages, snapshot.drawMessages());
        String latestDrawPeriod = snapshot.latestDrawPeriod();
        LambdaQueryWrapper<IssueDO> pendingIssueQuery = new LambdaQueryWrapper<IssueDO>()
                .eq(IssueDO::getUserId, member.getUserId());
        if (!latestDrawPeriod.isBlank()) {
            pendingIssueQuery.gt(IssueDO::getPeriod, latestDrawPeriod);
        } else {
            pendingIssueQuery.in(IssueDO::getStatus, "CLOSED", "DRAW_ABNORMAL", "DRAW_PENDING",
                    "DRAWN", "SETTLING", "SETTLED");
        }
        IssueDO pendingIssue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                pendingIssueQuery.orderByAsc(IssueDO::getPeriod).orderByDesc(IssueDO::getUpdateTime).last("LIMIT 1")));
        Map<String, Boolean> switches = DataPermissionUtils.executeIgnore(() -> switchSettingMapper.selectList(
                new LambdaQueryWrapper<SwitchSettingDO>().eq(SwitchSettingDO::getUserId, member.getUserId())))
                .stream().collect(Collectors.toMap(SwitchSettingDO::getSettingKey,
                        item -> bool(item.getEnabled()), (a, b) -> b));
        LocalDateTime roomNow = LocalDateTime.now();
        String effectiveIssueStatus = roomIssueStatus(current, roomNow);
        boolean answeringOpen = "OPEN".equals(effectiveIssueStatus);
        LocalDateTime authoritativeSourceTime = issueFreshnessPolicy.authoritativeSourceTime(current, roomNow);
        return map("member", map("id", member.getId(), "name", member.getName(), "balance", money(member.getBalance()),
                        "totalBet", money(member.getTotalBet()), "profitLoss", money(member.getProfitLoss()), "avatar", member.getAvatar(),
                        "avatarPath", value(member.getAvatarPath(), playerAvatarPath(value(member.getAvatar(), 1)))),
                "room", map("name", value(config.getRoomName(), "幸运5"), "announcement", value(config.getAnnouncement(), ""),
                        "mode", roomMode, "modeName", ROOM_MODE_PRIVATE.equals(roomMode) ? "私聊" : "群聊",
                        "open", bool(state.getRoomOpen()), "online", snapshot.onlineMembers(),
                        "bettingEnabled", answeringOpen && (ROOM_MODE_PRIVATE.equals(roomMode)
                                || switches.getOrDefault("pullEnable", false)),
                        "cancelEnabled", switches.getOrDefault("openCancel", false),
                        "features", map("groupImage", switches.getOrDefault("groupImage", false),
                                "privateImage", switches.getOrDefault("privateImage", false),
                                "prizeCard", switches.getOrDefault("prizeCard", false),
                                "imageBold", switches.getOrDefault("imageBold", false),
                                "linkToCode", switches.getOrDefault("linkToCode", false))),
                "suggestedPeriod", current == null ? "" : current.getPeriod(),
                "issue", current == null ? map("currentPeriod", "", "status", "UNAVAILABLE", "remainingSeconds", 0,
                                "nextPeriod", "", "serverTime", authoritativeSourceTime, "drawTime", null,
                                "bettingCutoffTime", null,
                                "sourceStale", false,
                                "pendingPeriod", pendingIssue == null ? "" : value(pendingIssue.getPeriod(), ""),
                                "pendingDrawTime", pendingIssue == null ? null : pendingIssue.getDrawTime(),
                                "pendingResult", pendingIssue != null
                                        && drawVerificationService.isTrusted(pendingIssue.getResult())
                                        ? pendingIssue.getResult() : "",
                                "pendingStatus", pendingIssue == null ? "" : value(pendingIssue.getStatus(), ""))
                        : map("currentPeriod", current.getPeriod(), "status", effectiveIssueStatus,
                                "remainingSeconds", "OPEN".equals(effectiveIssueStatus)
                                        ? issueFreshnessPolicy.effectiveRemainingSeconds(current, roomNow) : 0,
                                "nextPeriod", value(current.getNextPeriod(), ""),
                                "serverTime", authoritativeSourceTime,
                                "drawTime", current.getDrawTime(),
                                "bettingCutoffTime", issueFreshnessPolicy.authoritativeBettingCutoffTime(current),
                                "sourceStale", LotteryIssueFreshnessPolicy.STATUS_SOURCE_STALE.equals(effectiveIssueStatus),
                                "pendingPeriod", pendingIssue == null ? "" : value(pendingIssue.getPeriod(), ""),
                                "pendingDrawTime", pendingIssue == null ? null : pendingIssue.getDrawTime(),
                                "pendingResult", pendingIssue != null
                                        && drawVerificationService.isTrusted(pendingIssue.getResult())
                                        ? pendingIssue.getResult() : "",
                                "pendingStatus", pendingIssue == null ? "" : value(pendingIssue.getStatus(), "")),
                "issueTransitions", snapshot.transitions(),
                "draws", snapshot.draws(),
                "orders", orders.stream().map(item -> roomOrderMap(item,
                        itemCounts.getOrDefault(item.getId(), 0),
                        orderIssuesByPeriod.get(item.getPeriod()))).toList(),
                "amountRecords", amounts.stream().map(this::amountRecordMap).toList(),
                "messages", messages.stream().sorted(Comparator.comparing(MessageDO::getCreateTime))
                        .map(item -> roomMessageMap(item, member, snapshot.avatarsById(), snapshot.avatarsByName())).toList(),
                "quickCommands", snapshot.commands());
    }

    private RoomOwnerSnapshot loadRoomOwnerSnapshot(Long ownerId) {
        LocalDateTime onlineCutoff = LocalDateTime.now().minus(MEMBER_ONLINE_TIMEOUT);
        List<MemberDO> ownerMembers = DataPermissionUtils.executeIgnore(() -> memberMapper.selectList(
                new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getUserId, ownerId)
                        .select(MemberDO::getId, MemberDO::getName, MemberDO::getAvatar,
                                MemberDO::getMemberType, MemberDO::getAutoProxy, MemberDO::getLastSeenAt)));
        long onlineMembers = ownerMembers.stream()
                .filter(item -> !isAutoProxy(item) && isMemberOnline(item, onlineCutoff)).count();
        Map<String, Integer> avatarByMemberId = ownerMembers.stream()
                .filter(item -> StrUtil.isNotBlank(item.getId()))
                .collect(Collectors.toMap(MemberDO::getId, item -> value(item.getAvatar(), 1), (left, right) -> left));
        Map<String, Integer> avatarByMemberName = ownerMembers.stream()
                .filter(item -> StrUtil.isNotBlank(item.getName()))
                .collect(Collectors.toMap(MemberDO::getName, item -> value(item.getAvatar(), 1), (left, right) -> left));
        List<DrawDO> draws = DataPermissionUtils.executeIgnore(() -> drawMapper.selectList(new LambdaQueryWrapper<DrawDO>()
                .eq(DrawDO::getUserId, ownerId).orderByDesc(DrawDO::getPeriod).last("LIMIT 40")))
                .stream().filter(item -> LotteryMarketSessionPolicy.isTradablePeriod(item.getPeriod())
                        && drawVerificationService.isTrusted(item.getResult())).limit(20).toList();
        List<MessageDO> drawMessages = withRecentRoomDrawMessages(ownerId, List.of(), draws);
        ensureRoomDrawImages(ownerId, drawMessages);
        Map<String, LocalDateTime> drawTimesByPeriod = drawTimesFor(ownerId, draws);
        String latestDrawPeriod = draws.isEmpty() ? "" : value(draws.get(0).getPeriod(), "");
        // Query OPEN/CLOSED separately so MySQL can stop on the status-time index. An IN predicate across both
        // statuses forces a filesort over an owner's entire historical transition stream on busy rooms.
        List<IssueTransitionDO> openedTransitions = roomIssueTransitions(ownerId, "OPEN");
        List<IssueTransitionDO> closedTransitions = roomIssueTransitions(ownerId, "CLOSED");
        List<IssueTransitionDO> transitions = mergeIssueTransitions(openedTransitions, closedTransitions, 60);
        List<QuickCommandDO> commands = getEffectiveQuickCommands(ownerId, true);
        List<Map<String, Object>> transitionRows = transitions.stream()
                .sorted(Comparator.comparing(IssueTransitionDO::getCreateTime))
                .map(item -> map("id", item.getId(), "period", item.getPeriod(), "status", item.getToStatus(),
                        "summary", value(item.getSource(), "系统") + "：" + value(item.getFromStatus(), "-")
                                + " → " + value(item.getToStatus(), "-"), "createdAt", item.getCreateTime())).toList();
        List<Map<String, Object>> drawRows = draws.stream().map(item -> {
            Map<String, Object> row = drawMap(item, drawTimesByPeriod.get(item.getPeriod()));
            row.put("numbers", item.getResult().replaceAll("\\D", "").chars()
                    .mapToObj(c -> String.valueOf((char) c)).toList());
            return row;
        }).toList();
        return new RoomOwnerSnapshot(onlineMembers, Map.copyOf(avatarByMemberId), Map.copyOf(avatarByMemberName),
                latestDrawPeriod, drawRows, List.copyOf(drawMessages), transitionRows,
                commands.stream().map(this::quickCommandMap).toList());
    }

    private List<MessageDO> mergeRecentDrawMessages(List<MessageDO> messages, List<MessageDO> recentDraws) {
        if (recentDraws.isEmpty()) return messages;
        Set<String> presentPeriods = messages.stream()
                .filter(item -> COMMAND_DRAW_RESULT.equals(item.getCommandType()))
                .map(MessageDO::getPeriod).collect(Collectors.toSet());
        List<MessageDO> missingDraws = recentDraws.stream()
                .filter(item -> !presentPeriods.contains(item.getPeriod())).toList();
        return missingDraws.isEmpty() ? messages
                : mergeMessages(messages, missingDraws, messages.size() + missingDraws.size());
    }

    @Override
    public Map<String, Object> getRoomDrawState(LotteryRoomReqVO.Credential reqVO) {
        return TenantUtils.execute(reqVO.getTenantId(), () -> {
            RoomAccess access = requireRoomAccess(reqVO);
            touchMemberPresence(access.member());
            return getRoomDrawStateInternal(access.member());
        });
    }

    private Map<String, Object> getRoomDrawStateInternal(MemberDO member) {
        List<DrawDO> draws = DataPermissionUtils.executeIgnore(() -> drawMapper.selectList(new LambdaQueryWrapper<DrawDO>()
                        .eq(DrawDO::getUserId, member.getUserId()).orderByDesc(DrawDO::getPeriod).last("LIMIT 40")))
                .stream().filter(item -> LotteryMarketSessionPolicy.isTradablePeriod(item.getPeriod())
                        && drawVerificationService.isTrusted(item.getResult())).limit(20).toList();
        Map<String, LocalDateTime> drawTimesByPeriod = drawTimesFor(member.getUserId(), draws);
        String latestDrawPeriod = draws.isEmpty() ? "" : value(draws.get(0).getPeriod(), "");
        LambdaQueryWrapper<IssueDO> pendingIssueQuery = new LambdaQueryWrapper<IssueDO>()
                .eq(IssueDO::getUserId, member.getUserId());
        if (!latestDrawPeriod.isBlank()) {
            pendingIssueQuery.gt(IssueDO::getPeriod, latestDrawPeriod);
        } else {
            pendingIssueQuery.in(IssueDO::getStatus, "CLOSED", "DRAW_ABNORMAL", "DRAW_PENDING",
                    "DRAWN", "SETTLING", "SETTLED");
        }
        IssueDO pendingIssue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                pendingIssueQuery.orderByAsc(IssueDO::getPeriod).orderByDesc(IssueDO::getUpdateTime).last("LIMIT 1")));
        IssueDO current = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(new LambdaQueryWrapper<IssueDO>()
                .eq(IssueDO::getUserId, member.getUserId())
                .orderByDesc(IssueDO::getPeriod).orderByDesc(IssueDO::getUpdateTime).last("LIMIT 1")));
        LocalDateTime roomNow = LocalDateTime.now();
        String effectiveIssueStatus = roomIssueStatus(current, roomNow);
        LocalDateTime authoritativeSourceTime = issueFreshnessPolicy.authoritativeSourceTime(current, roomNow);
        Map<String, Object> issue = current == null
                ? map("currentPeriod", "", "status", "UNAVAILABLE", "remainingSeconds", 0,
                        "nextPeriod", "", "serverTime", authoritativeSourceTime, "drawTime", null,
                        "bettingCutoffTime", null,
                        "sourceStale", false, "pendingPeriod", pendingIssue == null ? "" : value(pendingIssue.getPeriod(), ""),
                        "pendingDrawTime", pendingIssue == null ? null : pendingIssue.getDrawTime(),
                        "pendingResult", pendingIssue != null && drawVerificationService.isTrusted(pendingIssue.getResult())
                                ? pendingIssue.getResult() : "",
                        "pendingStatus", pendingIssue == null ? "" : value(pendingIssue.getStatus(), ""))
                : map("currentPeriod", current.getPeriod(), "status", effectiveIssueStatus,
                        "remainingSeconds", "OPEN".equals(effectiveIssueStatus)
                                ? issueFreshnessPolicy.effectiveRemainingSeconds(current, roomNow) : 0,
                        "nextPeriod", value(current.getNextPeriod(), ""), "serverTime", authoritativeSourceTime,
                        "drawTime", current.getDrawTime(),
                        "bettingCutoffTime", issueFreshnessPolicy.authoritativeBettingCutoffTime(current),
                        "sourceStale", LotteryIssueFreshnessPolicy.STATUS_SOURCE_STALE.equals(effectiveIssueStatus),
                        "pendingPeriod", pendingIssue == null ? "" : value(pendingIssue.getPeriod(), ""),
                        "pendingDrawTime", pendingIssue == null ? null : pendingIssue.getDrawTime(),
                        "pendingResult", pendingIssue != null && drawVerificationService.isTrusted(pendingIssue.getResult())
                                ? pendingIssue.getResult() : "",
                        "pendingStatus", pendingIssue == null ? "" : value(pendingIssue.getStatus(), ""));
        List<Map<String, Object>> drawRows = draws.stream().map(item -> {
            Map<String, Object> value = drawMap(item, drawTimesByPeriod.get(item.getPeriod()));
            value.put("numbers", item.getResult().replaceAll("\\D", "").chars()
                    .mapToObj(c -> String.valueOf((char) c)).toList());
            return value;
        }).toList();
        return map("suggestedPeriod", current == null ? "" : current.getPeriod(), "issue", issue, "draws", drawRows);
    }

    private LambdaQueryWrapper<AmountRecordDO> roomAmountRecordQuery(MemberDO member) {
        // Classify from the immutable record source, not the member's current type. Administrative and automatic
        // transfers already have a persisted robot message; returning their amount record as well makes legacy
        // room clients synthesize a duplicate "上/下分金额" bubble. Audit lists and the balance ledger are unchanged.
        return new LambdaQueryWrapper<AmountRecordDO>().eq(AmountRecordDO::getUserId, member.getUserId())
                .eq(AmountRecordDO::getMemberId, member.getId())
                .and(query -> query.isNull(AmountRecordDO::getRecordSource)
                        .or().notIn(AmountRecordDO::getRecordSource, TYPE_AUTO_PROXY, "ADMIN"))
                .and(query -> query.isNull(AmountRecordDO::getRemark)
                        .or(nested -> nested.notLike(AmountRecordDO::getRemark, "自动托虚拟积分不足")
                                .notLike(AmountRecordDO::getRemark, "自动托上下分自动审核")
                                .notLike(AmountRecordDO::getRemark, "后台即时操作")
                                .notLike(AmountRecordDO::getRemark, "后台手动操作")))
                .orderByDesc(AmountRecordDO::getCreateTime).last("LIMIT 20");
    }

    private LambdaQueryWrapper<MessageDO> roomMemberMessageQuery(MemberDO member, String channel) {
        return new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, member.getUserId())
                .eq(MessageDO::getChannel, channel);
    }

    private LambdaQueryWrapper<MessageDO> sharedRoomMessageQuery(Long userId, Long beforeId) {
        return new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, userId)
                .eq(MessageDO::getChannel, CHANNEL_WEB_GROUP)
                // The group room shares every persisted room message for this owner, including
                // admin and automatic-proxy balance changes. Private-room messages remain isolated.
                .lt(beforeId != null, MessageDO::getId, beforeId)
                .orderByDesc(MessageDO::getCreateTime).last("LIMIT 100");
    }

    private LambdaQueryWrapper<MessageDO> legacyAutoProxyTransferQuery(Long userId, Long beforeId) {
        return new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, userId)
                .eq(MessageDO::getChannel, "系统")
                .eq(MessageDO::getMessageType, TYPE_AUTO_PROXY)
                .in(MessageDO::getCommandType, "DEPOSIT_REQUEST", "WITHDRAW_REQUEST")
                .lt(beforeId != null, MessageDO::getId, beforeId)
                .orderByDesc(MessageDO::getCreateTime).last("LIMIT 100");
    }

    private List<MessageDO> roomMessages(MemberDO member, String roomMode, Long beforeId) {
        return roomMessages(member, roomMode, beforeId, null);
    }

    private List<MessageDO> roomMessages(MemberDO member, String roomMode, Long beforeId, RoomReadKey roomKey) {
        String channel = ROOM_MODE_PRIVATE.equals(roomMode) ? CHANNEL_WEB_PRIVATE : CHANNEL_WEB_GROUP;
        // Keep the legacy member-name fallback, but run it separately. Combining it with the stable member_id in
        // one OR predicate prevents MySQL from using the room-member time index and made polling wait seconds.
        List<MessageDO> memberMessages = DataPermissionUtils.executeIgnore(() -> messageMapper.selectList(
                roomMemberMessageQuery(member, channel).eq(MessageDO::getMemberId, member.getId())
                        .lt(beforeId != null, MessageDO::getId, beforeId)
                        .orderByDesc(MessageDO::getCreateTime).last("LIMIT 80")));
        List<MessageDO> legacyMessages = DataPermissionUtils.executeIgnore(() -> messageMapper.selectList(
                roomMemberMessageQuery(member, channel).isNull(MessageDO::getMemberId)
                        .eq(MessageDO::getMember, member.getName())
                        .lt(beforeId != null, MessageDO::getId, beforeId)
                        .orderByDesc(MessageDO::getCreateTime).last("LIMIT 80")));
        List<MessageDO> ownMessages = mergeMessages(memberMessages, legacyMessages, 80);
        if (ROOM_MODE_PRIVATE.equals(roomMode)) {
            List<MessageDO> settlements = DataPermissionUtils.executeIgnore(() -> messageMapper.selectList(
                    ownRoomMessageQuery(member).eq(MessageDO::getCommandType, COMMAND_SETTLEMENT)
                            .lt(beforeId != null, MessageDO::getId, beforeId)
                            .orderByDesc(MessageDO::getCreateTime).last("LIMIT 30")));
            List<MessageDO> drawResults = DataPermissionUtils.executeIgnore(() -> messageMapper.selectList(
                    new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, member.getUserId())
                            .in(MessageDO::getCommandType, COMMAND_DRAW_RESULT, COMMAND_DAILY_CLOSING_GREETING)
                            .lt(beforeId != null, MessageDO::getId, beforeId)
                            .orderByDesc(MessageDO::getCreateTime).last("LIMIT 100")));
            List<MessageDO> privateMessages = mergeMessages(mergeMessages(ownMessages, settlements, 80), drawResults, 100);
            if (roomKey != null) ensureRoomDrawImages(member.getUserId(), privateMessages);
            return privateMessages;
        }
        RoomGroupTimeline group;
        if (roomKey == null) {
            group = loadRoomGroupTimeline(member.getUserId(), beforeId);
        } else {
            ensureRoomDrawImages(member.getUserId(), ownMessages);
            group = roomGroupTimelines.get(roomKey, key -> {
                RoomGroupTimeline timeline = loadRoomGroupTimeline(key.ownerId(), null);
                ensureRoomDrawImages(key.ownerId(), timeline.messages());
                return timeline;
            });
        }
        // For overlapping IDs, keep this member's fresh receipt from the individual query.
        List<MessageDO> messages = mergeMessages(group.messages(), ownMessages, 100);
        return group.legacyTransfers().isEmpty() ? messages : mergeMessages(messages, group.legacyTransfers(), 100);
    }

    private RoomGroupTimeline loadRoomGroupTimeline(Long ownerId, Long beforeId) {
        List<MessageDO> sharedMessages = DataPermissionUtils.executeIgnore(() -> messageMapper.selectList(
                sharedRoomMessageQuery(ownerId, beforeId)));
        List<MessageDO> legacyAutoProxyTransfers = DataPermissionUtils.executeIgnore(() -> messageMapper.selectList(
                legacyAutoProxyTransferQuery(ownerId, beforeId)));
        return new RoomGroupTimeline(sharedMessages, legacyAutoProxyTransfers);
    }

    private List<MessageDO> withRecentRoomDrawMessages(Long userId, List<MessageDO> messages, List<DrawDO> draws) {
        Set<String> presentPeriods = messages.stream()
                .filter(item -> COMMAND_DRAW_RESULT.equals(item.getCommandType()))
                .map(MessageDO::getPeriod).collect(Collectors.toSet());
        List<String> missingPeriods = draws.stream().filter(item -> item.getSettledAt() != null)
                .limit(20).map(DrawDO::getPeriod).distinct()
                .filter(period -> !presentPeriods.contains(period)).toList();
        if (missingPeriods.isEmpty()) return messages;
        // The normal chat window can be full of bets. Keep every recent completed draw's saved message,
        // without fabricating a second image or adding images to the high-frequency draw-state response.
        List<MessageDO> drawMessages = DataPermissionUtils.executeIgnore(() -> messageMapper.selectList(
                recentRoomDrawMessageQuery(userId, missingPeriods)));
        return mergeMessages(messages, drawMessages, messages.size() + drawMessages.size());
    }

    private LambdaQueryWrapper<MessageDO> recentRoomDrawMessageQuery(Long userId, List<String> periods) {
        if (userId == null || periods == null || periods.isEmpty() || periods.size() > 20) {
            throw new IllegalArgumentException("Expected an owner and between one and twenty draw periods");
        }
        return new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, userId)
                .eq(MessageDO::getCommandType, COMMAND_DRAW_RESULT)
                .in(MessageDO::getExternalId, periods.stream().map(period -> "draw-result:" + period).toList())
                .orderByDesc(MessageDO::getCreateTime).last("LIMIT 20");
    }

    private String roomIssueStatus(IssueDO issue, LocalDateTime now) {
        if (issue != null && "OPEN".equals(issue.getStatus()) && issue.getOpenedAt() == null) {
            return "WAITING_SETTLEMENT";
        }
        return issueFreshnessPolicy.effectiveStatus(issue, now);
    }

    private LambdaQueryWrapper<MessageDO> ownRoomMessageQuery(MemberDO member) {
        return new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, member.getUserId())
                .and(wrapper -> wrapper.eq(MessageDO::getMemberId, member.getId())
                        .or(nested -> nested.isNull(MessageDO::getMemberId)
                                .eq(MessageDO::getMember, member.getName())));
    }

    private List<MessageDO> mergeMessages(List<MessageDO> first, List<MessageDO> second, int limit) {
        Map<Long, MessageDO> byId = new LinkedHashMap<>();
        first.forEach(item -> byId.put(item.getId(), item));
        second.forEach(item -> byId.put(item.getId(), item));
        return byId.values().stream().sorted(Comparator.comparing(MessageDO::getCreateTime)
                        .thenComparing(MessageDO::getId).reversed())
                .limit(limit).toList();
    }

    private Map<String, Object> roomMessageMap(MessageDO item, MemberDO member,
                                               Map<String, Integer> avatarByMemberId,
                                               Map<String, Integer> avatarByMemberName) {
        Map<String, Object> result = messageMap(item);
        boolean automaticProxy = TYPE_AUTO_PROXY.equals(item.getMessageType());
        // Automatic proxies participate in the group timeline as ordinary players. Keep the immutable database
        // classification for accounting, but never expose it to the room UI or let an older client hide the
        // transfer message because it knows the internal AUTO_PROXY marker.
        if (automaticProxy) result.put("messageType", TYPE_PLAYER);
        if (Set.of(COMMAND_DRAW_RESULT, "DRAW_REQUEST").contains(item.getCommandType())
                && StrUtil.isNotBlank(item.getDrawImage())) {
            result.put("drawImage", messageDrawImage(item));
        }
        boolean own = Objects.equals(item.getMemberId(), member.getId())
                || item.getMemberId() == null && Objects.equals(item.getMember(), member.getName());
        String playerReply = roomRobotReply(item);
        String acceptedReply = "BET".equals(item.getCommandType())
                ? robotReplyTemplate.withoutRejectedCommands(playerReply) : playerReply;
        if (acceptedReply.contains("盘口") || acceptedReply.contains("外盘")) {
            playerReply = "";
            acceptedReply = "";
        }
        result.put("own", own);
        boolean adminTransfer = StrUtil.startWith(item.getExternalId(), "admin-transfer:");
        result.put("adminTransfer", adminTransfer);
        if (adminTransfer) {
            // Historical rows may still contain an artificial "上/下分金额" member command. Never expose it;
            // the completed robot receipt is the only room message for an administrative balance operation.
            result.put("content", "");
        }
        Integer memberAvatar = StrUtil.isNotBlank(item.getMemberId()) ? avatarByMemberId.get(item.getMemberId())
                : avatarByMemberName.get(item.getMember());
        result.put("memberAvatar", value(memberAvatar, 1));
        result.put("error", "");
        result.put("reply", playerReply);
        if ("BET".equals(item.getCommandType())) {
            String messageStatus = value(item.getStatus(), "");
            result.put("status", Set.of("已退码", "退码处理中", "退码待确认", "退码失败").contains(messageStatus)
                    ? messageStatus
                    : acceptedReply.isBlank() ? "处理中"
                            : acceptedReply.contains("下注失败") ? "失败" : "成功");
        }
        if (!own) {
            result.put("orderId", "BET".equals(item.getCommandType())
                    && StrUtil.isNotBlank(item.getOrderId()) && playerReply.contains("点击退码")
                    ? item.getOrderId() : "");
            result.put("reply", Set.of("BET", "BET_REJECTED").contains(item.getCommandType())
                    ? robotReplyTemplate.publicBetReceipt(item.getMember(), playerReply)
                    : playerReply);
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> roomPlaceBet(LotteryRoomReqVO.Bet reqVO) {
        return TenantUtils.execute(reqVO.getTenantId(), () -> {
            RoomAccess access = requireRoomAccess(reqVO);
            MemberDO member = access.member();
            LotteryReqVO.PlaceBet bet = new LotteryReqVO.PlaceBet();
            bet.setMemberId(member.getId());
            bet.setPeriod(reqVO.getPeriod());
            bet.setContent(reqVO.getContent());
            bet.setChannel(access.channel());
            bet.setExternalId(StrUtil.isBlank(reqVO.getExternalId()) ? null
                    : "room:" + access.mode() + ":" + member.getId() + ":" + reqVO.getExternalId());
            bet.setSentAt(reqVO.getSentAt());
            try {
                return betResultMap(placeBetInternal(bet, member.getName(), TYPE_PLAYER, null, true));
            } catch (LotteryMarketBalanceService.InsufficientBalanceException ex) {
                LotteryReqVO.IncomingMessage rejected = rejectedRoomBet(member, reqVO, access, bet);
                return marketBalanceNotEnoughReply(member, rejected, ex);
            } catch (ServiceException ex) {
                LotteryReqVO.IncomingMessage rejected = rejectedRoomBet(member, reqVO, access, bet);
                if (isMemberBalanceNotEnough(ex)) return balanceNotEnoughReply(member, rejected);
                if (isSafeBetRejection(ex)) return betRejectedReply(member, rejected, ex);
                throw ex;
            }
        });
    }

    private LotteryReqVO.IncomingMessage rejectedRoomBet(MemberDO member, LotteryRoomReqVO.Bet reqVO,
                                                           RoomAccess access, LotteryReqVO.PlaceBet bet) {
        LotteryReqVO.IncomingMessage rejected = new LotteryReqVO.IncomingMessage();
        rejected.setMemberId(member.getId());
        rejected.setMemberName(member.getName());
        rejected.setPeriod(reqVO.getPeriod());
        rejected.setContent(reqVO.getContent());
        rejected.setChannel(access.channel());
        rejected.setExternalId(bet.getExternalId());
        rejected.setSentAt(reqVO.getSentAt());
        return rejected;
    }

    @Override
    public Map<String, Object> previewRoomBet(LotteryRoomReqVO.PreviewBet reqVO) {
        return TenantUtils.execute(reqVO.getTenantId(), () -> {
            requireRoomAccess(reqVO);
            LotteryBettingService.QuickPickPreview preview = bettingService.previewQuickPickInput(reqVO.getContent());
            List<LotteryBettingService.QuickPickSelection> items = preview.items();
            int pageSize = 500;
            int pageCount = Math.max(1, (items.size() + pageSize - 1) / pageSize);
            int page = Math.min(value(reqVO.getPage(), 1), pageCount);
            int first = (page - 1) * pageSize;
            int end = Math.min(first + pageSize, items.size());
            return map("count", items.size(), "total", money(items.stream().map(LotteryBettingService.QuickPickSelection::amount)
                            .reduce(ZERO, BigDecimal::add)),
                    "page", page, "pageSize", pageSize,
                    "content", preview.content(), "amountPrefix", preview.amountPrefix(),
                    "unitAmount", preview.unitAmount(), "amountsInTenths", preview.amountsInTenths(),
                    "selections", items.subList(first, end).stream()
                            .map(LotteryBettingService.QuickPickSelection::selection).toList(),
                    "selectionsTruncated", items.size() > pageSize);
        });
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> processRoomMessage(LotteryRoomReqVO.Message reqVO) {
        return TenantUtils.execute(reqVO.getTenantId(), () -> {
            RoomAccess access = requireRoomAccess(reqVO);
            MemberDO member = access.member();
            lockOwnerFinance(member.getUserId());
            LotteryReqVO.IncomingMessage message = new LotteryReqVO.IncomingMessage();
            message.setMemberId(member.getId());
            message.setMemberName(member.getName());
            message.setPeriod(reqVO.getPeriod());
            message.setContent(reqVO.getContent());
            message.setChannel(access.channel());
            message.setExternalId(StrUtil.isBlank(reqVO.getExternalId()) ? null
                    : "room:" + access.mode() + ":" + member.getId() + ":" + reqVO.getExternalId());
            message.setSentAt(reqVO.getSentAt());
            return processIncomingMessageInternal(message, member.getName());
        });
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> placePlayerFollowBet(Long userId, String memberId, String period,
                                                     String content, String channel, String followId, String executionId) {
        MemberDO member = requireMember(memberId, userId);
        if (isAutoProxy(member) || !Set.of(CHANNEL_WEB_GROUP, CHANNEL_WEB_PRIVATE).contains(channel)) {
            throw exception(ROOM_CREDENTIAL_INVALID);
        }
        LotteryReqVO.PlaceBet bet = new LotteryReqVO.PlaceBet();
        bet.setMemberId(memberId);
        bet.setPeriod(period);
        bet.setContent(content);
        bet.setChannel(channel);
        bet.setExternalId("player-follow:" + executionId);
        try {
            return betResultMap(placeBetInternal(bet, member.getName(), TYPE_PLAYER, followId));
        } catch (LotteryMarketBalanceService.InsufficientBalanceException ex) {
            throw exception(MARKET_BALANCE_NOT_ENOUGH);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createRoomAmountRequest(LotteryRoomReqVO.Amount reqVO) {
        return TenantUtils.execute(reqVO.getTenantId(), () -> {
            RoomAccess access = requireRoomAccess(reqVO);
            MemberDO member = access.member();
            requireRoomOperation(member.getUserId(), access.channel());
            LotteryReqVO.Transfer transfer = new LotteryReqVO.Transfer();
            transfer.setType(reqVO.getType());
            transfer.setAmount(reqVO.getAmount());
            transfer.setRemark(reqVO.getRemark());
            if (isAutoProxy(member)) {
                return approveAutoProxyTransfer(member, transfer, "", access.channel(), null,
                        "自动托:" + member.getName());
            }
            return map("id", createAmountRequest(member.getId(), transfer));
        });
    }

    @Override
    public Map<String, Object> cancelRoomOrder(String orderId, LotteryRoomReqVO.Credential reqVO) {
        return TenantUtils.execute(reqVO.getTenantId(), () -> {
            RoomAccess access = requireRoomAccess(reqVO);
            MemberDO member = access.member();
            OrderDO roomOrder = orderMapper.selectById(orderId);
            if (roomOrder == null || !Objects.equals(roomOrder.getMemberId(), member.getId())) {
                throw exception(ROOM_CANCEL_NO_RECORD);
            }
            return new TransactionTemplate(transactionManager).execute(status -> {
                MemberDO current = requireRoomAccess(reqVO).member();
                CancelResult result = cancelOrderInternal(orderId, current.getId(), current.getName(), true);
                return cancelResultMap(result);
            });
        });
    }

    private RoomAccess requireRoomAccess(LotteryRoomReqVO.Credential reqVO) {
        MemberDO member = memberMapper.selectOne(new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getOpenId, reqVO.getOpenId()));
        if (member == null) throw exception(ROOM_CREDENTIAL_INVALID);
        if (enabled("enableFingerCheck", member.getUserId()) && StrUtil.isNotBlank(member.getFingerprint())
                && !Objects.equals(member.getFingerprint(), reqVO.getFp())) throw exception(ROOM_CREDENTIAL_INVALID);
        if (enabled("enableFingerCheck", member.getUserId()) && StrUtil.isBlank(member.getFingerprint()) && StrUtil.isNotBlank(reqVO.getFp())) {
            member.setFingerprint(reqVO.getFp());
            memberMapper.updateById(member);
        }
        LinkConfigDO links = ownerLinkConfig(member.getUserId());
        boolean groupEnabled = links == null || links.getGroupLinkEnabled() == null || bool(links.getGroupLinkEnabled());
        boolean privateEnabled = links != null && links.getPrivateLinkEnabled() != null && bool(links.getPrivateLinkEnabled());
        String defaultMode = links == null ? ROOM_MODE_GROUP : value(links.getDefaultRoomMode(), ROOM_MODE_GROUP);
        if (ROOM_MODE_GROUP.equals(defaultMode) && !groupEnabled) defaultMode = ROOM_MODE_PRIVATE;
        if (ROOM_MODE_PRIVATE.equals(defaultMode) && !privateEnabled) defaultMode = ROOM_MODE_GROUP;
        String roomMode = StrUtil.blankToDefault(reqVO.getRoomMode(), defaultMode);
        if (ROOM_MODE_GROUP.equals(roomMode) && !groupEnabled
                || ROOM_MODE_PRIVATE.equals(roomMode) && !privateEnabled) {
            throw exception(ROOM_MODE_DISABLED);
        }
        return new RoomAccess(member, roomMode);
    }

    private void requireRoomOperation(Long userId, String channel) {
        if (!roomOperationAvailable(userId, channel)) {
            throw exception(ROOM_CLOSED);
        }
    }

    private boolean roomOperationAvailable(Long userId, String channel) {
        return bool(requireState(userId).getRoomOpen())
                && (!CHANNEL_WEB_GROUP.equals(StrUtil.blankToDefault(channel, CHANNEL_WEB_GROUP))
                || enabled("pullEnable", userId));
    }

    private Map<String, Object> roomClosedReply(MemberDO member, LotteryReqVO.IncomingMessage reqVO) {
        String reply = robotReplyTemplate.roomClosed(member.getName());
        MessageDO message = saveCommandMessage(member, reqVO, "ROOM_CLOSED", reply);
        message.setStatus("已拒绝");
        message.setError(robotReplyTemplate.roomClosedReason());
        messageMapper.updateById(message);
        return map("messageId", message.getId(), "reply", reply, "commandType", "ROOM_CLOSED");
    }

    private Map<String, Object> periodClosedReply(MemberDO member, LotteryReqVO.IncomingMessage reqVO) {
        String reply = robotReplyTemplate.periodClosed(member.getName());
        MessageDO message = saveCommandMessage(member, reqVO, "PERIOD_CLOSED", reply);
        message.setStatus("已拒绝");
        message.setError("已结束");
        messageMapper.updateById(message);
        return map("messageId", message.getId(), "reply", reply, "commandType", "PERIOD_CLOSED");
    }

    private Map<String, Object> issueUnavailableReply(MemberDO member, LotteryReqVO.IncomingMessage reqVO) {
        String requestedPeriod = StrUtil.trim(reqVO.getPeriod());
        IssueDO issue = DataPermissionUtils.executeIgnore(() -> issueMapper.selectOne(
                new LambdaQueryWrapper<IssueDO>().eq(IssueDO::getUserId, member.getUserId())
                        .eq(StrUtil.isNotBlank(requestedPeriod), IssueDO::getPeriod, requestedPeriod)
                        .orderByDesc(IssueDO::getPeriod).last("LIMIT 1")));
        if (issue == null || !"OPEN".equals(issue.getStatus()) || issue.getOpenedAt() == null) {
            return periodClosedReply(member, reqVO);
        }
        if (issueFreshnessPolicy.isStale(issue)) return drawSourceStaleReply(member, reqVO);
        if (issueFreshnessPolicy.isBettingClosed(issue)) return periodClosedReply(member, reqVO);
        return null;
    }

    private Map<String, Object> drawSourceStaleReply(MemberDO member, LotteryReqVO.IncomingMessage reqVO) {
        String reply = robotReplyTemplate.drawSourceStale(member.getName());
        MessageDO message = saveCommandMessage(member, reqVO, "SOURCE_STALE", reply);
        message.setStatus("已拒绝");
        message.setError("开奖数据已过期");
        messageMapper.updateById(message);
        return map("messageId", message.getId(), "reply", reply, "commandType", "SOURCE_STALE");
    }

    private Map<String, Object> balanceNotEnoughReply(MemberDO member, LotteryReqVO.IncomingMessage reqVO) {
        BigDecimal required = requestedBetAmount(member, reqVO);
        String reply = robotReplyTemplate.balanceNotEnough(member.getName(), reqVO.getContent(), required,
                member.getBalance());
        MessageDO message = saveCommandMessage(member, reqVO, "BET_REJECTED", reply);
        message.setStatus("已拒绝");
        message.setError("余额不足");
        messageMapper.updateById(message);
        return map("messageId", message.getId(), "reply", reply, "commandType", "BET_REJECTED",
                "status", "失败");
    }

    private BigDecimal requestedBetAmount(MemberDO member, LotteryReqVO.IncomingMessage reqVO) {
        BigDecimal required = ZERO;
        try {
            int playType = value(requireConfig(member.getUserId()).getPlayType(), 2);
            required = money(bettingService.parseRoomCommands(reqVO.getContent(), getEffectiveOdds(member.getUserId()),
                            bet -> isPlayAllowed(playType, bet)).accepted().stream()
                    .flatMap(command -> command.items().stream())
                    .map(LotteryBettingService.ParsedBet::amount).reduce(ZERO, BigDecimal::add));
        } catch (ServiceException ignored) {
            // The original rejection is still authoritative; this best-effort calculation only enriches the reply.
        }
        return required;
    }

    private Map<String, Object> marketBalanceNotEnoughReply(MemberDO member, LotteryReqVO.IncomingMessage reqVO,
                                                             LotteryMarketBalanceService.InsufficientBalanceException ex) {
        String reply = robotReplyTemplate.marketBalanceNotEnough(member.getName(), ex.getRequiredAmount(),
                ex.getAvailableBalance());
        MessageDO message = saveCommandMessage(member, reqVO, "BET_REJECTED", reply);
        message.setStatus("已拒绝");
        message.setError("余额不足");
        messageMapper.updateById(message);
        return map("messageId", message.getId(), "reply", reply, "commandType", "BET_REJECTED",
                "status", "失败");
    }

    private Map<String, Object> betRejectedReply(MemberDO member, LotteryReqVO.IncomingMessage reqVO,
                                                  ServiceException ex) {
        String reason = playerFacingBetRejection(ex);
        String reply = BET_DUPLICATE_TOO_SOON.getCode().equals(ex.getCode())
                ? robotReplyTemplate.duplicateBetTooSoon(member.getName())
                : robotReplyTemplate.betRejected(member.getName(), reqVO.getContent(), reason);
        MessageDO message = saveCommandMessage(member, reqVO, "BET_REJECTED", reply);
        message.setStatus("已拒绝");
        message.setError(value(ex.getMessage(), reason));
        messageMapper.updateById(message);
        return map("messageId", message.getId(), "reply", reply, "commandType", "BET_REJECTED",
                "status", "失败");
    }

    private boolean isSafeBetRejection(ServiceException ex) {
        return Set.of(BET_CONTENT_INVALID.getCode(), BET_LIMIT_INVALID.getCode(), PLAY_TYPE_DISABLED.getCode(),
                BET_DUPLICATE_TOO_SOON.getCode(), BET_AMOUNT_ABOVE_MAX.getCode(),
                PRIVATE_BET_DISABLED.getCode(), INTEGRATION_NOT_READY.getCode(), MARKET_ORDER_UNAVAILABLE.getCode(),
                MARKET_CONFIG_REQUIRED.getCode(), MARKET_PLAY_UNSUPPORTED.getCode(), MARKET_WRITE_DISABLED.getCode(),
                MARKET_ACCOUNT_NOT_READY.getCode()).contains(ex.getCode());
    }

    private String playerFacingBetRejection(ServiceException ex) {
        if (BET_CONTENT_INVALID.getCode().equals(ex.getCode())) return "指令错误";
        if (BET_DUPLICATE_TOO_SOON.getCode().equals(ex.getCode())) return "相同号码间隔10秒再发";
        if (BET_AMOUNT_ABOVE_MAX.getCode().equals(ex.getCode())) return BET_AMOUNT_ABOVE_MAX.getMsg();
        if (BET_LIMIT_INVALID.getCode().equals(ex.getCode())) return "下注金额不符合玩法限额";
        if (PLAY_TYPE_DISABLED.getCode().equals(ex.getCode())) return "当前玩法未开启";
        if (PRIVATE_BET_DISABLED.getCode().equals(ex.getCode())) return "当前会员未开启私聊下注";
        if (INTEGRATION_NOT_READY.getCode().equals(ex.getCode())) return "当前渠道暂不可用";
        if (MARKET_PLAY_UNSUPPORTED.getCode().equals(ex.getCode())) return "当前玩法暂不可用";
        return "当前暂时无法下注，请联系管理员";
    }

    private boolean isMemberBalanceNotEnough(ServiceException ex) {
        return MEMBER_BALANCE_NOT_ENOUGH.getCode().equals(ex.getCode());
    }

    private boolean isPeriodClosed(ServiceException ex) {
        return ISSUE_NOT_OPEN.getCode().equals(ex.getCode())
                || PERIOD_ALREADY_SETTLED.getCode().equals(ex.getCode());
    }

    private void updateAmountRequestReply(AmountRecordDO record, MemberDO member) {
        String commandType = "上分".equals(record.getType()) ? "DEPOSIT_REQUEST" : "WITHDRAW_REQUEST";
        LocalDateTime createdAt = record.getCreateTime();
        MessageDO related = DataPermissionUtils.executeIgnore(() -> messageMapper.selectOne(
                new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, record.getUserId())
                        .eq(MessageDO::getMember, record.getMemberName())
                        .eq(MessageDO::getCommandType, commandType)
                        .ge(createdAt != null, MessageDO::getCreateTime,
                                createdAt == null ? null : createdAt.minusSeconds(10))
                        .le(createdAt != null, MessageDO::getCreateTime,
                                createdAt == null ? null : createdAt.plusSeconds(10))
                        .orderByDesc(MessageDO::getCreateTime).last("LIMIT 1")));
        if (related == null) {
            return;
        }
        related.setReply(roomDisplayText(robotReplyTemplate.amountAudited(record.getMemberName(), record.getType(),
                record.getAmount(), record.getStatus(), member.getBalance())));
        related.setStatus(record.getStatus());
        related.setProcessedAt(LocalDateTime.now());
        messageMapper.updateById(related);
    }

    private void requireTransferType(String type) {
        if (!Set.of("上分", "下分").contains(type)) {
            throw exception(RECORD_NOT_FOUND);
        }
    }

    private void requireIntegrationKey(String key) {
        if (!INTEGRATION_KEYS.contains(key)) {
            throw exception(RECORD_NOT_FOUND);
        }
    }

    private void publishIssueOpened(Long userId, String period) {
        eventPublisher.publishEvent(new LotteryIssueOpenedEvent(TenantContextHolder.getRequiredTenantId(), userId, period));
    }

    private boolean showDragonTigerInDrawImage(Long userId) {
        LotteryConfigDO config = findUserConfig(userId);
        int playType = config == null ? 2 : value(config.getPlayType(), 2);
        return playType == 1 || playType == 2;
    }

    private String drawHistoryImage(Long userId, String period) {
        List<DrawDO> history = DataPermissionUtils.executeIgnore(() -> drawMapper.selectList(
                new LambdaQueryWrapper<DrawDO>().eq(DrawDO::getUserId, userId)
                        .le(DrawDO::getPeriod, period).orderByDesc(DrawDO::getPeriod).last("LIMIT 40")))
                .stream().filter(item -> LotteryMarketSessionPolicy.isTradablePeriod(item.getPeriod())
                        && drawVerificationService.isTrusted(item.getResult())).limit(15).toList();
        if (history.isEmpty()) return "";
        Map<String, LocalDateTime> officialTimes = drawTimesFor(userId, history);
        return drawHistoryImageRenderer.render(history.stream().map(item -> {
            LocalDateTime time = item.getDrawTime() != null ? item.getDrawTime()
                    : officialTimes.getOrDefault(item.getPeriod(), item.getSettledAt());
            return new LotteryDrawHistoryImageRenderer.Row(item.getPeriod(),
                    time == null ? "--:--" : time.format(DateTimeFormatter.ofPattern("HH:mm")), item.getResult());
        }).toList(), showDragonTigerInDrawImage(userId));
    }

    private void ensureRoomDrawImages(Long userId, List<MessageDO> messages) {
        for (MessageDO message : messages) {
            if (!COMMAND_DRAW_RESULT.equals(message.getCommandType()) || userId == null) {
                continue;
            }
            String originalImage = message.getDrawImage();
            String image = StrUtil.isBlank(originalImage) ? drawHistoryImage(userId, message.getPeriod())
                    : LotteryDrawHistoryImageRenderer.completeSnapshot(originalImage);
            if (StrUtil.isNotBlank(image) && !Objects.equals(originalImage, image)) {
                DataPermissionUtils.executeIgnore(() -> messageMapper.update(null, new LambdaUpdateWrapper<MessageDO>()
                        .eq(MessageDO::getId, message.getId()).eq(MessageDO::getUserId, userId)
                        .isNull(originalImage == null, MessageDO::getDrawImage)
                        .eq(originalImage != null, MessageDO::getDrawImage, originalImage)
                        .set(MessageDO::getDrawImage, image)));
                message.setDrawImage(image);
            }
            String reply = roomRobotReply(message);
            if (!Objects.equals(message.getReply(), reply)) {
                DataPermissionUtils.executeIgnore(() -> messageMapper.update(null, new LambdaUpdateWrapper<MessageDO>()
                        .eq(MessageDO::getId, message.getId()).eq(MessageDO::getUserId, userId)
                        .isNull(message.getReply() == null, MessageDO::getReply)
                        .eq(message.getReply() != null, MessageDO::getReply, message.getReply())
                        .set(MessageDO::getReply, reply)));
                message.setReply(reply);
            }
        }
    }

    private void publishPayoutSummaryIfMissing(Long userId, String period, List<String> settlementReplies,
                                               BigDecimal totalPayout) {
        String externalId = "payout-summary:" + period;
        MessageDO existing = DataPermissionUtils.executeIgnore(() -> messageMapper.selectOne(
                new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, userId)
                        .eq(MessageDO::getExternalId, externalId).last("LIMIT 1")));
        if (existing != null) return;
        MessageDO payoutSummary = new MessageDO();
        payoutSummary.setChannel(CHANNEL_WEB_GROUP);
        payoutSummary.setMemberId(null);
        payoutSummary.setMember("");
        payoutSummary.setPeriod(period);
        payoutSummary.setContent("");
        payoutSummary.setStatus("已结算");
        payoutSummary.setExternalId(externalId);
        payoutSummary.setCommandType(COMMAND_PAYOUT_SUMMARY);
        payoutSummary.setMessageType(TYPE_PLAYER);
        payoutSummary.setReply(roomDisplayText(robotReplyTemplate.payoutSummary(settlementReplies, totalPayout)));
        payoutSummary.setProcessedAt(LocalDateTime.now());
        payoutSummary.setUserId(userId);
        messageMapper.insert(payoutSummary);
    }

    /** Persist the image with its draw message; existing messages are backfilled when read. */
    private void publishDrawResultMessage(Long userId, DrawDO draw) {
        if (draw == null || StrUtil.isBlank(draw.getPeriod()) || !drawVerificationService.isTrusted(draw.getResult())) {
            return;
        }
        String normalizedResult = draw.getResult().replaceAll("\\D", "");
        if (!normalizedResult.matches("\\d{5}")) {
            return;
        }
        String externalId = "draw-result:" + draw.getPeriod();
        MessageDO existing = DataPermissionUtils.executeIgnore(() -> messageMapper.selectOne(
                new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, userId)
                        .eq(MessageDO::getExternalId, externalId).last("LIMIT 1")));
        if (existing != null) {
            ensureRoomDrawImages(userId, List.of(existing));
            publishDailyClosingGreetingIfMissing(userId, draw.getPeriod(), existing.getCreateTime());
            return;
        }
        LotteryBettingService.DrawResult result = bettingService.deriveDraw(normalizedResult);
        MessageDO message = new MessageDO();
        message.setChannel(CHANNEL_WEB_GROUP);
        message.setMemberId(null);
        message.setMember("");
        message.setPeriod(draw.getPeriod());
        message.setContent(result.result());
        message.setStatus("已开奖");
        message.setExternalId(externalId);
        message.setError("");
        message.setCommandType(COMMAND_DRAW_RESULT);
        message.setMessageType(TYPE_PLAYER);
        message.setReply(robotReplyTemplate.drawResult(draw.getPeriod(), normalizedResult));
        message.setDrawImage(drawHistoryImage(userId, draw.getPeriod()));
        message.setProcessedAt(LocalDateTime.now());
        message.setCreateTime(draw.getSettledAt() == null ? LocalDateTime.now() : draw.getSettledAt());
        message.setUserId(userId);
        messageMapper.insert(message);
        publishDailyClosingGreetingIfMissing(userId, draw.getPeriod(), message.getCreateTime());
    }

    private void publishDailyClosingGreetingIfMissing(Long userId, String period, LocalDateTime drawMessageTime) {
        if (!LotteryMarketSessionPolicy.isLastDailyPeriod(period)) return;
        String externalId = "daily-closing-greeting:" + period;
        MessageDO existing = DataPermissionUtils.executeIgnore(() -> messageMapper.selectOne(
                new LambdaQueryWrapper<MessageDO>().eq(MessageDO::getUserId, userId)
                        .eq(MessageDO::getExternalId, externalId).last("LIMIT 1")));
        if (existing != null) return;
        MessageDO greeting = new MessageDO();
        greeting.setUserId(userId);
        greeting.setChannel(CHANNEL_WEB_GROUP);
        greeting.setMemberId(null);
        greeting.setMember("");
        greeting.setPeriod(period);
        greeting.setContent("");
        greeting.setStatus("已发送");
        greeting.setExternalId(externalId);
        greeting.setError("");
        greeting.setCommandType(COMMAND_DAILY_CLOSING_GREETING);
        greeting.setMessageType(TYPE_PLAYER);
        greeting.setReply(robotReplyTemplate.dailyClosingGreeting());
        greeting.setProcessedAt(LocalDateTime.now());
        greeting.setCreateTime((drawMessageTime == null ? LocalDateTime.now() : drawMessageTime).plusSeconds(1));
        try {
            messageMapper.insert(greeting);
        } catch (DuplicateKeyException ignored) {
            // Another instance already published the same owner's greeting for this period.
        }
    }

    private SystemStateDO lockOwnerFinance(Long userId) {
        requireState(userId);
        SystemStateDO locked = DataPermissionUtils.executeIgnore(() -> systemStateMapper.selectOne(
                new LambdaQueryWrapper<SystemStateDO>().eq(SystemStateDO::getUserId, userId)
                        .last("LIMIT 1 FOR UPDATE")));
        if (locked == null) {
            throw exception(BET_STATE_CHANGED);
        }
        return locked;
    }

    private String flowReply(MemberDO member) {
        BigDecimal total = money(value(member.getTotalBet(), ZERO).max(ZERO));
        BigDecimal dragon = ZERO;
        if (total.signum() > 0 && enabled("dragonTigerSeparateRebate", member.getUserId())) {
            LambdaQueryWrapper<OrderDO> query = new LambdaQueryWrapper<OrderDO>()
                    .eq(OrderDO::getUserId, member.getUserId())
                    .eq(OrderDO::getMemberId, member.getId())
                    .in(OrderDO::getStatus, "未开奖", "已中奖", "未中奖")
                    .and(order -> order.isNull(OrderDO::getOrderType)
                            .or().ne(OrderDO::getOrderType, TYPE_AUTO_PROXY));
            if (member.getFlowClearedAt() != null) {
                query.ge(OrderDO::getCreateTime, member.getFlowClearedAt());
            }
            List<OrderDO> orders = DataPermissionUtils.executeIgnore(() -> orderMapper.selectList(query));
            dragon = aggregateFlowBetTotals(member.getUserId(), orders, true).dragonBet().min(total);
        }
        return robotReplyTemplate.flow(member.getName(), total, total.subtract(dragon), dragon);
    }

    private String flowRebateReply(MemberDO member, String actor) {
        Long userId = member.getUserId();
        boolean separateDragon = enabled("dragonTigerSeparateRebate", userId);
        LotteryRebateCalculator.RebateResult rebate = calculateMemberRebate(member, separateDragon, true, true);
        BigDecimal pending = rebate.pendingNormalBet().add(rebate.pendingDragonBet());
        if (pending.signum() > 0) {
            MemberDO puller = null;
            if (StrUtil.isNotBlank(member.getPartner()) && !"无".equals(member.getPartner())) {
                puller = DataPermissionUtils.executeIgnore(() -> memberMapper.selectOne(
                        new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getUserId, userId)
                                .eq(MemberDO::getName, member.getPartner()).eq(MemberDO::getTag, "拉手")
                                .last("LIMIT 1 FOR UPDATE")));
            }
            BigDecimal pullerAmount = puller == null || Objects.equals(puller.getId(), member.getId())
                    ? ZERO : rebate.partnerTotalAmount();
            RebateRecordDO record = new RebateRecordDO();
            record.setId(id());
            record.setMemberId(member.getId());
            record.setNormalBet(rebate.pendingNormalBet());
            record.setDragonBet(rebate.pendingDragonBet());
            record.setNormalAmount(rebate.normalAmount());
            record.setDragonAmount(rebate.dragonAmount());
            record.setPartnerMemberId(pullerAmount.signum() > 0 ? puller.getId() : null);
            record.setPartnerNormalAmount(pullerAmount.signum() > 0 ? rebate.partnerNormalAmount() : ZERO);
            record.setPartnerDragonAmount(pullerAmount.signum() > 0 ? rebate.partnerDragonAmount() : ZERO);
            record.setPartnerTotalAmount(pullerAmount);
            record.setTotalAmount(rebate.totalAmount().add(pullerAmount));
            record.setUserId(userId);
            rebateRecordMapper.insert(record);
            if (rebate.totalAmount().signum() > 0) {
                String remark = "普通 " + rebate.normalAmount() + " / 龙虎 " + rebate.dragonAmount();
                balanceLedgerService.change(member, rebate.totalAmount(), LotteryBalanceLedgerService.REBATE,
                        record.getId(), actor, remark);
                insertRebateAmountRecord(record.getId(), member, rebate.totalAmount(), remark, actor);
            }
            if (pullerAmount.signum() > 0) {
                String remark = "拉手返水，来源 " + member.getName() + "：普通 " + rebate.partnerNormalAmount()
                        + " / 龙虎 " + rebate.partnerDragonAmount();
                String amountRecordId = id();
                balanceLedgerService.change(puller, pullerAmount, LotteryBalanceLedgerService.REBATE,
                        amountRecordId, actor, remark);
                insertRebateAmountRecord(amountRecordId, puller, pullerAmount, remark, actor);
            }
        }
        return robotReplyTemplate.flowRebate(member.getName(), rebate.pendingNormalBet(),
                rebate.pendingDragonBet(), rebate.normalAmount(), rebate.dragonAmount(), member.getBalance());
    }

    private LotteryRebateCalculator.RebateResult calculateMemberRebate(MemberDO member,
                                                                         boolean separateDragonRebate,
                                                                         boolean lockRecords,
                                                                         boolean cacheLegacyTotals) {
        LambdaQueryWrapper<OrderDO> orderQuery = new LambdaQueryWrapper<OrderDO>()
                .eq(OrderDO::getUserId, member.getUserId())
                .eq(OrderDO::getMemberId, member.getId())
                .in(OrderDO::getStatus, "已中奖", "未中奖")
                .and(query -> query.isNull(OrderDO::getOrderType)
                        .or().ne(OrderDO::getOrderType, TYPE_AUTO_PROXY));
        if (member.getFlowClearedAt() != null) {
            LocalDateTime clearedAt = member.getFlowClearedAt();
            orderQuery.and(query -> query.ge(OrderDO::getSettledAt, clearedAt)
                    .or(legacy -> legacy.isNull(OrderDO::getSettledAt)
                            .ge(OrderDO::getCreateTime, clearedAt)));
        }
        List<OrderDO> orders = DataPermissionUtils.executeIgnore(() -> orderMapper.selectList(orderQuery));

        LambdaQueryWrapper<RebateRecordDO> recordQuery = new LambdaQueryWrapper<RebateRecordDO>()
                .eq(RebateRecordDO::getUserId, member.getUserId())
                .eq(RebateRecordDO::getMemberId, member.getId());
        if (member.getFlowClearedAt() != null) {
            recordQuery.ge(RebateRecordDO::getCreateTime, member.getFlowClearedAt());
        }
        if (lockRecords) recordQuery.last("FOR UPDATE");
        List<RebateRecordDO> records = DataPermissionUtils.executeIgnore(
                () -> rebateRecordMapper.selectList(recordQuery));
        if (!separateDragonRebate) {
            return rebateCalculator.calculate(member, orders, Map.of(), records, false);
        }
        FlowBetTotals totals = aggregateFlowBetTotals(member.getUserId(), orders, cacheLegacyTotals);
        return rebateCalculator.calculateFromTotals(member, totals.normalBet(), totals.dragonBet(), records);
    }

    /**
     * Aggregates separate normal/dragon flow with bounded memory. Legacy compact snapshots are read in very small
     * batches and reduced one row at a time instead of expanding every historical selection into BetItemDO objects.
     */
    private FlowBetTotals aggregateFlowBetTotals(Long userId, List<OrderDO> orders, boolean cacheLegacyTotals) {
        BigDecimal normalBet = ZERO;
        BigDecimal dragonBet = ZERO;
        List<OrderDO> legacyOrders = new ArrayList<>();
        for (OrderDO order : orders) {
            if (order.getNormalBetAmount() == null || order.getDragonBetAmount() == null) {
                legacyOrders.add(order);
                continue;
            }
            normalBet = normalBet.add(order.getNormalBetAmount());
            dragonBet = dragonBet.add(order.getDragonBetAmount());
        }
        for (int from = 0; from < legacyOrders.size(); from += REBATE_SNAPSHOT_BATCH_SIZE) {
            List<OrderDO> batch = legacyOrders.subList(from,
                    Math.min(from + REBATE_SNAPSHOT_BATCH_SIZE, legacyOrders.size()));
            List<String> orderIds = batch.stream().map(OrderDO::getId).toList();
            List<BetItemDO> storedItems = DataPermissionUtils.executeIgnore(() -> betItemMapper.selectList(
                    new LambdaQueryWrapper<BetItemDO>().eq(BetItemDO::getUserId, userId)
                            .in(BetItemDO::getOrderId, orderIds)));
            Map<String, FlowBetTotals> totalsByOrder = new HashMap<>();
            for (BetItemDO item : storedItems) {
                totalsByOrder.merge(item.getOrderId(), flowBetTotals(item), FlowBetTotals::add);
            }
            for (OrderDO order : batch) {
                FlowBetTotals totals = totalsByOrder.getOrDefault(order.getId(), FlowBetTotals.ZERO);
                normalBet = normalBet.add(totals.normalBet());
                dragonBet = dragonBet.add(totals.dragonBet());
                order.setNormalBetAmount(money(totals.normalBet()));
                order.setDragonBetAmount(money(totals.dragonBet()));
                if (cacheLegacyTotals) {
                    DataPermissionUtils.executeIgnore(() -> orderMapper.update(null,
                            new LambdaUpdateWrapper<OrderDO>().eq(OrderDO::getId, order.getId())
                                    .eq(OrderDO::getUserId, userId)
                                    .set(OrderDO::getNormalBetAmount, order.getNormalBetAmount())
                                    .set(OrderDO::getDragonBetAmount, order.getDragonBetAmount())));
                }
            }
        }
        return new FlowBetTotals(money(normalBet), money(dragonBet));
    }

    private FlowBetTotals flowBetTotals(BetItemDO item) {
        if (!isCompactSnapshot(item)) {
            return "龙虎".equals(item.getPlay())
                    ? new FlowBetTotals(ZERO, money(item.getAmount()))
                    : new FlowBetTotals(money(item.getAmount()), ZERO);
        }
        try {
            JSONObject snapshot = JSONUtil.parseObj(item.getSnapshotJson());
            BigDecimal cachedNormal = snapshot.getBigDecimal("normalBetAmount");
            BigDecimal cachedDragon = snapshot.getBigDecimal("dragonBetAmount");
            if (cachedNormal != null && cachedDragon != null) {
                return new FlowBetTotals(money(cachedNormal), money(cachedDragon));
            }
            BigDecimal normalBet = ZERO;
            BigDecimal dragonBet = ZERO;
            JSONArray values = snapshot.getJSONArray("items");
            if (values == null) throw exception(BET_CONTENT_INVALID);
            for (Object value : values) {
                JSONObject parsed = JSONUtil.parseObj(value);
                BigDecimal amount = parsed.getBigDecimal("amount");
                if (amount == null) throw exception(BET_CONTENT_INVALID);
                if ("龙虎".equals(parsed.getStr("play"))) {
                    dragonBet = dragonBet.add(amount);
                } else {
                    normalBet = normalBet.add(amount);
                }
            }
            return new FlowBetTotals(money(normalBet), money(dragonBet));
        } catch (ServiceException serviceException) {
            throw serviceException;
        } catch (RuntimeException parseException) {
            LOGGER.error("Lucky5 compact bet flow snapshot is invalid: orderId={}, itemId={}",
                    item.getOrderId(), item.getId(), parseException);
            throw exception(BET_CONTENT_INVALID);
        }
    }

    private record FlowBetTotals(BigDecimal normalBet, BigDecimal dragonBet) {
        private static final FlowBetTotals ZERO = new FlowBetTotals(LotteryServiceImpl.ZERO,
                LotteryServiceImpl.ZERO);

        private FlowBetTotals add(FlowBetTotals other) {
            return new FlowBetTotals(normalBet.add(other.normalBet), dragonBet.add(other.dragonBet));
        }
    }

    private MessageDO saveCommandMessage(MemberDO member, LotteryReqVO.IncomingMessage reqVO, String type, String reply) {
        MessageDO message = new MessageDO();
        message.setChannel(reqVO.getChannel());
        message.setMemberId(member.getId());
        message.setMember(member.getName());
        message.setPeriod(value(reqVO.getPeriod(), ""));
        message.setContent(reqVO.getContent());
        message.setStatus("已处理");
        message.setExternalId(reqVO.getExternalId());
        message.setError("");
        message.setCommandType(type);
        message.setMessageType(isAutoProxy(member) ? TYPE_AUTO_PROXY : TYPE_PLAYER);
        message.setReply("BET_REJECTED".equals(type) ? reply : roomDisplayText(reply));
        message.setProcessedAt(LocalDateTime.now());
        message.setCreateTime(roomMessageCreateTime(reqVO.getSentAt()));
        message.setUserId(member.getUserId());
        messageMapper.insert(message);
        return message;
    }

    private List<IssueTransitionDO> roomIssueTransitions(Long userId, String toStatus) {
        return DataPermissionUtils.executeIgnore(() -> issueTransitionMapper.selectList(
                new LambdaQueryWrapper<IssueTransitionDO>().eq(IssueTransitionDO::getUserId, userId)
                        .eq(IssueTransitionDO::getToStatus, toStatus)
                        .orderByDesc(IssueTransitionDO::getCreateTime).last("LIMIT 60")));
    }

    private List<IssueTransitionDO> mergeIssueTransitions(List<IssueTransitionDO> first,
                                                           List<IssueTransitionDO> second, int limit) {
        return java.util.stream.Stream.concat(first.stream(), second.stream())
                .collect(Collectors.toMap(IssueTransitionDO::getId, Function.identity(), (left, ignored) -> left))
                .values().stream().sorted(Comparator.comparing(IssueTransitionDO::getCreateTime).reversed())
                .limit(limit).toList();
    }

    /**
     * A room message belongs to the moment the member pressed send, not the later moment an
     * asynchronous parser or market request finishes. Keep malformed or wildly skewed clocks
     * from arbitrarily reordering the shared room history.
     */
    private LocalDateTime roomMessageCreateTime(Long sentAt) {
        if (sentAt == null || sentAt <= 0) return null;
        try {
            LocalDateTime candidate = LocalDateTime.ofInstant(Instant.ofEpochMilli(sentAt), ZoneId.systemDefault());
            LocalDateTime now = LocalDateTime.now();
            return candidate.isBefore(now.minus(ROOM_CLIENT_TIME_TOLERANCE))
                    || candidate.isAfter(now.plus(ROOM_CLIENT_TIME_TOLERANCE)) ? null : candidate;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private MemberDO findMemberByName(String name) {
        if (StrUtil.isBlank(name)) return null;
        Long userId = Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID);
        return DataPermissionUtils.executeIgnore(() -> memberMapper.selectOne(new LambdaQueryWrapper<MemberDO>()
                .eq(MemberDO::getUserId, userId)
                .and(wrapper -> wrapper.eq(MemberDO::getName, name).or().eq(MemberDO::getExternalNickname, name))
                .last("LIMIT 1")));
    }

    private BetResult existingBetResult(MessageDO message, MemberDO member) {
        OrderDO order = DataPermissionUtils.executeIgnore(() -> orderMapper.selectOne(new LambdaQueryWrapper<OrderDO>()
                .eq(OrderDO::getUserId, member.getUserId()).eq(OrderDO::getId, message.getOrderId())));
        if (order == null) throw exception(EXTERNAL_MESSAGE_EXISTS);
        List<BetItemDO> items = DataPermissionUtils.executeIgnore(() -> betItemMapper.selectList(
                new LambdaQueryWrapper<BetItemDO>().eq(BetItemDO::getUserId, member.getUserId())
                        .eq(BetItemDO::getOrderId, order.getId())));
        List<LotteryBettingService.ParsedBet> parsed = expandCompactSnapshotItems(items).stream().map(item -> new LotteryBettingService.ParsedBet(
                item.getPlay(), item.getSelection(), item.getAmount(), item.getOdds())).toList();
        return new BetResult(message.getId(), order.getId(), member.getName(), order.getPeriod(), money(order.getAmount()),
                money(member.getBalance()), parsed.size(), value(order.getPeriodSequence(), 0), parsed,
                order.getStatus(), order.getDeliveryMode(), order.getMarketStatus(), true, message.getReply());
    }

    private Map<String, Object> betResultMap(BetResult result) {
        return map("duplicate", result.duplicate(), "messageId", result.messageId(), "orderId", result.orderId(),
                "member", result.member(), "period", result.period(), "amount", result.amount(), "balance", result.balance(),
                "itemCount", result.itemCount(), "periodSequence", result.periodSequence(), "status", result.status(),
                "deliveryMode", result.deliveryMode(), "marketStatus", result.marketStatus(), "reply", result.reply(),
                "items", result.items().stream().limit(20).map(item -> map("play", item.play(),
                        "selection", item.selection(), "amount", item.amount(), "odds", item.odds())).toList());
    }

    private Map<String, Object> cancelResultMap(CancelResult result) {
        return map("id", result.id(), "status", result.status(), "refunded", result.refunded());
    }

    private String periodSuffix(String period) {
        if (period == null) return "";
        return period.length() <= 3 ? period : period.substring(period.length() - 3);
    }

    private String balanceBusinessLabel(String type) {
        return switch (value(type, "")) {
            case LotteryBalanceLedgerService.OPENING_BALANCE -> "初始积分";
            case LotteryBalanceLedgerService.MANUAL_ADJUSTMENT -> "人工调整";
            case LotteryBalanceLedgerService.DEPOSIT -> "上分";
            case LotteryBalanceLedgerService.WITHDRAW -> "下分";
            case LotteryBalanceLedgerService.BET_DEBIT -> "下注扣款";
            case LotteryBalanceLedgerService.BET_REFUND -> "退码退款";
            case LotteryBalanceLedgerService.PAYOUT -> "开奖派奖";
            case LotteryBalanceLedgerService.REBATE -> "返水";
            default -> value(type, "未知");
        };
    }

    private List<Map<String, Object>> calculatePeriodChima(List<OrderDO> orders, List<MemberDO> members,
                                                            SystemStateDO state, boolean bossMode) {
        LocalDateTime clearedAt = state == null ? null : state.getChimaClearedAt();
        List<LotteryChimaCalculator.PeriodChima> values;
        if (bossMode) {
            values = chimaCalculator.calculate(orders, members, clearedAt, true);
        } else {
            List<String> orderIds = orders.stream().map(OrderDO::getId).toList();
            List<MarketRouteItemDO> routes = orderIds.isEmpty() ? List.of() : marketRouteItemMapper.selectList(
                    new LambdaQueryWrapper<MarketRouteItemDO>().in(MarketRouteItemDO::getOrderId, orderIds));
            values = chimaCalculator.calculateRoutes(orders, members, routes, clearedAt);
        }
        return values.stream()
                .map(item -> map("periods", item.period(), "fakeAmount", item.fakeAmount(),
                        "totalWin", item.totalWin(), "net", item.net())).toList();
    }

    private LotteryConfigDO requireConfig() {
        return requireConfig(Objects.requireNonNullElse(SecurityFrameworkUtils.getLoginUserId(), DEFAULT_OWNER_USER_ID));
    }

    private LotteryConfigDO requireConfig(Long userId) {
        LotteryConfigDO item = findUserConfig(userId);
        if (item != null) return item;
        item = new LotteryConfigDO();
        item.setUserId(userId);
        lotteryConfigMapper.insert(item);
        return lotteryConfigMapper.selectById(item.getId());
    }

    private LotteryConfigDO findUserConfig(Long userId) {
        if (userId == null) return null;
        return lotteryConfigMapper.selectOne(new LambdaQueryWrapper<LotteryConfigDO>()
                .eq(LotteryConfigDO::getUserId, userId).last("LIMIT 1"));
    }

    private boolean lockActiveOwnerConfiguration(Long userId) {
        return DataPermissionUtils.executeIgnore(() -> lotteryConfigMapper.lockActiveOwner(
                TenantContextHolder.getRequiredTenantId(), userId)) != null;
    }

    private MarketConnectionDO findUserMarket(Long userId) {
        if (userId == null) return null;
        return marketConnectionMapper.selectOne(new LambdaQueryWrapper<MarketConnectionDO>()
                .eq(MarketConnectionDO::getUserId, userId).last("LIMIT 1"));
    }

    private void requireRealMarketReady(Long userId, LotteryConfigDO config) {
        requireRealMarketReady(userId, config, false);
    }

    private void requireRealMarketReady(Long userId, LotteryConfigDO config, boolean roomStart) {
        if (config == null || StrUtil.isBlank(config.getUpstreamUrl()) || StrUtil.isBlank(config.getUpstreamAccount())
                || StrUtil.isBlank(config.getMarketPasswordEncrypted())) {
            throw exception(MARKET_CONFIG_REQUIRED);
        }
        if (!marketOrderClient.isRealWritesEnabled()) throw exception(MARKET_WRITE_DISABLED);
        MarketConnectionDO connection = DataPermissionUtils.executeIgnore(() -> findUserMarket(userId));
        if (connection == null || !"已连接".equals(connection.getStatus())) {
            throw exception(roomStart ? MARKET_ROOM_START_NOT_READY : MARKET_ACCOUNT_NOT_READY);
        }
    }

    private List<OddDO> getEffectiveOdds(Long userId) {
        Long ownerUserId = Objects.requireNonNullElse(userId, DEFAULT_OWNER_USER_ID);
        List<OddDO> result = DataPermissionUtils.executeIgnore(() -> oddMapper.selectList(
                new LambdaQueryWrapper<OddDO>().eq(OddDO::getUserId, ownerUserId).orderByAsc(OddDO::getId)));
        if (!result.isEmpty() || Objects.equals(ownerUserId, DEFAULT_OWNER_USER_ID)) return result;
        return DataPermissionUtils.executeIgnore(() -> oddMapper.selectList(
                new LambdaQueryWrapper<OddDO>().eq(OddDO::getUserId, DEFAULT_OWNER_USER_ID)
                        .orderByAsc(OddDO::getId)));
    }

    private List<QuickCommandDO> getEffectiveQuickCommands(Long userId, boolean enabledOnly) {
        Long ownerUserId = Objects.requireNonNullElse(userId, DEFAULT_OWNER_USER_ID);
        List<QuickCommandDO> result = findQuickCommands(ownerUserId, enabledOnly);
        if (!result.isEmpty() || Objects.equals(ownerUserId, DEFAULT_OWNER_USER_ID)) return result;
        return findQuickCommands(DEFAULT_OWNER_USER_ID, enabledOnly);
    }

    private List<QuickCommandDO> findQuickCommands(Long userId, boolean enabledOnly) {
        return DataPermissionUtils.executeIgnore(() -> quickCommandMapper.selectList(
                new LambdaQueryWrapper<QuickCommandDO>().eq(QuickCommandDO::getUserId, userId)
                        .eq(enabledOnly, QuickCommandDO::getEnabled, true)
                        .orderByAsc(QuickCommandDO::getSort).orderByAsc(QuickCommandDO::getId)));
    }

    private SystemStateDO requireState() {
        SystemStateDO item = first(systemStateMapper.selectList(null));
        if (item != null) return item;
        item = new SystemStateDO();
        item.setOperatorUsername(loginName());
        item.setExpireAt(LocalDateTime.of(2099, 12, 31, 23, 59, 59));
        item.setRoomOpen(false);
        item.setOnline(0);
        systemStateMapper.insert(item);
        return item;
    }

    private SystemStateDO requireState(Long userId) {
        SystemStateDO item = DataPermissionUtils.executeIgnore(() -> systemStateMapper.selectOne(
                new LambdaQueryWrapper<SystemStateDO>().eq(SystemStateDO::getUserId, userId).last("LIMIT 1")));
        if (item != null) return item;
        if (DataPermissionUtils.executeIgnore(() -> adminUserService.getUser(userId)) == null) {
            throw exception(ROOM_CLOSED);
        }
        item = new SystemStateDO();
        item.setUserId(userId);
        item.setOperatorUsername(String.valueOf(userId));
        item.setExpireAt(LocalDateTime.of(2099, 12, 31, 23, 59, 59));
        item.setRoomOpen(false);
        item.setOnline(0);
        systemStateMapper.insert(item);
        return item;
    }

    private MemberDO requireMember(String id) {
        MemberDO member = memberMapper.selectById(id);
        if (member == null) throw exception(MEMBER_NOT_FOUND);
        return member;
    }

    private MemberDO requireMember(String id, Long userId) {
        MemberDO member = DataPermissionUtils.executeIgnore(() -> memberMapper.selectOne(
                new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getId, id).eq(MemberDO::getUserId, userId)));
        if (member == null) throw exception(MEMBER_NOT_FOUND);
        return member;
    }

    private LotteryReqVO.Settle settleRequest(String result) {
        LotteryReqVO.Settle reqVO = new LotteryReqVO.Settle();
        reqVO.setResult(result);
        reqVO.setReason("补跑已确认的API开奖");
        return reqVO;
    }

    private String normalizeFiveDigitDraw(String raw) {
        String normalized = raw == null ? "" : raw.replaceAll("[,，\\s]", "");
        if (!normalized.matches("\\d{5}")) throw exception(DRAW_RESULT_INVALID);
        return normalized;
    }

    private boolean enabled(String key) {
        SwitchSettingDO setting = switchSettingMapper.selectOne(new LambdaQueryWrapper<SwitchSettingDO>()
                .eq(SwitchSettingDO::getSettingKey, key));
        return setting != null && bool(setting.getEnabled());
    }

    private boolean enabled(String key, Long userId) {
        SwitchSettingDO setting = DataPermissionUtils.executeIgnore(() -> switchSettingMapper.selectOne(
                new LambdaQueryWrapper<SwitchSettingDO>().eq(SwitchSettingDO::getUserId, userId)
                        .eq(SwitchSettingDO::getSettingKey, key)));
        return setting != null && bool(setting.getEnabled());
    }

    private void transitionIssue(IssueDO issue, String target, String source) {
        transitionIssue(issue, target, source, Map.of());
    }

    private void transitionIssue(IssueDO issue, String target, String source, Map<String, Object> detail) {
        String old = issue.getStatus();
        if (Objects.equals(old, target)) return;
        IssueTransitionDO transition = new IssueTransitionDO();
        transition.setPeriod(issue.getPeriod());
        transition.setFromStatus(value(old, ""));
        transition.setToStatus(target);
        transition.setSource(source);
        transition.setDetail(JSONUtil.toJsonStr(detail == null ? Map.of() : detail));
        transition.setUserId(issue.getUserId());
        issueTransitionMapper.insert(transition);
        issue.setStatus(target);
    }

    private Map<String, Object> issueMap(IssueDO item) {
        return map("period", item.getPeriod(), "status", item.getStatus(), "marketStatus", item.getMarketStatus(),
                "remainingSeconds", value(item.getRemainingSeconds(), 0), "serverTime", date(item.getServerTime()),
                "nextPeriod", value(item.getNextPeriod(), ""), "drawTime", date(item.getDrawTime()),
                "result", value(item.getResult(), ""),
                "drawConfirmations", value(item.getDrawConfirmations(), 0), "drawFirstSeenAt", date(item.getDrawFirstSeenAt()),
                "source", value(item.getSource(), ""), "error", value(item.getError(), ""), "updatedAt", date(item.getUpdateTime()));
    }

    private Map<String, Object> issueTransitionMap(IssueTransitionDO item) {
        return map("id", item.getId(), "period", item.getPeriod(), "fromStatus", item.getFromStatus(),
                "toStatus", item.getToStatus(), "source", item.getSource(), "detail", item.getDetail(),
                "createdAt", date(item.getCreateTime()));
    }

    private Map<String, String> linkPayload(MemberDO member, String origin) {
        LotteryPlayerLinkDomainPool.SelectedBases bases = playerLinkDomainPool.select(origin);
        String tenantId = String.valueOf(TenantContextHolder.getRequiredTenantId());
        // All current player entrances are group rooms. Do not let an old configuration revive private links.
        String roomPath = "/g/" + member.getOpenId() + "?tenantId=" + tenantId;
        String groupUrl = bases.originalBase() + roomPath;
        String shortUrl = bases.shortBase() + "/k/" + member.getShortLinkCode();
        String link5Url = bases.link5Base() + roomPath;
        Map<String, String> result = new LinkedHashMap<>();
        result.put("roomUrl", groupUrl);
        result.put("longUrl", groupUrl);
        result.put("shortUrl", shortUrl);
        result.put("link5Url", link5Url);
        result.put("qrText", groupUrl);
        result.put("groupUrl", groupUrl);
        result.put("privateUrl", "");
        result.put("defaultMode", ROOM_MODE_GROUP);
        result.put("openId", member.getOpenId());
        return result;
    }

    private String nextShortLinkCode() {
        for (int attempt = 0; attempt < 20; attempt++) {
            String code = RandomUtil.randomString(SHORT_LINK_ALPHABET, SHORT_LINK_LENGTH);
            Long count = DataPermissionUtils.executeIgnore(() -> memberMapper.selectCount(
                    new LambdaQueryWrapper<MemberDO>().eq(MemberDO::getShortLinkCode, code)));
            if (count == null || count == 0) {
                return code;
            }
        }
        throw new IllegalStateException("Unable to allocate a unique member short link");
    }

    private LinkConfigDO ownerLinkConfig(Long userId) {
        return DataPermissionUtils.executeIgnore(() -> linkConfigMapper.selectOne(
                new LambdaQueryWrapper<LinkConfigDO>().eq(LinkConfigDO::getUserId, userId).last("LIMIT 1")));
    }

    private void log(String member, String action) {
        logAs(loginName(), member, action);
    }

    private void log(Long userId, String member, String action) {
        logAs(userId, loginName(), member, action);
    }

    private void logAs(String operator, String member, String action) {
        logAs(SecurityFrameworkUtils.getLoginUserId(), operator, member, action);
    }

    private void logAs(Long userId, String operator, String member, String action) {
        OperationLogDO item = new OperationLogDO();
        item.setUserId(Objects.requireNonNullElse(userId, DEFAULT_OWNER_USER_ID));
        item.setOperator(value(operator, "system"));
        item.setMember(value(member, "-"));
        item.setAction(action);
        operationLogMapper.insert(item);
    }

    private void verifyCurrentPassword(String password) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        AdminUserDO user = userId == null ? null : adminUserService.getUser(userId);
        if (user == null || StrUtil.isBlank(password) || !adminUserService.isPasswordMatch(password, user.getPassword())) {
            throw exception(PASSWORD_INVALID);
        }
    }

    private String loginName() {
        String nickname = SecurityFrameworkUtils.getLoginUserNickname();
        if (StrUtil.isNotBlank(nickname)) return nickname;
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        return userId == null ? "system" : String.valueOf(userId);
    }

    private boolean has(String permission) {
        return securityFrameworkService.hasPermission(permission);
    }

    private boolean hasAny(String... permissions) {
        return securityFrameworkService.hasAnyPermissions(permissions);
    }

    private String id() {
        return IdUtil.fastSimpleUUID();
    }

    private int randomPlayerAvatar() {
        return LotteryMemberAvatar.randomAvatar();
    }

    private String playerAvatarPath(int avatar) {
        return LotteryMemberAvatar.path(avatar);
    }

    private String detailId() {
        String timestamp = Long.toHexString(System.currentTimeMillis());
        return "0".repeat(Math.max(0, 12 - timestamp.length())) + timestamp + IdUtil.fastSimpleUUID();
    }

    private BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal decimalValue(Object value) {
        if (value == null) return ZERO;
        if (value instanceof BigDecimal decimal) return decimal;
        return new BigDecimal(String.valueOf(value));
    }

    private String date(LocalDateTime value) {
        return value == null ? "" : DATE_FORMAT.format(value);
    }

    private String memberType(MemberDO member) {
        if (MEMBER_BOT.equalsIgnoreCase(value(member.getMemberType(), "")) || bool(member.getAutoProxy())) {
            return MEMBER_BOT;
        }
        return MEMBER_REAL;
    }

    private boolean isAutoProxy(MemberDO member) {
        return member != null && MEMBER_BOT.equals(memberType(member));
    }

    private boolean isAutoProxyOrder(OrderDO order) {
        return order != null && (TYPE_AUTO_PROXY.equals(value(order.getOrderType(), TYPE_PLAYER))
                || "自动托".equals(order.getSource()));
    }

    private void touchMemberPresence(MemberDO member) {
        if (member == null || isAutoProxy(member)) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        if (member.getLastSeenAt() != null
                && !member.getLastSeenAt().isBefore(now.minus(MEMBER_HEARTBEAT_WRITE_INTERVAL))) {
            return;
        }
        DataPermissionUtils.executeIgnore(() -> memberMapper.update(null, new LambdaUpdateWrapper<MemberDO>()
                .eq(MemberDO::getUserId, member.getUserId())
                .eq(MemberDO::getId, member.getId())
                .set(MemberDO::getLastSeenAt, now)
                .set(MemberDO::getStatus, "在线")));
        member.setLastSeenAt(now);
        member.setStatus("在线");
    }

    private boolean isMemberOnline(MemberDO member, LocalDateTime cutoff) {
        return member != null && member.getLastSeenAt() != null && !member.getLastSeenAt().isBefore(cutoff);
    }

    static boolean shouldPublishSettlementArtifacts(String actor, boolean hasOrders, LocalDateTime openedAt) {
        return !"system".equals(actor) || hasOrders || openedAt != null;
    }

    static boolean countsTowardCurrentFlow(MemberDO member, OrderDO order) {
        if (member == null || member.getFlowClearedAt() == null) return true;
        return order != null && order.getCreateTime() != null
                && !order.getCreateTime().isBefore(member.getFlowClearedAt());
    }

    private boolean bool(Boolean value) {
        return Boolean.TRUE.equals(value);
    }

    private <T> T value(T value, T defaultValue) {
        return value == null ? defaultValue : value;
    }

    private <T> T first(List<T> values) {
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    private Map<String, Object> map(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) {
            result.put(String.valueOf(values[index]), values[index + 1]);
        }
        return result;
    }
}
