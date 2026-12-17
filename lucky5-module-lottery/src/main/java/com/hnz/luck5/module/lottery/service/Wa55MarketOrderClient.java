package com.hnz.luck5.module.lottery.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import javax.net.ssl.SSLHandshakeException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * WA55 盘口写协议客户端。它与只读 {@link Wa55MarketClient} 严格分离，且受独立环境开关保护。
 * 所有自动化测试必须使用本地 Mock HTTP 服务，禁止使用真实盘口账号执行测试下注。
 */
@Service
public class Wa55MarketOrderClient {

    /** The upstream BatchBet endpoint rejects a payload containing more than 10,000 selections. */
    private static final int MAX_BATCH_BET_ITEMS = 10_000;

    private static final Logger LOGGER = LoggerFactory.getLogger(Wa55MarketOrderClient.class);
    private static final Logger MARKET_REQUEST_LOG = LoggerFactory.getLogger("LUCKY5_MARKET_REQUEST");

    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/127.0.0.0 Safari/537.36";
    private static final Pattern LOGIN_LINK = Pattern.compile("href=[\"']([^\"']*/Member/Login\\?[^\"']*)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NORMAL_SELECTION = Pattern.compile("(?i)[0-9X]{4}");
    private static final Pattern XIAN_SELECTION = Pattern.compile("[0-9]{2,4}");

    /**
     * A market login requires several round trips before a batch can be submitted.  Owner operations are already
     * serialized by {@link LotteryMarketAccountLockService}, so a short-lived in-process cookie session is safe to
     * reuse and avoids making every player wait for a fresh login handshake.
     */
    private final Map<String, Session> sessionCache = new ConcurrentHashMap<>();
    private final Wa55MarketLineSelector lineSelector = new Wa55MarketLineSelector();

    @Resource
    private ObjectMapper objectMapper;

    @Resource(name = "lotteryMarketDetailPageExecutor")
    private Executor detailPageExecutor;

    @Value("${lottery.market.real-writes-enabled:true}")
    private boolean realWritesEnabled;

    @Value("${lottery.market.serial-lookup-log-enabled:false}")
    private boolean serialLookupLogEnabled;


    public boolean isRealWritesEnabled() {
        return realWritesEnabled;
    }

    public SubmissionBatch submit(Credentials credentials, String expectedPeriod, List<BetRequest> requests) {
        requireEnabled();
        if (requests == null || requests.isEmpty()) return new SubmissionBatch(List.of(), List.of(), null);
        requests.forEach(request -> validateRequest(expectedPeriod, request));
        // Validate the cached session and the upstream period before the first write. An expired cookie may be
        // refreshed here, but never retry a batch after its request has been sent.
        long sessionStartedAt = System.nanoTime();
        boolean cachedSession = sessionCache.containsKey(sessionCacheKey(credentials));
        Session session;
        try {
            session = preflight(credentials, expectedPeriod).session();
        } finally {
            LOGGER.info("Lucky5 market session timing: cached={}, sessionMs={}", cachedSession,
                    (System.nanoTime() - sessionStartedAt) / 1_000_000);
        }
        List<BetConfirmation> confirmations = new ArrayList<>(requests.size());
        List<AcceptedBatch> acceptedBatches = new ArrayList<>();
        List<BetGroup> groups = groupRequests(expectedPeriod, requests);
        for (BetGroup group : groups) {
            JsonNode payload = null;
            boolean sessionRefreshed = false;
            while (payload == null) {
                try {
                    payload = submitGroup(session, expectedPeriod, group);
                } catch (MarketProtocolException ex) {
                    throw new MarketProtocolException("盘口提交结果不确定（批次 " + group.guid() + "）："
                            + ex.getMessage(), false, confirmations, true, ex);
                }
                // Log every returned write receipt, including /Member/Bet single-item responses. Only allowlisted
                // numeric fields and identifier-presence flags are retained; never log credentials, bet text or IDs.
                LOGGER.info("Lucky5 market submit receipt: batchGuid={}, itemCount={}, expectedMoney={}, response={}",
                        group.guid(), group.requests().size(), group.totalAmount(), submitReceiptForLog(payload));
                try {
                    assertSuccess(payload, "盘口拒绝下注");
                } catch (MarketSessionExpiredException ex) {
                    if (!sessionRefreshed) {
                        LOGGER.warn("Lucky5 market submit session expired; refreshing once before safe retry");
                        try {
                            session = refreshSession(credentials, session);
                        } catch (MarketProtocolException refreshFailure) {
                            throw submissionRejected(refreshFailure, confirmations, acceptedBatches);
                        }
                        sessionRefreshed = true;
                        payload = null;
                        continue;
                    }
                    throw submissionRejected(ex, confirmations, acceptedBatches);
                } catch (MarketProtocolException ex) {
                    throw submissionRejected(ex, confirmations, acceptedBatches);
                }
            }
            JsonNode data = first(payload, "Data", "data");
            BigDecimal accepted = decimal(first(data, "FinalMoney", "final_money", "Money", "money",
                    "BetMoney", "bet_money"));
            JsonNode betCountField = first(data, "FinalBetCount", "final_bet_count", "BetCount", "bet_count");
            int betCount = number(betCountField, -1);
            // /Member/Bet is a single-item write. Some market lines omit BetCount even when they return
            // CompletedStatus=1, LackStatus=0, the exact money, and both external identifiers. In that
            // specific case the successful single-item receipt itself establishes a count of one. An
            // explicit (including malformed) count must still pass the ordinary strict comparison.
            if (group.requests().size() == 1 && (betCountField == null || betCountField.isNull())
                    && number(first(data, "CompletedStatus", "completed_status"), -1) == 1
                    && number(first(data, "LackStatus", "lack_status"), -1) == 0
                    && accepted != null && accepted.compareTo(group.totalAmount()) == 0
                    && !text(first(data, "BetId", "bet_id", "Id", "id")).isBlank()
                    && !text(first(data, "SerialNo", "serial_no")).isBlank()) {
                betCount = 1;
            }
            // A completed batch that explicitly accepted nothing is a rejection, not an uncertain write.
            // Never refund the whole order if an earlier group in the same submission was accepted.
            if (number(first(data, "CompletedStatus", "completed_status"), -1) == 1
                    && number(first(data, "LackStatus", "lack_status"), -1) == 1
                    && betCount == 0 && accepted != null && accepted.signum() == 0) {
                throw new MarketProtocolException("盘口本批次未受理任何下注", false, confirmations,
                        !acceptedBatches.isEmpty(), null);
            }
            if (betCount != group.requests().size() || accepted == null
                    || accepted.compareTo(group.totalAmount()) != 0) {
                throw new MarketProtocolException("盘口实际受理注数或金额与提交批次不一致", false, confirmations,
                        true, null);
            }
            if (group.requests().size() == 1) {
                String betId = text(first(data, "BetId", "bet_id", "Id", "id"));
                String serialNo = text(first(data, "SerialNo", "serial_no"));
                if (betId.isBlank() || serialNo.isBlank()) {
                    throw new MarketProtocolException("盘口返回成功但缺少注单标识", false, confirmations,
                            true, null);
                }
                BigDecimal odds = decimal(first(data, "Odds", "odds"));
                BetRequest request = group.requests().get(0);
                confirmations.add(new BetConfirmation(request.routeItemId(), group.guid(), betId, serialNo,
                        betCount, money(request.amount()), odds));
                continue;
            }
            List<BetConfirmation> directConfirmations = directBatchConfirmations(group, data, betCount);
            if (!directConfirmations.isEmpty()) {
                confirmations.addAll(directConfirmations);
            } else {
                // Exact count and amount make the write result definite. External identifiers are recovered later
                // through the read-only detail endpoint so the player response is not blocked by paged polling.
                acceptedBatches.add(acceptedBatch(group, text(first(data, "SerialNo", "serial_no"))));
            }
        }
        // The room receipt uses the local ledger balance. Avoid a separate external balance HTTP round-trip here;
        // a successful write already schedules the normal read-only balance refresh.
        return new SubmissionBatch(List.copyOf(confirmations), List.copyOf(acceptedBatches), null);
    }

    private MarketProtocolException submissionRejected(MarketProtocolException error,
                                                        List<BetConfirmation> confirmations,
                                                        List<AcceptedBatch> acceptedBatches) {
        if (confirmations.isEmpty() && acceptedBatches.isEmpty()) return error;
        if (!acceptedBatches.isEmpty()) {
            return new MarketProtocolException("盘口已有批次明确受理，后续批次结果异常："
                    + error.getMessage(), false, confirmations, true, error);
        }
        return new MarketProtocolException("盘口只受理了部分注单：" + error.getMessage(), false,
                confirmations, false, error);
    }

    /** Reads balance with the same owner cookie session used by BatchBet. */
    public AccountSnapshot readBalance(Credentials credentials) {
        Session session = connect(credentials);
        try {
            return account(session);
        } catch (MarketSessionExpiredException ex) {
            invalidateSession(credentials, session);
            return account(connect(credentials));
        }
    }

    /** Shares the owner's authenticated cookie with the read-only draw client without exposing write operations. */
    <T> T readWithSession(Credentials credentials, BiFunction<HttpClient, String, T> operation) {
        Session session = connect(credentials);
        try {
            return operation.apply(session.client(), session.baseUrl());
        } catch (Wa55MarketClient.MarketSessionExpiredException ex) {
            invalidateSession(credentials, session);
            Session refreshed = connect(credentials);
            return operation.apply(refreshed.client(), refreshed.baseUrl());
        }
    }

    /**
     * Reads only the external detail list for batches that already returned an exact successful count and amount.
     * This method never calls a market write endpoint and therefore is safe to repeat until the identifiers appear.
     */
    public VerificationBatch verifyAccepted(Credentials credentials, String period, List<BetRequest> requests) {
        return verifyAccepted(credentials, period, requests, java.util.Set.of());
    }

    public VerificationBatch verifyAccepted(Credentials credentials, String period, List<BetRequest> requests,
                                            java.util.Set<String> alreadyClaimedIds) {
        if (requests == null || requests.isEmpty()) return new VerificationBatch(List.of(), List.of(), List.of());
        requests.forEach(request -> validateRequest(period, request));
        DetailScan scan = memberBetRows(connect(credentials), period);
        List<BetConfirmation> confirmations = new ArrayList<>(requests.size());
        List<AcceptedBatch> unresolved = new ArrayList<>();
        List<VerificationDiagnostic> diagnostics = new ArrayList<>();
        for (BetGroup group : groupRequests(period, requests)) {
            MarketBetReferenceMatcher.Result match = MarketBetReferenceMatcher.match(
                    group.requests().stream().map(request -> new MarketBetReferenceMatcher.Expected(
                            request.routeItemId(), group.guid(), dictNoTypeId(request), request.selection(),
                            money(request.amount()))).toList(),
                    scan.rows().stream().map(row -> new MarketBetReferenceMatcher.Candidate(row.betId(),
                            row.serialNo(), row.guid(), row.dictNoTypeId(), row.selection(), row.amount(), row.betCount(),
                            row.odds(), row.cancelled())).toList(), alreadyClaimedIds);
            boolean incompleteScan = scan.reportedPages() > scan.fetchedPages()
                    || scan.missingRowsPages() > 0 || scan.unstablePages();
            if (incompleteScan || match.confirmations().isEmpty()) {
                unresolved.add(acceptedBatch(group));
                String reason = scan.unstablePages() ? "UNSTABLE_PAGES"
                        : scan.reportedPages() > scan.fetchedPages() ? "INCOMPLETE_SCAN"
                        : scan.missingRowsPages() > 0 ? "MISSING_ROWS_PAGE"
                        : scan.rows().isEmpty() ? "NO_VALID_ROWS" : match.reason();
                diagnostics.add(new VerificationDiagnostic(reason, group.requests().size(),
                        scan.fetchedPages(), scan.reportedPages(), scan.rawRows(), scan.rows().size(),
                        scan.missingRowsPages(), scan.missingIdentifiers(), scan.invalidTypeOrAmount(),
                        scan.invalidSelection(), scan.invalidBetCount(), match.serialGroups(), match.claimedGroups(),
                        match.cancelledGroups(), match.sameSizeGroups(), match.exactGroups()));
            } else {
                confirmations.addAll(match.confirmations().stream().map(reference -> new BetConfirmation(
                        reference.routeItemId(), reference.guid(), reference.betId(), reference.serialNo(),
                        reference.betCount(), reference.amount(), reference.odds())).toList());
            }
        }
        return new VerificationBatch(List.copyOf(confirmations), List.copyOf(unresolved),
                List.copyOf(diagnostics));
    }

    /** Prefer the exact accepted serials; an incomplete or untrusted answer falls back to the existing page scan. */
    public VerificationBatch verifyAcceptedPreferSerial(Credentials credentials, String period,
                                                        List<BetRequest> requests, List<String> acceptedSerialNos,
                                                        java.util.Set<String> alreadyClaimedIds) {
        if (requests == null || requests.isEmpty()) return new VerificationBatch(List.of(), List.of(), List.of());
        List<String> serials = acceptedSerialNos == null ? List.of() : acceptedSerialNos.stream()
                .filter(value -> value != null && !value.isBlank()).distinct().toList();
        if (serials.isEmpty()) return verifyAccepted(credentials, period, requests, alreadyClaimedIds);
        requests.forEach(request -> validateRequest(period, request));
        int attemptsPerformed = 0;
        for (int attempt = 1; attempt <= 3; attempt++) {
            attemptsPerformed = attempt;
            long startedAt = System.nanoTime();
            try {
                Session session = connect(credentials);
                List<ExternalBetRow> rows = new ArrayList<>(requests.size());
                java.util.Set<String> seenIds = new java.util.HashSet<>();
                boolean valid = true;
                for (String serial : serials) {
                    JsonNode payload = getJson(session, "/Member/GetBetsBySerialNo?serial_no="
                            + encode(serial) + "&_=" + System.currentTimeMillis());
                    if (serialLookupLogEnabled) {
                        LOGGER.info("Lucky5 market serial lookup response: period={}, serialNo={}, attempt={}, response={}",
                                period, serial, attempt, marketReceiptForLog(payload));
                    }
                    assertSuccess(payload, "盘口流水号明细读取失败");
                    JsonNode data = first(payload, "Data", "data");
                    if (data == null || !data.isArray()) {
                        valid = false;
                        break;
                    }
                    for (JsonNode row : data) {
                        String betId = text(first(row, "bet_id", "BetId", "id"));
                        String rowSerial = text(first(row, "serial_no", "SerialNo"));
                        String selection = text(first(row, "bet_no", "BetNo", "selection"))
                                .toUpperCase(Locale.ROOT);
                        int type = number(first(row, "dict_no_type_id", "DictNoTypeId"), -1);
                        BigDecimal amount = decimal(first(row, "bet_money", "BetMoney", "money", "Money"));
                        int count = number(first(row, "BetCount", "bet_count"), 1);
                        if (betId.isBlank() || !seenIds.add(betId) || !rowSerial.isBlank()
                                && !serial.equals(rowSerial) || type <= 0 || amount == null || count != 1
                                || !(NORMAL_SELECTION.matcher(selection).matches()
                                        || XIAN_SELECTION.matcher(selection).matches())
                                || explicitlyCancelled(row)) {
                            valid = false;
                            break;
                        }
                        rows.add(new ExternalBetRow(betId, serial,
                                text(first(row, "guid", "Guid", "bet_guid", "BetGuid")),
                                type, selection, amount, count, decimal(first(row, "odds", "Odds")), false));
                    }
                    if (!valid) break;
                }
                VerificationBatch matched = valid && rows.size() == requests.size()
                        ? matchSerialRows(period, requests, rows, alreadyClaimedIds) : null;
                LOGGER.info("Lucky5 market serial verification: period={} serials={} attempt={} expected={} rows={} "
                                + "matched={} elapsedMs={}", period, serials.size(), attempt, requests.size(),
                        rows.size(), matched != null, (System.nanoTime() - startedAt) / 1_000_000);
                if (matched != null) {
                    LOGGER.info("Lucky5 market reference match success: period={} strategy=SERIAL_NO "
                                    + "serialAttempts={} matched={} expected={} elapsedMs={}",
                            period, attempt, matched.confirmations().size(), requests.size(),
                            (System.nanoTime() - startedAt) / 1_000_000);
                    return new VerificationBatch(matched.confirmations(), matched.unresolvedBatches(),
                            matched.diagnostics(), "SERIAL_NO", attempt);
                }
            } catch (MarketSessionExpiredException ex) {
                invalidateSession(credentials);
                LOGGER.warn("Lucky5 market serial verification session expired: period={} attempt={}", period, attempt);
            } catch (RuntimeException ex) {
                LOGGER.warn("Lucky5 market serial verification failed: period={} attempt={} errorType={}",
                        period, attempt, ex.getClass().getSimpleName());
            }
            if (attempt < 3) {
                try {
                    Thread.sleep(150L * attempt);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        LOGGER.info("Lucky5 market serial verification fallback: period={} serials={} expected={}",
                period, serials.size(), requests.size());
        VerificationBatch fallback = verifyAccepted(credentials, period, requests, alreadyClaimedIds);
        LOGGER.info("Lucky5 market reference match result: period={} strategy=PERIOD_SCAN_FALLBACK "
                        + "serialAttempts={} matched={} expected={} unresolved={}",
                period, attemptsPerformed, fallback.confirmations().size(), requests.size(),
                fallback.unresolvedBatches().size());
        return new VerificationBatch(fallback.confirmations(), fallback.unresolvedBatches(),
                fallback.diagnostics(), "PERIOD_SCAN_FALLBACK", attemptsPerformed);
    }

    private VerificationBatch matchSerialRows(String period, List<BetRequest> requests, List<ExternalBetRow> rows,
                                              java.util.Set<String> alreadyClaimedIds) {
        List<BetConfirmation> confirmations = new ArrayList<>(requests.size());
        java.util.Set<String> claimed = new java.util.HashSet<>(
                alreadyClaimedIds == null ? java.util.Set.of() : alreadyClaimedIds);
        List<MarketBetReferenceMatcher.Candidate> candidates = rows.stream()
                .map(row -> new MarketBetReferenceMatcher.Candidate(row.betId(), row.serialNo(), row.guid(),
                        row.dictNoTypeId(), row.selection(), row.amount(), row.betCount(), row.odds(), row.cancelled()))
                .toList();
        for (BetGroup group : groupRequests(period, requests)) {
            MarketBetReferenceMatcher.Result match = MarketBetReferenceMatcher.match(
                    group.requests().stream().map(request -> new MarketBetReferenceMatcher.Expected(
                            request.routeItemId(), group.guid(), dictNoTypeId(request), request.selection(),
                            money(request.amount()))).toList(), candidates, claimed);
            if (match.confirmations().size() != group.requests().size()) return null;
            for (MarketBetReferenceMatcher.Reference reference : match.confirmations()) {
                confirmations.add(new BetConfirmation(reference.routeItemId(), reference.guid(), reference.betId(),
                        reference.serialNo(), reference.betCount(), reference.amount(), reference.odds()));
                claimed.add(reference.betId());
            }
        }
        return confirmations.size() == requests.size()
                ? new VerificationBatch(List.copyOf(confirmations), List.of(), List.of()) : null;
    }

    private Preflight preflight(Credentials credentials, String expectedPeriod) {
        MarketSessionExpiredException firstFailure = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            Session session = connect(credentials);
            try {
                assertExpectedOpenPeriod(session, expectedPeriod);
                return new Preflight(session);
            } catch (MarketSessionExpiredException ex) {
                invalidateSession(credentials, session);
                if (attempt > 0) throw ex;
                firstFailure = ex;
            }
        }
        throw firstFailure;
    }

    private List<BetConfirmation> directBatchConfirmations(BetGroup group, JsonNode data, int betCount) {
        String betId = text(direct(data, "BetId", "bet_id", "Id", "id"));
        String serialNo = text(direct(data, "SerialNo", "serial_no"));
        if (betId.isBlank() || serialNo.isBlank()) return List.of();
        BigDecimal odds = decimal(direct(data, "Odds", "odds"));
        return group.requests().stream().map(request -> new BetConfirmation(request.routeItemId(), group.guid(),
                betId, serialNo, betCount, money(request.amount()), odds)).toList();
    }

    private String marketReceiptForLog(JsonNode payload) {
        if (payload == null) return "null";
        JsonNode copy = payload.deepCopy();
        redactMarketSecrets(copy);
        return copy.toString();
    }

    private String submitReceiptForLog(JsonNode payload) {
        JsonNode data = first(payload, "Data", "data");
        ObjectNode receipt = objectMapper.createObjectNode();
        receipt.put("status", number(first(payload, "Status", "status"), -1));
        receipt.put("completedStatus", number(first(data, "CompletedStatus", "completed_status"), -1));
        receipt.put("lackStatus", number(first(data, "LackStatus", "lack_status"), -1));
        receipt.put("acceptedCount", number(first(data, "FinalBetCount", "final_bet_count", "BetCount", "bet_count"), -1));
        BigDecimal amount = decimal(first(data, "FinalMoney", "final_money", "Money", "money", "BetMoney", "bet_money"));
        if (amount == null) receipt.putNull("acceptedMoney");
        else receipt.put("acceptedMoney", amount);
        receipt.put("hasBetId", !text(first(data, "BetId", "bet_id", "Id", "id")).isBlank());
        receipt.put("hasSerialNo", !text(first(data, "SerialNo", "serial_no")).isBlank());
        if (data != null && data.isObject()) {
            List<String> fieldNames = new ArrayList<>();
            data.fieldNames().forEachRemaining(fieldNames::add);
            receipt.putPOJO("dataFields", fieldNames);
        }
        return receipt.toString();
    }

    private void redactMarketSecrets(JsonNode node) {
        if (node == null) return;
        if (node.isArray()) {
            node.forEach(this::redactMarketSecrets);
        } else if (node.isObject()) {
            ObjectNode object = (ObjectNode) node;
            List<String> fields = new ArrayList<>();
            object.fieldNames().forEachRemaining(fields::add);
            for (String field : fields) {
                String normalized = field.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
                if (normalized.contains("password") || normalized.contains("passwd")
                        || normalized.contains("pwd") || normalized.contains("secret")
                        || normalized.contains("token") || normalized.contains("cookie")
                        || normalized.contains("session") || normalized.contains("authorization")
                        || normalized.contains("apikey") || normalized.contains("accesskey")
                        || normalized.contains("privatekey") || normalized.contains("authkey")) {
                    object.put(field, "[REDACTED]");
                } else {
                    redactMarketSecrets(object.get(field));
                }
            }
        }
    }

    private DetailScan memberBetRows(Session session, String period) {
        long startedAt = System.nanoTime();
        List<ExternalBetRow> result = new ArrayList<>();
        int pageCount = 1;
        int fetchedPages = 0;
        int rawRows = 0;
        int missingRowsPages = 0;
        int missingIdentifiers = 0;
        int invalidTypeOrAmount = 0;
        int invalidSelection = 0;
        int invalidBetCount = 0;
        int explicitCancelledRows = 0;
        int cancellationFlagRows = 0;
        boolean unstablePages = false;
        java.util.Set<String> seenBetIds = new java.util.HashSet<>();
        Map<Integer, CompletableFuture<JsonNode>> prefetched = new LinkedHashMap<>();
        String pathPrefix = "/Member/GetMemberBetList?period_number=" + encode(period) + "&pageindex=";
        // Read every page the market reports. A partial period scan cannot prove that a matching
        // serial group is unique, so a fixed page cap must never silently strand cancel references.
        for (int page = 1; page <= pageCount; page++) {
            JsonNode payload;
            try {
                if (page > 1 && detailPageExecutor != null && prefetched.isEmpty()) {
                    int prefetchThrough = (int) Math.min((long) pageCount, (long) page + 3);
                    for (int next = page; next <= prefetchThrough; next++) {
                        int requestedPage = next;
                        prefetched.put(next, CompletableFuture.supplyAsync(() -> getJson(session,
                                pathPrefix + requestedPage + "&_=" + System.currentTimeMillis()),
                                detailPageExecutor));
                    }
                }
                payload = prefetched.isEmpty() ? getJson(session,
                        pathPrefix + page + "&_=" + System.currentTimeMillis()) : prefetched.remove(page).join();
                fetchedPages++;
                assertSuccess(payload, "盘口下注明细读取失败");
            } catch (RuntimeException ex) {
                LOGGER.warn("Lucky5 market detail page failed: page={}, fetchedPages={}, cause={}",
                        page, fetchedPages, ex.getClass().getSimpleName());
                throw ex;
            }
            JsonNode data = first(payload, "Data", "data");
            int reportedPageCount = Math.max(1, number(first(data, "PageCount", "page_count"), 1));
            if (fetchedPages > 1 && reportedPageCount != pageCount) unstablePages = true;
            pageCount = reportedPageCount;
            JsonNode rows = first(data, "Rows", "rows", "List", "list");
            if (rows == null || !rows.isArray()) {
                missingRowsPages++;
                continue;
            }
            rawRows += rows.size();
            for (JsonNode row : rows) {
                String betId = text(first(row, "bet_id", "BetId", "id"));
                String serialNo = text(first(row, "serial_no", "SerialNo"));
                int dictNoTypeId = number(first(row, "dict_no_type_id", "DictNoTypeId"), -1);
                String selection = text(first(row, "bet_no", "BetNo", "selection")).toUpperCase(Locale.ROOT);
                BigDecimal amount = decimal(first(row, "bet_money", "BetMoney", "money", "Money"));
                int betCount = number(first(row, "BetCount", "bet_count"), 1);
                if (betId.isBlank() || serialNo.isBlank()) {
                    missingIdentifiers++;
                    continue;
                }
                if (dictNoTypeId <= 0 || amount == null) {
                    invalidTypeOrAmount++;
                    continue;
                }
                boolean validSelection = NORMAL_SELECTION.matcher(selection).matches()
                        || XIAN_SELECTION.matcher(selection).matches();
                if (!validSelection) {
                    invalidSelection++;
                    continue;
                }
                if (betCount <= 0) {
                    invalidBetCount++;
                    continue;
                }
                if (!seenBetIds.add(betId)) unstablePages = true;
                if (hasCancellationFlag(row)) cancellationFlagRows++;
                boolean cancelled = explicitlyCancelled(row);
                if (cancelled) explicitCancelledRows++;
                result.add(new ExternalBetRow(betId, serialNo,
                        text(first(row, "guid", "Guid", "bet_guid", "BetGuid")),
                        dictNoTypeId, selection, amount, betCount,
                        decimal(first(row, "odds", "Odds")), cancelled));
            }
        }
        if (cancellationFlagRows > 0 || explicitCancelledRows > 0) {
            LOGGER.info("Lucky5 market detail cancellation markers: flagRows={}, cancelledRows={}",
                    cancellationFlagRows, explicitCancelledRows);
        }
        LOGGER.info("Lucky5 market detail scan timing: pages={}, validRows={}, scanMs={}",
                fetchedPages, result.size(), (System.nanoTime() - startedAt) / 1_000_000);
        return new DetailScan(result, fetchedPages, pageCount, rawRows, missingRowsPages,
                missingIdentifiers, invalidTypeOrAmount, invalidSelection, invalidBetCount, unstablePages);
    }

    private boolean explicitlyCancelled(JsonNode row) {
        JsonNode flag = first(row, "is_cancel", "IsCancel", "is_cancelled", "IsCancelled",
                "is_canceled", "IsCanceled");
        if (flag != null && (flag.isBoolean() && flag.booleanValue()
                || flag.isNumber() && flag.intValue() == 1
                || flag.isTextual() && java.util.Set.of("1", "true", "yes", "y")
                        .contains(flag.asText().trim().toLowerCase(Locale.ROOT)))) return true;
        JsonNode status = first(row, "status", "Status", "bet_status", "BetStatus");
        return status != null && status.isTextual()
                && java.util.Set.of("已退码", "退码成功", "cancelled", "canceled")
                        .contains(status.asText().trim().toLowerCase(Locale.ROOT));
    }

    private boolean hasCancellationFlag(JsonNode row) {
        return row.has("is_cancel") || row.has("IsCancel") || row.has("is_cancelled")
                || row.has("IsCancelled") || row.has("is_canceled") || row.has("IsCanceled");
    }

    private JsonNode submitGroup(Session session, String expectedPeriod, BetGroup group) {
        long startedAt = System.nanoTime();
        try {
            return submitGroupRequest(session, expectedPeriod, group);
        } finally {
            // Timing stays compact; the sanitized full batch receipt is logged after the response arrives.
            LOGGER.info("Lucky5 market batch timing: itemCount={}, requestMs={}", group.requests().size(),
                    (System.nanoTime() - startedAt) / 1_000_000);
        }
    }

    private JsonNode submitGroupRequest(Session session, String expectedPeriod, BetGroup group) {
        if (group.requests().size() == 1) {
            return postForm(session, "/Member/Bet", Map.of(
                    "betno", group.selections(),
                    "is_xian", group.xian() ? "1" : "0",
                    "isxian", group.xian() ? "1" : "0",
                    "way", "101",
                    "isfulltransform", "0",
                    "guid", group.guid(),
                    "betmoney", group.amount().stripTrailingZeros().toPlainString()));
        }
        try {
            long encodeStartedAt = System.nanoTime();
            List<Map<String, Object>> bets = group.requests().stream().map(request -> Map.<String, Object>of(
                    "dict_no_type_id", dictNoTypeId(request),
                    "bet_no", request.selection().toUpperCase(Locale.ROOT),
                    "bet_money", request.amount().stripTrailingZeros().toPlainString())).toList();
            String encodedBets = objectMapper.writeValueAsString(bets);
            LOGGER.info("Lucky5 market batch encode timing: itemCount={} encodeMs={}", group.requests().size(),
                    (System.nanoTime() - encodeStartedAt) / 1_000_000);
            long requestStartedAt = System.nanoTime();
            try {
                return postForm(session, "/Member/BatchBet", Map.of(
                        "bets", encodedBets,
                        "way", "108",
                        "period_no", expectedPeriod,
                        "bet_log", group.requests().get(0).play(),
                        "guid", group.guid()));
            } finally {
                LOGGER.info("Lucky5 market batch HTTP timing: itemCount={} httpMs={}", group.requests().size(),
                        (System.nanoTime() - requestStartedAt) / 1_000_000);
            }
        } catch (MarketProtocolException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new MarketProtocolException("盘口批量下注参数生成失败", false, List.of(), ex);
        }
    }

    private int dictNoTypeId(BetRequest request) {
        String selection = request.selection().toUpperCase(Locale.ROOT);
        if (request.xian()) {
            return switch (selection.length()) {
                case 2 -> 12;
                case 3 -> 13;
                case 4 -> 14;
                default -> throw new MarketProtocolException("盘口字现类型无法识别", false, List.of());
            };
        }
        String pattern = selection.replaceAll("\\d", "口");
        return switch (pattern) {
            case "口XXX" -> 19;
            case "X口XX" -> 20;
            case "XX口X" -> 21;
            case "XXX口" -> 22;
            case "口口XX" -> 1;
            case "口X口X" -> 2;
            case "口XX口" -> 3;
            case "X口X口" -> 4;
            case "X口口X" -> 5;
            case "XX口口" -> 6;
            case "口口口X" -> 7;
            case "口口X口" -> 8;
            case "口X口口" -> 9;
            case "X口口口" -> 10;
            case "口口口口" -> 11;
            default -> throw new MarketProtocolException("盘口定位类型无法识别：" + request.play(), false,
                    List.of());
        };
    }

    public CancelResult cancel(Credentials credentials, String expectedPeriod, List<CancelRequest> requests) {
        requireEnabled();
        if (requests == null || requests.isEmpty()) return new CancelResult(true, "无需退码");
        if (expectedPeriod == null || expectedPeriod.isBlank()) {
            throw new MarketProtocolException("退码期号不能为空", false, List.of());
        }
        List<CancelRequest> distinctRequests = distinctCancelRequests(requests);
        distinctRequests.forEach(this::validateCancelRequest);
        long sessionStartedAt = System.nanoTime();
        boolean cachedSession = sessionCache.containsKey(sessionCacheKey(credentials));
        Session session;
        try {
            session = connect(credentials);
        } finally {
            LOGGER.info("Lucky5 market cancel session timing: cached={} sessionMs={}", cachedSession,
                    (System.nanoTime() - sessionStartedAt) / 1_000_000);
        }
        String ids = distinctRequests.stream().map(item -> item.marketBetId() + "|" + item.betCount())
                .collect(java.util.stream.Collectors.joining(","));
        JsonNode payload = null;
        boolean sessionRefreshed = false;
        while (payload == null) {
            long requestStartedAt = System.nanoTime();
            try {
                payload = postForm(session, "/Member/CancelMemberBet", Map.of(
                        "ids", ids, "period_no", expectedPeriod));
            } catch (MarketProtocolException ex) {
                throw new MarketProtocolException("盘口退码结果不确定：" + ex.getMessage(), false, List.of(),
                        true, ex);
            } finally {
                LOGGER.info("Lucky5 market cancel request timing: references={} requestMs={}",
                        distinctRequests.size(), (System.nanoTime() - requestStartedAt) / 1_000_000);
            }
            try {
                assertSuccess(payload, "盘口拒绝退码");
            } catch (MarketSessionExpiredException ex) {
                if (sessionRefreshed) throw ex;
                LOGGER.warn("Lucky5 market cancel session expired; refreshing once before safe retry");
                session = refreshSession(credentials, session);
                sessionRefreshed = true;
                payload = null;
            }
        }
        return new CancelResult(true, text(first(payload, "Data", "data")));
    }

    private void validateCancelRequest(CancelRequest request) {
        if (request == null || request.marketBetId() == null || request.marketBetId().isBlank()) {
            throw new MarketProtocolException("退码注单标识不能为空", false, List.of());
        }
        if (request.betCount() <= 0) {
            throw new MarketProtocolException("退码注数必须大于零", false, List.of());
        }
    }

    private void validateRequest(String expectedPeriod, BetRequest request) {
        if (request == null || !Objects.equals(expectedPeriod, request.period())) {
            throw new MarketProtocolException("盘口下注期号不一致", false, List.of());
        }
        String selection = request.selection() == null ? "" : request.selection().trim();
        boolean valid = request.xian() ? XIAN_SELECTION.matcher(selection).matches()
                : NORMAL_SELECTION.matcher(selection).matches();
        if (!valid) throw new MarketProtocolException("当前盘口不支持该下注选项：" + selection, false, List.of());
        if (request.guid() == null || request.guid().isBlank()) {
            throw new MarketProtocolException("盘口下注幂等标识不能为空", false, List.of());
        }
        if (money(request.amount()).signum() <= 0) {
            throw new MarketProtocolException("盘口下注金额必须大于零", false, List.of());
        }
    }

    private List<BetGroup> groupRequests(String expectedPeriod, List<BetRequest> requests) {
        Map<BetGroupKey, List<BetRequest>> groups = new LinkedHashMap<>();
        for (BetRequest request : requests) {
            BetGroupKey key = new BetGroupKey(request.play() == null ? "" : request.play().trim(), request.xian(),
                    money(request.amount()));
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(request);
        }
        List<BetGroup> result = new ArrayList<>();
        for (Map.Entry<BetGroupKey, List<BetRequest>> entry : groups.entrySet()) {
            List<BetRequest> compatible = entry.getValue();
            for (int start = 0; start < compatible.size(); start += MAX_BATCH_BET_ITEMS) {
                int end = Math.min(start + MAX_BATCH_BET_ITEMS, compatible.size());
                List<BetRequest> items = List.copyOf(compatible.subList(start, end));
                // Only /Member/Bet consumes the comma string. Building it for a large BatchBet costs quadratic copies.
                String selections = items.size() == 1 ? items.get(0).selection().toUpperCase(Locale.ROOT) : "";
                BigDecimal total = entry.getKey().amount().multiply(BigDecimal.valueOf(items.size()));
                result.add(new BetGroup(items, selections, entry.getKey().xian(), entry.getKey().amount(), total,
                        batchGuid(expectedPeriod, entry.getKey(), items)));
            }
        }
        return List.copyOf(result);
    }

    private AcceptedBatch acceptedBatch(BetGroup group) {
        return acceptedBatch(group, "");
    }

    private AcceptedBatch acceptedBatch(BetGroup group, String serialNo) {
        return new AcceptedBatch(group.guid(), group.requests().stream().map(BetRequest::routeItemId).toList(),
                group.requests().size(), money(group.totalAmount()), serialNo);
    }

    private List<CancelRequest> distinctCancelRequests(List<CancelRequest> requests) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (CancelRequest request : requests) {
            validateCancelRequest(request);
            counts.merge(request.marketBetId(), request.betCount(), Math::max);
        }
        return counts.entrySet().stream().map(entry -> new CancelRequest(entry.getKey(), entry.getValue())).toList();
    }

    private String batchGuid(String period, BetGroupKey key, List<BetRequest> requests) {
        if (requests.size() == 1) return requests.get(0).guid();
        StringBuilder source = new StringBuilder(period).append('|').append(key.play()).append('|')
                .append(key.xian()).append('|').append(key.amount());
        requests.stream().map(BetRequest::routeItemId).sorted().forEach(id -> source.append('|').append(id));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(source.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("无法生成盘口批次标识", ex);
        }
    }

    private void assertExpectedOpenPeriod(Session session, String expectedPeriod) {
        JsonNode issue = getJson(session, "/drawno/GetCurrentPeriodStatus?_=" + System.currentTimeMillis());
        assertAuthenticated(issue);
        String issuePeriod = text(first(issue, "PERIOD_NO", "PeriodNo", "period_no", "period"));
        int openStatus = number(first(issue, "OPEN_STATUS", "OpenStatus", "open_status", "status"), 99);
        if (!Objects.equals(expectedPeriod, issuePeriod)) {
            throw new MarketProtocolException("老板盘口当前期号与系统期号不一致，已停止提交", false, List.of());
        }
        if (openStatus != 0) throw new MarketProtocolException("老板盘口当前已经封盘，已停止提交", false, List.of());
    }

    private Session connect(Credentials credentials) {
        String cacheKey = sessionCacheKey(credentials);
        Session cached = sessionCache.get(cacheKey);
        if (cached != null) return cached;
        synchronized (sessionCache) {
            cached = sessionCache.get(cacheKey);
            if (cached != null) return cached;
            Session created = connectFresh(credentials);
            sessionCache.put(cacheKey, created);
            return created;
        }
    }

    /**
     * Replaces only the session that produced an explicit authentication rejection. If another thread already
     * refreshed the same account, reuse its newer session instead of logging in again or deleting it.
     */
    private Session refreshSession(Credentials credentials, Session rejectedSession) {
        String cacheKey = sessionCacheKey(credentials);
        synchronized (sessionCache) {
            Session current = sessionCache.get(cacheKey);
            if (current != null && current != rejectedSession) return current;
            sessionCache.remove(cacheKey, rejectedSession);
            Session refreshed = connectFresh(credentials);
            sessionCache.put(cacheKey, refreshed);
            return refreshed;
        }
    }

    private Session connectFresh(Credentials credentials) {
        URI configured = normalizeBase(credentials.url());
        String ownerSessionKey = sessionCacheKey(credentials);
        URI selected = lineSelector.select(configured, ownerSessionKey);
        if (!selected.equals(configured)) {
            try {
                return connectAt(credentials, selected);
            } catch (RuntimeException ex) {
                // A speed-test winner is not necessarily usable for this owner's account. Keep the configured
                // address as the safe fallback and avoid probing the failed line on every subsequent login.
                lineSelector.failed(ownerSessionKey, configured, selected);
                LOGGER.warn("Lucky5 market selected line login failed: selected={}, fallback={}, errorType={}",
                        selected.getHost(), configured.getHost(), ex.getClass().getSimpleName());
            }
        }
        return connectAt(credentials, configured);
    }

    private Session connectAt(Credentials credentials, URI configured) {
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).followRedirects(HttpClient.Redirect.ALWAYS)
                .connectTimeout(Duration.ofSeconds(15)).build();
        String landing = text(client, request(configured).GET().build());
        Matcher matcher = LOGIN_LINK.matcher(landing);
        URI login = configured.resolve(matcher.find() ? matcher.group(1).replace("&amp;", "&") : "/Member/Login");
        text(client, request(login).GET().build());
        URI base = URI.create(login.getScheme() + "://" + login.getAuthority());
        JsonNode loginResult = postForm(new Session(client, base.toString()), "/Member/DoLogin", Map.of(
                "Account", credentials.account(), "Password", credentials.password()));
        assertSuccess(loginResult, "盘口登录失败");
        text(client, request(base.resolve("/Member/SysNotice?_=" + System.currentTimeMillis())).GET().build());
        text(client, request(base.resolve("/App/Index?_=" + System.currentTimeMillis() + "#!kuaida")).GET().build());
        return new Session(client, base.toString());
    }

    private void invalidateSession(Credentials credentials) {
        sessionCache.remove(sessionCacheKey(credentials));
    }

    private void invalidateSession(Credentials credentials, Session session) {
        sessionCache.remove(sessionCacheKey(credentials), session);
    }

    private AccountSnapshot account(Session session) {
        JsonNode raw = getJson(session, "/Member/GetMemberPrint?_=" + System.currentTimeMillis());
        assertAuthenticated(raw);
        JsonNode data = first(raw, "Data", "data");
        BigDecimal balance = decimal(first(data, "credit_balance", "CreditBalance", "balance", "Balance",
                "member_credit"));
        if (balance == null) throw new MarketProtocolException("盘口余额读取失败", true, List.of());
        String account = text(first(data, "Account", "account", "MemberAccount", "member_account", "UserName",
                "username"));
        return new AccountSnapshot(session.baseUrl(), account, money(balance));
    }

    private String sessionCacheKey(Credentials credentials) {
        String identity = normalizeBase(credentials.url()) + "\u0000" + String.valueOf(credentials.account()).trim()
                + "\u0000" + String.valueOf(credentials.password());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("无法生成盘口会话标识", ex);
        }
    }

    private JsonNode getJson(Session session, String path) {
        return json(session.client(), request(URI.create(session.baseUrl()).resolve(path))
                .header("X-Requested-With", "XMLHttpRequest").GET().build());
    }

    private JsonNode postForm(Session session, String path, Map<String, String> values) {
        String body = values.entrySet().stream().map(item -> encode(item.getKey()) + "=" + encode(item.getValue()))
                .reduce((left, right) -> left + "&" + right).orElse("");
        HttpRequest request = request(URI.create(session.baseUrl()).resolve(path + "?_="
                        + System.currentTimeMillis())).header("X-Requested-With", "XMLHttpRequest")
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        boolean orderWrite = path.equals("/Member/Bet") || path.equals("/Member/BatchBet")
                || path.equals("/Member/CancelMemberBet");
        if (!orderWrite) return json(session.client(), request);
        long startedAt = System.nanoTime();
        String rawResponse = null;
        String error = null;
        int httpStatus = 0;
        try {
            HttpResponse<String> response = session.client().send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            httpStatus = response.statusCode();
            rawResponse = response.body();
            if (httpStatus < 200 || httpStatus >= 300) {
                throw new MarketProtocolException("盘口请求失败：HTTP " + httpStatus,
                        httpStatus >= 500, List.of());
            }
            return objectMapper.readTree(rawResponse);
        } catch (MarketProtocolException ex) {
            error = ex.getMessage();
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            error = "盘口请求被中断";
            throw new MarketProtocolException(error, true, List.of(), ex);
        } catch (Exception ex) {
            if (isTlsValidationFailure(ex)) {
                error = "盘口 HTTPS 证书或域名无效";
                throw new MarketProtocolException(error, false, List.of(), ex);
            }
            error = rawResponse == null ? "盘口请求失败：" + ex.getMessage() : "盘口返回了无法解析的数据";
            throw new MarketProtocolException(error, true, List.of(), ex);
        } finally {
            logMarketRequest(path, request.uri().toString(), values, httpStatus, rawResponse, error,
                    (System.nanoTime() - startedAt) / 1_000_000);
        }
    }

    private void logMarketRequest(String path, String url, Map<String, String> values,
                                  int httpStatus, String rawResponse, String error, long elapsedMs) {
        try {
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("type", path.equals("/Member/CancelMemberBet") ? "退码请求提交" : "提交");
            event.put("player", MDC.get("marketMember"));
            event.put("instruction", MDC.get("marketInstruction"));
            event.put("orderId", MDC.get("marketOrder"));
            event.put("url", url);
            event.put("httpStatus", httpStatus);
            Map<String, String> safeRequest = new LinkedHashMap<>();
            values.forEach((key, value) -> safeRequest.put(key,
                    key.matches("(?i).*(password|passwd|token|cookie|secret|authorization).*") ? "[REDACTED]" : value));
            event.put("request", safeRequest);
            if (rawResponse != null) {
                try {
                    event.put("response", redactMarketResponse(objectMapper.readTree(rawResponse)));
                } catch (Exception ex) {
                    // Non-JSON upstream pages may contain account data; record size, not unredacted HTML.
                    event.put("response", "[NON_JSON length=" + rawResponse.length() + "]");
                }
            }
            if (error != null) event.put("error", error);
            event.put("elapsedMs", elapsedMs);
            MARKET_REQUEST_LOG.info("{}", objectMapper.writeValueAsString(event));
        } catch (Exception ex) {
            LOGGER.error("盘口请求审计日志写入失败 order={} path={}", MDC.get("marketOrder"), path, ex);
        }
    }

    private JsonNode redactMarketResponse(JsonNode node) {
        JsonNode copy = node.deepCopy();
        if (copy.isObject()) {
            ObjectNode object = (ObjectNode) copy;
            object.fields().forEachRemaining(entry -> {
                if (entry.getKey().matches("(?i).*(password|passwd|token|cookie|secret|authorization).*")) {
                    object.put(entry.getKey(), "[REDACTED]");
                } else {
                    object.set(entry.getKey(), redactMarketResponse(entry.getValue()));
                }
            });
        } else if (copy.isArray()) {
            ArrayNode array = (ArrayNode) copy;
            for (int i = 0; i < array.size(); i++) array.set(i, redactMarketResponse(array.get(i)));
        }
        return copy;
    }

    private void assertSuccess(JsonNode payload, String prefix) {
        assertAuthenticated(payload);
        if (number(first(payload, "Status", "status"), 0) != 1) {
            throw new MarketProtocolException(prefix + "：" + text(first(payload, "Data", "data", "message")),
                    false, List.of());
        }
    }

    private void assertAuthenticated(JsonNode payload) {
        int status = number(first(payload, "Status", "status"), Integer.MIN_VALUE);
        String data = text(first(payload, "Data", "data", "message"));
        String normalized = data.toLowerCase(Locale.ROOT);
        boolean explicitSessionFailure = data.contains("别处登录") || data.contains("別處登錄")
                || data.contains("重新登录") || data.contains("重新登錄")
                || data.contains("会话失效") || data.contains("會話失效")
                || data.contains("登录超时") || data.contains("登錄超時")
                || data.contains("未登录") || data.contains("未登錄");
        if (explicitSessionFailure || status == 5 && (normalized.contains("login") || data.contains("登录")
                || data.contains("登錄"))) {
            throw new MarketSessionExpiredException("盘口会话已经失效");
        }
    }

    private HttpRequest.Builder request(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(25)).header("User-Agent", USER_AGENT)
                .header("Accept", "application/json, text/javascript, */*; q=0.01")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
    }

    private String text(HttpClient client, HttpRequest request) {
        try {
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new MarketProtocolException("盘口请求失败：HTTP " + response.statusCode(),
                        response.statusCode() >= 500, List.of());
            }
            return response.body();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new MarketProtocolException("盘口请求被中断", true, List.of(), ex);
        } catch (Exception ex) {
            if (ex instanceof MarketProtocolException protocol) throw protocol;
            if (isTlsValidationFailure(ex)) {
                throw new MarketProtocolException("盘口 HTTPS 证书或域名无效", false, List.of(), ex);
            }
            throw new MarketProtocolException("盘口请求失败：" + ex.getMessage(), true, List.of(), ex);
        }
    }

    private JsonNode json(HttpClient client, HttpRequest request) {
        String body = text(client, request);
        try {
            return objectMapper.readTree(body);
        } catch (Exception ex) {
            throw new MarketProtocolException("盘口返回了无法解析的数据", true, List.of(), ex);
        }
    }

    private JsonNode first(JsonNode input, String... keys) {
        if (input == null || input.isNull()) return null;
        if (input.isObject()) {
            for (String key : keys) if (input.has(key)) return input.get(key);
            Iterator<Map.Entry<String, JsonNode>> fields = input.fields();
            while (fields.hasNext()) {
                JsonNode found = first(fields.next().getValue(), keys);
                if (found != null) return found;
            }
        } else if (input.isArray()) {
            for (JsonNode child : input) {
                JsonNode found = first(child, keys);
                if (found != null) return found;
            }
        }
        return null;
    }

    private JsonNode direct(JsonNode input, String... keys) {
        if (input == null || !input.isObject()) return null;
        for (String key : keys) if (input.has(key)) return input.get(key);
        Iterator<Map.Entry<String, JsonNode>> fields = input.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            for (String key : keys) {
                if (field.getKey().equalsIgnoreCase(key)) return field.getValue();
            }
        }
        return null;
    }

    private BigDecimal decimal(JsonNode value) {
        String normalized = text(value).replace(",", "").replaceAll("[^\\d.-]", "");
        if (normalized.isEmpty()) return null;
        try {
            return new BigDecimal(normalized);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private int number(JsonNode value, int fallback) {
        if (value == null || value.isNull()) return fallback;
        try {
            return value.isNumber() ? value.intValue() : Integer.parseInt(value.asText().trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private String text(JsonNode value) {
        return value == null || value.isNull() ? "" : value.asText("");
    }

    private URI normalizeBase(String value) {
        try {
            String normalized = value != null && value.matches("(?i)^https?://.*") ? value : "https://" + value;
            URI uri = URI.create(normalized);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) throw new IllegalArgumentException();
            return URI.create(uri.getScheme() + "://" + uri.getAuthority() + "/");
        } catch (Exception ex) {
            throw new MarketProtocolException("盘口网址格式不正确", false, List.of(), ex);
        }
    }

    private boolean isTlsValidationFailure(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof SSLHandshakeException) return true;
            current = current.getCause();
        }
        return false;
    }

    private BigDecimal money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private void requireEnabled() {
        if (!realWritesEnabled) {
            throw new MarketProtocolException("真实盘口写入开关未开启", false, List.of());
        }
    }

    void setObjectMapperForTest(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    void setDetailPageExecutorForTest(Executor executor) {
        this.detailPageExecutor = executor;
    }

    void setRealWritesEnabledForTest(boolean enabled) {
        this.realWritesEnabled = enabled;
    }

    void setSerialLookupLogForTest(boolean enabled) {
        this.serialLookupLogEnabled = enabled;
    }

    public record Credentials(String url, String account, String password) {}

    public record BetRequest(String routeItemId, String period, String play, String selection,
                             BigDecimal amount, String guid, boolean xian) {}

    public record BetConfirmation(String routeItemId, String guid, String marketBetId, String serialNo,
                                  int betCount, BigDecimal acceptedAmount, BigDecimal odds) {}

    public record AcceptedBatch(String guid, List<String> routeItemIds, int betCount, BigDecimal acceptedAmount,
                                String serialNo) {
        public AcceptedBatch(String guid, List<String> routeItemIds, int betCount, BigDecimal acceptedAmount) {
            this(guid, routeItemIds, betCount, acceptedAmount, "");
        }
    }

    public record SubmissionBatch(List<BetConfirmation> confirmations, List<AcceptedBatch> acceptedBatches,
                                  BigDecimal balance) {
        public SubmissionBatch(List<BetConfirmation> confirmations, BigDecimal balance) {
            this(confirmations, List.of(), balance);
        }
    }

    public record VerificationBatch(List<BetConfirmation> confirmations, List<AcceptedBatch> unresolvedBatches,
                                    List<VerificationDiagnostic> diagnostics, String lookupStrategy,
                                    int serialAttempts) {
        public VerificationBatch(List<BetConfirmation> confirmations, List<AcceptedBatch> unresolvedBatches,
                                 List<VerificationDiagnostic> diagnostics) {
            this(confirmations, unresolvedBatches, diagnostics, "PERIOD_SCAN", 0);
        }
        public VerificationBatch(List<BetConfirmation> confirmations, List<AcceptedBatch> unresolvedBatches) {
            this(confirmations, unresolvedBatches, List.of());
        }
    }

    /** Counts and reason codes only; never contains credentials, selections or external identifiers. */
    public record VerificationDiagnostic(String reason, int expectedRows, int fetchedPages, int reportedPages,
                                         int rawRows, int validRows, int missingRowsPages, int missingIdentifiers,
                                         int invalidTypeOrAmount, int invalidSelection, int invalidBetCount,
                                         int serialGroups, int claimedGroups, int cancelledGroups,
                                         int sameSizeGroups, int exactGroups) {}

    public record AccountSnapshot(String lineUrl, String displayAccount, BigDecimal balance) {}

    public record CancelRequest(String marketBetId, int betCount) {}

    public record CancelResult(boolean success, String message) {}

    private record BetGroupKey(String play, boolean xian, BigDecimal amount) {}

    private record BetGroup(List<BetRequest> requests, String selections, boolean xian, BigDecimal amount,
                            BigDecimal totalAmount, String guid) {}

    private record ExternalBetRow(String betId, String serialNo, String guid, int dictNoTypeId,
                                  String selection, BigDecimal amount,
                                  int betCount, BigDecimal odds, boolean cancelled) {}

    private record DetailScan(List<ExternalBetRow> rows, int fetchedPages, int reportedPages, int rawRows,
                              int missingRowsPages, int missingIdentifiers, int invalidTypeOrAmount,
                              int invalidSelection, int invalidBetCount, boolean unstablePages) {}

    private record Preflight(Session session) {}

    private record Session(HttpClient client, String baseUrl) {}

    private static final class MarketSessionExpiredException extends MarketProtocolException {

        private MarketSessionExpiredException(String message) {
            super(message, true, List.of());
        }
    }

    public static class MarketProtocolException extends RuntimeException {

        private final boolean retryable;
        private final List<BetConfirmation> confirmations;
        private final boolean submissionUncertain;

        public MarketProtocolException(String message, boolean retryable, List<BetConfirmation> confirmations) {
            this(message, retryable, confirmations, false, null);
        }

        public MarketProtocolException(String message, boolean retryable, List<BetConfirmation> confirmations,
                                       Throwable cause) {
            this(message, retryable, confirmations, false, cause);
        }

        public MarketProtocolException(String message, boolean retryable, List<BetConfirmation> confirmations,
                                       boolean submissionUncertain, Throwable cause) {
            super(message, cause);
            this.retryable = retryable;
            this.confirmations = List.copyOf(confirmations);
            this.submissionUncertain = submissionUncertain;
        }

        public boolean retryable() {
            return retryable;
        }

        public List<BetConfirmation> confirmations() {
            return confirmations;
        }

        public boolean submissionUncertain() {
            return submissionUncertain;
        }
    }
}
