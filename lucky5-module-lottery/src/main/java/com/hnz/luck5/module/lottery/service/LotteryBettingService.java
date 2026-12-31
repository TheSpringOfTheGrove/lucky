package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.framework.common.exception.ServiceException;
import com.hnz.luck5.module.lottery.dal.dataobject.OddDO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.hnz.luck5.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.BET_AMOUNT_ABOVE_MAX;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.BET_CONTENT_INVALID;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.BET_LIMIT_INVALID;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.PLAY_TYPE_DISABLED;

@Service
public class LotteryBettingService {

    private static final String DIGITS = "0123456789";
    private static final int SETTLEMENT_BALL_COUNT = 4;
    private static final int MAX_SINGLE_COMMAND_ITEMS = 10_000;
    private static final int MAX_COMBINED_COMMAND_ITEMS = 100_000;
    private static final String FIVE_POSITION_TWO_ODD_CODE = "regex5d2";
    private static final String POSITION_LABELS = "头千百十尾个五";
    private static final String AMOUNT_VALUE_PATTERN = "(?:\\d+(?:\\.\\d+)?|\\.\\d+)";
    private static final Pattern QUICK_PICK_AMOUNT_SUFFIX = Pattern.compile(
            "(?:各|=|/|[:：])(" + AMOUNT_VALUE_PATTERN + ")$");
    private static final Pattern TRAILING_INTEGER_AMOUNT_POINT = Pattern.compile("((?:各|=)[0-9]+)\\.$");
    private static final Pattern ZERO_PADDED_IMPLICIT_FULL_REVERSE_AMOUNT =
            Pattern.compile("^[0-9]+全倒(?:各|=)0[0-9]+(?:\\.[0-9]+)?$");
    private static final Pattern SPACED_FOUR_POSITION_PATTERN =
            Pattern.compile("^(?=[0-9Xx+\\h]*[Xx+])(?:[0-9Xx+]\\h*){4}$");
    private static final Pattern BASIC_AMOUNTS = Pattern.compile(
            "(?:[大小单双龙虎和]" + AMOUNT_VALUE_PATTERN + ")+");
    private static final Pattern SINGLE_BASIC_AMOUNT = Pattern.compile(
            "([大小单双龙虎和])(" + AMOUNT_VALUE_PATTERN + ")");
    private static final Pattern LEGACY_EXPRESSION_CHARACTERS = Pattern.compile(
            "^[0-9X+\\-。头千百十尾个五倒定合含除取现配一二三四两字位走上奖数组值范围排复式全转乘号位置兄弟重复对大小单双龙虎和]+$");
    private static final Pattern EMPTY_POSITION_EXCLUSION = Pattern.compile(
            "^[一二三四]定除(?:头|千|百|十|尾|个|五)+含[0-9]+");
    private static final Pattern UNPOSITIONED_WALK = Pattern.compile("^[0-9]+走([0-9]+)[二三四]定");
    private static final Pattern COPIED_DIGIT_POOL = Pattern.compile("([0-9]{2,10}?)\\1+");
    private static final String FOUR_FIXED_POSITION_AND_ROTATION_POOLS =
            "((?:[0-9]+[头千百十尾个]){1,3}|(?:[头千百十尾个][0-9]+){1,3})(取|除)?配([0-9]+(?:配[0-9]+)+)";
    private static final Pattern MIXED_FOUR_FIXED =
            Pattern.compile("^" + FOUR_FIXED_POSITION_AND_ROTATION_POOLS + "四定");
    private static final Pattern MIXED_FOUR_FIXED_WITH_LEADING_OR_OMITTED_MODE =
            Pattern.compile("^(四(?:字)?定(?:位)?)?" + FOUR_FIXED_POSITION_AND_ROTATION_POOLS
                    + "(?![0-9配]|五位二定|[一二三四](?:字)?[定现])");
    private static final Pattern FOUR_POSITION_SUM = Pattern.compile("([头千百十尾个]{4})合[0-9]+");
    private static final Pattern MALFORMED_FIXED_SYNTAX = Pattern.compile(
            "[一二三四](?:字)?定(?:位)?定"
                    + "|^(?:[头千百十尾个][0-9]+)+[头千百十尾个][二三四](?:字)?定"
                    + "|^三(?:字)?定(?:位)?配.*(?:取|除)(?:双双重|两双重)"
                    + "|^[二三四](?:字)?定(?:位)?[头千百十尾个]{2,4}(?=[取除])"
                    + "|^四(?:字)?定(?:位)?[头千百十尾个][0-9]+配[0-9]+配[0-9]+"
                    + "|^[0-9]+[头千百十尾个]{2,4}合[0-9]+"
                    + "|(?:取|除)[0-9]+值");
    private static final Pattern SHARED_POSITION_POOL_ONLY = Pattern.compile(
            "^([0-9]+)[头千百十尾个]{2,4}(?=各|=)");
    private static final Pattern ONE_POSITION_THEN_BARE_SUM = Pattern.compile(
            "^([头千百十尾个])[0-9]+([头千百十尾个]{2,3})合[0-9]+");
    private static final Pattern CLOSING_PAIR_POOL = Pattern.compile("^[0-9]+(?:配[0-9]+)+配");
    private static final Pattern STRAY_DIGIT_AFTER_SIBLING_EXCLUSION = Pattern.compile(
            "(除[二两三四]兄弟)[0-9](?=除[0-9]+[头千百十尾个])");
    private static final Pattern LEADING_NUMBER_SUM_FILTER = Pattern.compile("^(?:两|二|三)数合[0-9]+");
    private static final Pattern FOUR_POSITION_ATTRIBUTE_FILTER =
            Pattern.compile("(?:取|除)[大小单双X]{4}(?![大小单双X重])");
    private static final Pattern SINGLE_POSITION_THREE_FIXED =
            Pattern.compile("^([头千百十尾个])[0-9]+三(?:字)?定(?:位)?");
    private static final Pattern REQUIRED_POSITION_SUM = Pattern.compile("取([头千百十尾个]{2,4})合[0-9]+");
    private static final Pattern LEADING_PAIR_POOLS = Pattern.compile("^(除)?配[0-9]+配[0-9]+(?![0-9配])");
    private static final Pattern EXPLICIT_POSITION_SUM_START = Pattern.compile("^(?:取|除)?[千百十个]{2,4}合[0-9]+");
    private static final Pattern LEADING_TWO_NUMBER_SUM_FILTER =
            Pattern.compile("^(?:两|二)数合[0-9]+");
    private static final Pattern SIBLING_ALIAS_WITH_BASE = Pattern.compile(
            "^(?:[0-9]+(?:全)?倒四(?:字)?定"
                    + "|(?:取)?配[0-9]+(?:配[0-9]+){1,3}四(?:字)?定(?:位)?"
                    + "|三(?:字)?定(?:位)?配[0-9]+(?:配[0-9]+){1,2}"
                    + "|(?:[千百十个][0-9]+)+四(?:字)?定(?:位)?(?=(?:取|除)?[千百十个]{2,4}合)"
                    + "|千百十个[0-9]+(?=(?:取|除)?[千百十个]{2,4}合)"
                    + "|[0-9]+(?:千百十)(?![千百十个五]))");
    private static final String COMMAND_AMOUNT_START_PATTERN =
            "(?:(?:各|=)|(?:倒[一二三四]定|[二三四]定倒)/)(?:\\d|\\.\\d)";
    // Amounts are reluctant only when another complete amount-ended command follows. This keeps a
    // separator-free sequence such as "...各0.2" + "112...各0.2" from consuming the next digit pool
    // as part of the first amount, while a standalone amount still expands to its full numeric token.
    private static final Pattern COMMAND_AMOUNT_PATTERN = Pattern.compile(
            "(?:(?:各|=)|(?:倒[一二三四]定|[二三四]定倒)/)"
                    + "(?:\\d+?(?:\\.\\d{1,2}?)?|\\.\\d{1,2}?)"
                    + "(?=$|[，,、；;/@\\s]+|(?=[^，,、；;./@\\s].*?"
                    + COMMAND_AMOUNT_START_PATTERN + "))");
    private static final Pattern COMMAND_SEPARATOR = Pattern.compile("[，,、；;\\r\\n]+|\\\\\\h*\\R");
    private static final String EXPLICIT_REVERSE_FIXED_MODE = "(?:(?:全)?倒[一二两三四1-4](?:字)?定|[二两三四](?:字)?定倒)";
    private static final Pattern NUMERIC_REVERSE_FIXED_MODE = Pattern.compile(
            "(?<=[0-9])((?:全)?倒)([1-4])(?=(?:字)?定)");
    private static final Pattern SHARED_REVERSE_FIXED_CLAUSE = Pattern.compile(
            "\\G([0-9]+" + EXPLICIT_REVERSE_FIXED_MODE + ")[，,、；;\\s]*");
    private static final Pattern SHARED_REVERSE_AMOUNT = Pattern.compile("(?:各|=)" + AMOUNT_VALUE_PATTERN + "$");
    private static final Pattern INHERITED_MULTILINE_SUFFIX = Pattern.compile(
            "^[0-9]+((?:上奖四(?:字)?定|[二三四](?:字)?现|倒|" + EXPLICIT_REVERSE_FIXED_MODE + ")(?:各|=)"
                    + AMOUNT_VALUE_PATTERN + ")$");
    private static final Pattern INHERITED_REVERSE_SUFFIX = Pattern.compile(
            "^[0-9]+(" + EXPLICIT_REVERSE_FIXED_MODE + "|(?:全)?倒)(.*?)([各=]"
                    + AMOUNT_VALUE_PATTERN + ")$");
    private static final Pattern REVERSE_WITHOUT_AMOUNT = Pattern.compile(
            "^[0-9]+(?:" + EXPLICIT_REVERSE_FIXED_MODE + "|(?:全)?倒)(?:各|=)$");
    private static final Pattern INHERITED_FOUR_DIGIT_SLASH = Pattern.compile(
            "^[0-9]{4}/(" + AMOUNT_VALUE_PATTERN + ")$");
    private static final Map<Character, Integer> POSITION_INDEX = Map.of(
            '头', 0, '千', 0, '百', 1, '十', 2, '尾', 3, '个', 3, '五', 4);
    private static final Map<Character, Integer> CHINESE_COUNT = Map.of('一', 1, '二', 2, '三', 3, '四', 4);

    public record ParsedBet(String play, String selection, BigDecimal amount, BigDecimal odds) {
    }

    /**
     * Keeps the original sub-command next to its expanded selections. This lets persistence snapshot
     * the exact accepted interpretation once, rather than parsing the text again at query or settlement time.
     */
    public record ParsedCommand(String content, List<ParsedBet> items) {
    }

    public record RejectedCommand(String content, ServiceException error) {
    }

    public record RoomCommands(List<ParsedCommand> accepted, List<RejectedCommand> rejected) {
    }

    public record QuickPickSelection(String selection, BigDecimal amount) {
    }

    public record QuickPickPreview(List<QuickPickSelection> items, String content, String amountPrefix,
                                   BigDecimal unitAmount) {

        public boolean amountsInTenths() {
            return items.stream().allMatch(item -> item.amount().stripTrailingZeros().scale() <= 1);
        }
    }

    public record DrawResult(String result, List<Integer> digits, String bigSmall, String oddEven,
                             String dragonTiger) {
    }

    public List<ParsedBet> parse(String rawContent, List<OddDO> odds) {
        List<ParsedBet> result = new ArrayList<>();
        for (ParsedCommand command : parseCommands(rawContent, odds)) {
            result.addAll(command.items());
            if (result.size() > MAX_COMBINED_COMMAND_ITEMS) {
                throw exception(BET_LIMIT_INVALID);
            }
        }
        return result;
    }

    public List<ParsedCommand> parseCommands(String rawContent, List<OddDO> odds) {
        return parseCommands(rawContent, new BetPricing(odds, false));
    }

    public RoomCommands parseRoomCommands(String rawContent, List<OddDO> odds, Predicate<ParsedBet> allowedPlay) {
        return parseRoomCommands(rawContent, new BetPricing(odds, false), allowedPlay);
    }

    private RoomCommands parseRoomCommands(String rawContent, BetPricing pricing, Predicate<ParsedBet> allowedPlay) {
        List<String> commands;
        try {
            commands = splitCommands(rawContent);
        } catch (ServiceException error) {
            commands = splitRoomCommandAtSeparators(trimCommandSeparators(rawContent));
            if (!BET_CONTENT_INVALID.getCode().equals(error.getCode()) || commands.isEmpty()) throw error;
        }
        var pending = new ArrayDeque<>(commands);
        List<ParsedCommand> accepted = new ArrayList<>();
        List<RejectedCommand> rejected = new ArrayList<>();
        int itemCount = 0;
        while (!pending.isEmpty()) {
            String command = pending.removeFirst();
            List<ParsedBet> items;
            try {
                items = parseSingle(command, pricing);
                if (!items.stream().allMatch(allowedPlay)) throw exception(PLAY_TYPE_DISABLED);
            } catch (NoMatchingSelections error) {
                rejected.add(new RejectedCommand(command, exception(BET_CONTENT_INVALID)));
                continue;
            } catch (ServiceException error) {
                if (BET_CONTENT_INVALID.getCode().equals(error.getCode())) {
                    List<String> parts = splitRoomCommandAtSeparators(command);
                    if (!parts.isEmpty()) {
                        for (int index = parts.size() - 1; index >= 0; index--) pending.addFirst(parts.get(index));
                        continue;
                    }
                } else if (!Set.of(BET_LIMIT_INVALID.getCode(), BET_AMOUNT_ABOVE_MAX.getCode(),
                        PLAY_TYPE_DISABLED.getCode()).contains(error.getCode())) {
                    throw error;
                }
                rejected.add(new RejectedCommand(command, error));
                continue;
            }
            itemCount += items.size();
            if (itemCount > MAX_COMBINED_COMMAND_ITEMS) throw exception(BET_LIMIT_INVALID);
            accepted.add(new ParsedCommand(command, items));
        }
        if (itemCount == 0) throw rejected.isEmpty() ? exception(BET_CONTENT_INVALID) : rejected.get(0).error();
        return new RoomCommands(List.copyOf(accepted), List.copyOf(rejected));
    }

    private List<String> splitRoomCommandAtSeparators(String command) {
        List<String> explicit = splitExplicitCommands(command);
        if (explicit.size() <= 1) return List.of();

        // Keep grouped numbers with a shared amount together, even if a later command is invalid.
        Matcher amounts = COMMAND_AMOUNT_PATTERN.matcher(command);
        Matcher separators = COMMAND_SEPARATOR.matcher(command);
        while (amounts.find()) {
            if (!separators.region(amounts.end(), command.length()).find()
                    || !command.substring(amounts.end(), separators.start()).isBlank()) continue;
            String rest = command.substring(separators.end()).strip();
            if (!rest.isEmpty()) {
                return List.of(command.substring(0, amounts.end()).strip(), rest).stream()
                        .flatMap(part -> splitSharedAmountCommands(part).stream()).toList();
            }
        }
        return explicit;
    }

    private List<ParsedCommand> parseCommands(String rawContent, BetPricing pricing) {
        List<String> commands = splitCommands(rawContent);
        List<ParsedCommand> result = new ArrayList<>();
        int itemCount = 0;
        for (String command : commands) {
            if (pricing.preview() && commands.size() > 1 && hasZeroPaddedFullReverseAmount(command)) continue;
            List<ParsedBet> items;
            try {
                items = parseSingle(command, pricing);
            } catch (NoMatchingSelections ignored) {
                if (pricing.preview() && commands.size() == 1) return List.of();
                throw exception(BET_CONTENT_INVALID);
            }
            itemCount += items.size();
            if (itemCount > MAX_COMBINED_COMMAND_ITEMS) throw exception(BET_LIMIT_INVALID);
            result.add(new ParsedCommand(command, items));
        }
        if (itemCount == 0 && (!pricing.preview() || result.isEmpty())) throw exception(BET_CONTENT_INVALID);
        return result;
    }

    public QuickPickPreview previewQuickPickInput(String rawContent) {
        String content = trimCommandSeparators(rawContent);
        String normalized = normalize(content);
        Matcher suffix = QUICK_PICK_AMOUNT_SUFFIX.matcher(normalizeTerminalAmountPoint(content));
        boolean hasSuffix = suffix.find();
        boolean priced = hasSuffix || BASIC_AMOUNTS.matcher(normalized).matches()
                || content.chars().anyMatch(c -> c == '各' || c == '=' || c == ':' || c == '：');
        String amountPrefix = normalized.matches("[大小单双龙虎和]") ? content : content + "各";
        BetPricing previewPricing = new BetPricing(List.of(), true);
        List<String> explicit = splitExplicitCommands(content);
        // A separated reverse clause missing its amount must not hide earlier complete commands.
        boolean incompleteTail = explicit.size() > 1
                && REVERSE_WITHOUT_AMOUNT.matcher(explicit.get(explicit.size() - 1)).matches()
                && explicit.subList(0, explicit.size() - 1).stream().anyMatch(this::hasAmountSuffix);
        List<ParsedCommand> commands = incompleteTail
                ? parseRoomCommands(content, previewPricing, bet -> true).accepted()
                : parseCommands(priced ? content : amountPrefix + "1", previewPricing);
        List<QuickPickSelection> items = commands.stream().flatMap(command -> command.items().stream())
                .map(bet -> new QuickPickSelection(bet.selection(), bet.amount())).toList();
        if (!priced) {
            return new QuickPickPreview(items, content, amountPrefix, null);
        }

        if (commands.size() == 1 && !items.isEmpty()) {
            Matcher basic = SINGLE_BASIC_AMOUNT.matcher(normalized);
            if (basic.matches()) {
                return new QuickPickPreview(items, content, basic.group(1), items.get(0).amount());
            }
            if (hasSuffix && !content.substring(0, suffix.start()).matches("(?s).*[各=:：].*")) {
                BigDecimal unitAmount = new BigDecimal(suffix.group(1));
                if (items.stream().allMatch(item -> item.amount().compareTo(unitAmount) == 0)) {
                    return new QuickPickPreview(items, content, content.substring(0, suffix.start(1)), unitAmount);
                }
            }
        }
        return new QuickPickPreview(items, content, null, null);
    }

    /**
     * Splits a combined room command for display without changing its text or removing duplicate subcommands.
     */
    public List<String> splitCommandsForDisplay(String rawContent) {
        return List.copyOf(splitCommands(rawContent));
    }

    /** Expands shared suffixes for a receipt while retaining fully written commands as submitted. */
    public String completeCommandsForReceipt(String content) {
        List<String> groups;
        try {
            groups = splitCommandGroups(content);
        } catch (ServiceException ignored) {
            return content;
        }
        List<String> commands = groups.stream()
                .flatMap(group -> splitSharedAmountCommands(group).stream()).toList();
        return commands.size() > groups.size() ? String.join("\n", commands) : content;
    }

    private List<ParsedBet> parseSingle(String rawContent, BetPricing pricing) {
        rawContent = normalizeTerminalAmountPoint(rawContent);
        if (hasZeroPaddedFullReverseAmount(rawContent)) throw exception(BET_CONTENT_INVALID);
        validateFixedSyntax(rawContent);
        validateQuickTranslationStructure(normalize(rawContent));
        List<ParsedBet> quickTranslation = parseQuickTranslation(rawContent, pricing);
        if (quickTranslation != null) return quickTranslation;
        List<ParsedBet> fixedGroups = parseFixedPatternGroups(rawContent, pricing);
        if (fixedGroups != null) return fixedGroups;
        String content = expandNumericFixedShorthand(normalizeReverseFixedAlias(
                normalizeReferenceAmountAlias(normalize(rawContent))));
        validateOppositePairTokens(content);
        if (content.isBlank()) {
            throw exception(BET_CONTENT_INVALID);
        }
        if (isLegacyEmptyPositionExclusion(content)) {
            // The legacy room accepts a position-exclusion token with no digit pool as a zero-selection
            // sub-command (for example "四定除千含..."). Keep it in the command snapshot, but never
            // let the dangling position token be ignored while the remaining filters expand to real bets.
            return List.of();
        }
        // Four consecutive size/parity attributes each constrain one fixed position.
        // Keep shorter combinations as independent basic bets.
        Matcher fourAttributes = Pattern.compile(
                "^([大小单双]{4})(?:[大小单双]{4})?各(" + AMOUNT_VALUE_PATTERN + ")$")
                .matcher(content);
        if (fourAttributes.matches()) {
            StringBuilder positioned = new StringBuilder();
            String positions = "千百十个";
            for (int index = 0; index < positions.length(); index++) {
                String digits = switch (fourAttributes.group(1).charAt(index)) {
                    case '大' -> "56789";
                    case '小' -> "01234";
                    case '单' -> "13579";
                    case '双' -> "02468";
                    default -> throw exception(BET_CONTENT_INVALID);
                };
                positioned.append(positions.charAt(index)).append(digits);
            }
            positioned.append("各").append(fourAttributes.group(2));
            return parseReference(positioned.toString(), pricing).stream().map(IndexedBet::bet).toList();
        }
        List<IndexedBet> values = new ArrayList<>();
        values.addAll(parseReference(content, pricing));

        // A trailing visual filter such as "除小小小大各0.3" is part of a positioning expression, not four
        // standalone 大小 bets. Require a real token boundary so the matcher cannot restart in the middle of a
        // 取/除 filter chain.
        Matcher groupMatcher = Pattern.compile(
                        "(?<![取除大小单双龙虎和X])([大小单双龙虎和]{2,})各(" + AMOUNT_VALUE_PATTERN + ")")
                .matcher(content);
        while (groupMatcher.find()) {
            BigDecimal amount = amount(groupMatcher.group(2));
            for (char selection : groupMatcher.group(1).toCharArray()) {
                values.add(new IndexedBet(groupMatcher.start(), basicBet(String.valueOf(selection), amount, pricing)));
            }
        }

        Matcher basicMatcher = Pattern.compile("(大|小|单|双|龙|虎|和)(" + AMOUNT_VALUE_PATTERN + ")")
                .matcher(content);
        while (basicMatcher.find()) {
            values.add(new IndexedBet(basicMatcher.start(), basicBet(basicMatcher.group(1), amount(basicMatcher.group(2)), pricing)));
        }

        Matcher fixedMatcher = Pattern.compile(
                "(\\d{1,4})定(?:位)?(?:=|/|:)(" + AMOUNT_VALUE_PATTERN + ")").matcher(content);
        while (fixedMatcher.find()) {
            String selection = fixedMatcher.group(1);
            int count = selection.length();
            values.add(new IndexedBet(fixedMatcher.start(), configuredBet(chineseCount(count) + "定位", selection,
                    amount(fixedMatcher.group(2)), "regex" + count + "d", pricing)));
        }

        Matcher numberMatcher = Pattern.compile(
                "(?:号码|号|现)?(\\d{1,4})(?:现)?(?:=|/|:)(" + AMOUNT_VALUE_PATTERN + ")")
                .matcher(content);
        while (numberMatcher.find()) {
            String selection = numberMatcher.group(1);
            boolean fourSame = selection.length() == 4 && selection.chars().distinct().count() == 1;
            String play = fourSame ? "四条" : chineseCount(selection.length()) + "字现";
            String code = fourSame ? "regex4d4" : switch (selection.length()) {
                case 1 -> "regex1d";
                case 2 -> "regex2x";
                case 3 -> "regex3x";
                default -> "regex4x";
            };
            values.add(new IndexedBet(numberMatcher.start(), configuredBet(play, selection,
                    amount(numberMatcher.group(2)), code, pricing)));
        }

        Map<String, IndexedBet> unique = new LinkedHashMap<>();
        values.stream().sorted(Comparator.comparingInt(IndexedBet::index)).forEach(item -> {
            ParsedBet bet = item.bet();
            unique.put(item.index() + ":" + bet.play() + ":" + bet.selection() + ":" + bet.amount(), item);
        });
        List<ParsedBet> result = unique.values().stream().map(IndexedBet::bet).toList();
        if (result.isEmpty()) {
            throw exception(BET_CONTENT_INVALID);
        }
        if (result.size() > MAX_SINGLE_COMMAND_ITEMS) {
            throw exception(BET_LIMIT_INVALID);
        }
        return result;
    }

    private boolean isLegacyEmptyPositionExclusion(String content) {
        int amountAt = content.lastIndexOf('各');
        String expression = amountAt < 0 ? content : content.substring(0, amountAt);
        return EMPTY_POSITION_EXCLUSION.matcher(expression).find();
    }

    /**
     * Parses the documented quick-translation grammar before the historical room aliases. When both
     * grammars can read the same text, this grammar deliberately wins.
     */
    private List<ParsedBet> parseQuickTranslation(String rawContent, BetPricing pricing) {
        String raw = rawContent == null ? "" : rawContent.trim();
        Matcher reverseSlashAmount = Pattern.compile(
                "^(.*(?:倒[一二三四]定|[二三四]定倒))/(" + AMOUNT_VALUE_PATTERN + ")$").matcher(raw);
        if (reverseSlashAmount.matches()) {
            raw = reverseSlashAmount.group(1) + "各" + reverseSlashAmount.group(2);
        }
        Matcher legacySlashAmount = Pattern.compile(
                "^(.+(?:[Xx+]|走|跑|移|上奖|配|定|现|含|取|除|合).*)/(" + AMOUNT_VALUE_PATTERN + ")$")
                .matcher(raw);
        if (legacySlashAmount.matches()) {
            raw = legacySlashAmount.group(1) + "各" + legacySlashAmount.group(2);
        }
        Matcher amountMatcher = Pattern.compile(
                "(?s)^(.*?)(?:各|=)(" + AMOUNT_VALUE_PATTERN + ")$").matcher(raw);
        if (!amountMatcher.matches()) {
            if (raw.contains("=")) throw exception(BET_CONTENT_INVALID);
            return null;
        }
        BigDecimal perBetAmount = amount(amountMatcher.group(2));
        String rawExpression = amountMatcher.group(1).trim();
        if (rawExpression.isEmpty()) throw exception(BET_CONTENT_INVALID);

        String[] lines = rawExpression.split("\\R+", -1);
        if (lines.length > 1) {
            List<ParsedBet> result = new ArrayList<>();
            boolean allDocumentLines = true;
            for (String line : lines) {
                if (line.isBlank()) continue;
                List<ParsedBet> parsedLine = parseQuickTranslationLine(line, perBetAmount, pricing);
                if (parsedLine == null) {
                    allDocumentLines = false;
                    break;
                }
                result.addAll(parsedLine);
            }
            if (allDocumentLines && !result.isEmpty()) return result;
            if (!rawExpression.contains("*")) throw exception(BET_CONTENT_INVALID);
            return null;
        }

        List<ParsedBet> parsedLine = parseQuickTranslationLine(rawExpression, perBetAmount, pricing);
        if (parsedLine != null) return parsedLine;
        if (rawExpression.matches(".*[，,、；;].*") && !rawExpression.contains("*")) {
            throw exception(BET_CONTENT_INVALID);
        }
        return null;
    }

    private List<ParsedBet> parseQuickTranslationLine(String rawExpression, BigDecimal perBetAmount,
                                                       BetPricing pricing) {
        String[] pieces = rawExpression.split("[，,、；;\\s]+", -1);
        if (pieces.length > 1 && !SPACED_FOUR_POSITION_PATTERN.matcher(rawExpression).matches()) {
            List<DocBase> direct = new ArrayList<>();
            boolean allDirect = true;
            for (String piece : pieces) {
                if (piece.isBlank()) continue;
                String normalizedPiece = normalizeQuickTranslation(piece);
                DocBase base = parseDocumentDirectBase(normalizedPiece);
                if (base == null || base.consumed() != normalizedPiece.length()) {
                    allDirect = false;
                    break;
                }
                direct.add(base);
            }
            if (allDirect && !direct.isEmpty()) {
                List<ParsedBet> result = new ArrayList<>();
                for (DocBase base : direct) result.addAll(documentBets(base, perBetAmount, pricing));
                return result;
            }
            boolean allIndependentDocumentExpressions = Arrays.stream(pieces)
                    .filter(piece -> !piece.isBlank())
                    .allMatch(this::isCompleteDocumentExpression);
            if (allIndependentDocumentExpressions) throw exception(BET_CONTENT_INVALID);
            if (rawExpression.matches(".*[，,、；;].*")) return null;
        }

        String expression = normalizeQuickTranslation(rawExpression);
        DocBase implicitTailBranch = parseLegacyImplicitTailPositionBranch(expression);
        if (implicitTailBranch != null) {
            return documentBets(implicitTailBranch, perBetAmount, pricing);
        }
        DocBase base = parseDocumentBase(expression);
        if (base == null) return null;
        String filters = expression.substring(base.consumed());
        if (!validateDocumentFilters(filters)) return null;
        List<String> selections = applyFilters(base.selections(), expression, "四字现".equals(base.play()));
        return documentBets(new DocBase(selections, base.play(), base.code(), expression.length()),
                perBetAmount, pricing);
    }

    /**
     * The reference room has a legacy branch for an actionless position pool placed after an opposite-pair
     * exclusion. Once a value-range take starts that branch, the earlier filter chain is no longer part of it;
     * the opposite-pair token is positive and the trailing position token is negative. An explicit 取/除 before
     * the position pool does not use this compatibility branch.
     */
    private DocBase parseLegacyImplicitTailPositionBranch(String expression) {
        Matcher mode = Pattern.compile("^([二三四])定").matcher(expression);
        if (!mode.find()) return null;
        Matcher tail = Pattern.compile("((?:(?:头|千|百|十|尾|个)+[0-9]+)+)$").matcher(expression);
        if (!tail.find() || tail.start() == 0) return null;
        char preceding = expression.charAt(tail.start() - 1);
        if (preceding == '取' || preceding == '除') return null;

        String beforeTail = expression.substring(0, tail.start());
        int valueBranch = beforeTail.lastIndexOf("取值");
        int excludedOpposite = beforeTail.lastIndexOf("除对数");
        if (valueBranch < mode.end() || excludedOpposite < valueBranch) return null;

        String filters = beforeTail.substring(valueBranch);
        int branchOpposite = filters.lastIndexOf("除对数");
        filters = filters.substring(0, branchOpposite) + "取对数"
                + filters.substring(branchOpposite + "除对数".length());
        String branchExpression = mode.group() + filters + "除" + tail.group(1);
        int count = CHINESE_COUNT.get(mode.group(1).charAt(0));
        List<String> selections = applyFilters(fullFixedSpace(count), branchExpression);
        return new DocBase(selections, chineseCount(count) + "定位", "regex" + count + "d", expression.length());
    }

    private List<ParsedBet> documentBets(DocBase base, BigDecimal amount, BetPricing pricing) {
        BigDecimal rate = pricing.configuredRate(base.code(), amount);
        if (base.selections().isEmpty()) throw new NoMatchingSelections();
        List<String> selections = new ArrayList<>(new java.util.TreeSet<>(base.selections()));
        if (selections.size() > MAX_SINGLE_COMMAND_ITEMS) throw exception(BET_LIMIT_INVALID);
        return selections.stream().map(selection -> new ParsedBet(base.play(), selection, amount, rate))
                .toList();
    }

    private boolean isCompleteDocumentExpression(String rawExpression) {
        String expression = normalizeQuickTranslation(rawExpression);
        DocBase base = parseDocumentBase(expression);
        return base != null && validateDocumentFilters(expression.substring(base.consumed()));
    }

    private void validateFixedSyntax(String rawContent) {
        // Check the player's word order before the compatibility rules move modes and pools.
        String command = rawContent.replaceAll("\\h+", "");
        if (MALFORMED_FIXED_SYNTAX.matcher(command).find()) throw exception(BET_CONTENT_INVALID);

        Matcher pool = SHARED_POSITION_POOL_ONLY.matcher(command);
        if (pool.find() && pool.group(1).chars().distinct().count() != pool.group(1).length()) {
            throw exception(BET_CONTENT_INVALID);
        }

        // A disjoint sum after a single position pool needs a mode, a take/exclude marker,
        // or a sum over all four positions to establish the rest of the layout.
        Matcher disjointSum = ONE_POSITION_THEN_BARE_SUM.matcher(command);
        if (disjointSum.find() && explicitFixedCount(command) == null && !hasFourPositionSum(command)
                && !positionIndexes(disjointSum.group(2)).contains(POSITION_INDEX.get(disjointSum.group(1).charAt(0)))) {
            throw exception(BET_CONTENT_INVALID);
        }
    }

    private void validateQuickTranslationStructure(String content) {
        if (content.matches("^[0-9]{1,4}各0[0-9]+$")) {
            throw exception(BET_CONTENT_INVALID);
        }
        if (content.matches("^[0-9]{1,4}各\\.[0-9]+$")) {
            throw exception(BET_CONTENT_INVALID);
        }
        Matcher positionPool = Pattern.compile("(?:头|千|百|十|尾|个|五)+([0-9]+)")
                .matcher(content);
        while (positionPool.find()) {
            String digits = positionPool.group(1);
            if (digits.chars().distinct().count() != digits.length()) {
                throw exception(BET_CONTENT_INVALID);
            }
        }
        Matcher numberSumPool = Pattern.compile("(?:两|三|四)数合([0-9]+)")
                .matcher(content);
        while (numberSumPool.find()) {
            String digits = numberSumPool.group(1);
            if (digits.chars().distinct().count() != digits.length()) {
                throw exception(BET_CONTENT_INVALID);
            }
        }
        boolean positionFirstWalkWithoutMode = Pattern.compile(
                "^(?:头|千|百|十|尾|个)+[0-9]+走[0-9]+(?=(?:各|=))")
                .matcher(content).find();
        boolean reverseModeJunk = Pattern.compile("倒(?:两|一|二|三|四)定[0-9]+").matcher(content).find();
        boolean bareShapePrefix = Pattern.compile("^(?:两双重|双双重|双重|三重|四重|(?:二|两|三|四)?兄弟)")
                .matcher(content).find();
        boolean malformedValue = Pattern.compile("值0[0-9]+").matcher(content).find();
        boolean malformedSumJoin = content.contains("合两数合") || content.contains("合二数合")
                || content.contains("合三数合") || content.contains("合四数合");
        boolean implicitMultiDigitUpper = Pattern.compile("^[0-9]{2,}上奖(?:各|=)").matcher(content).find();
        boolean malformedBrother = Pattern.compile("(?:取|除)(?:二|两|三|四)?兄(?!弟)|弟弟|(?:二|两|三|四){2,}兄弟")
                .matcher(content).find();
        boolean duplicateSumPosition = Pattern.compile("([头千百十尾个五])\\1+合").matcher(content).find();
        boolean danglingPositionAction = Pattern.compile("(?:取|除)(?:头|千|百|十|尾|个|五)+(?:取|除)")
                .matcher(content).find();
        boolean leadingJunkBeforePositionAction = Pattern.compile("^[0-9]+(?:取|除)(?:头|千|百|十|尾|个|五)")
                .matcher(content).find();
        boolean malformedRepeat = content.contains("二重");
        // A full-reverse base may be followed immediately by a number-sum filter, for example
        // "...四定全倒两数合468". Do not mistake the leading 两/二/三/四 of that filter for an
        // incomplete reverse play token such as "倒两".
        boolean missingReverseMode = Pattern.compile("倒(?:一(?!定)|[二三四两](?!定|数合))")
                .matcher(content).find();
        boolean modeWithoutBase = Pattern.compile("^[二三四]定(?:各|=)").matcher(content).find();
        boolean modeBeforeBareNumberPool = Pattern.compile("^[二三四]定[0-9]+(?:各|=)")
                .matcher(content).find();
        boolean pairedTwoFixedWithTrailingFilters = Pattern.compile(
                "^(?:取|除)?配[0-9]+配[0-9]+二定(?!各|=)")
                .matcher(content).find();
        boolean danglingAction = Pattern.compile("(?:取|除)(?=各|=)").matcher(content).find();
        boolean mixedHeadSumAlias = Pattern.compile("^头(?:百|十|尾|个|五)+合").matcher(content).find();
        boolean isolatedLeadingPositionPool = Pattern.compile(
                "^[0-9]+(?:头|千|百|十|尾|个|五)[0-9]+(?=(?:取|除|含|值|各|=))")
                .matcher(content).find();
        boolean leadingPoolBeforeExplicitMode = !content.contains("配") && Pattern.compile(
                "^[0-9]+(?:(?:头|千|百|十|尾|个|五)+[0-9]+)+(?:四定|四字定)")
                .matcher(content).find();
        boolean unscopedShapeAfterPairing = Pattern.compile(
                "(?:取|除)配[0-9]+(?:配[0-9]+)+(?:两双重|双双重|双重|三重|四重)")
                .matcher(content).find();
        boolean danglingPositionLabels = Pattern.compile(
                "(?:头|千|百|十|尾|个|五){2,}[0-9]+(?:头|千|百|十|尾|个|五){2,}(?=(?:取|除|含|值|各|=))")
                .matcher(content).find();
        boolean duplicatedBareBrother = content.contains("兄弟兄弟");
        boolean attributeAfterRepeat = Pattern.compile("(?:两双重|双双重|双重|三重|四重)[大小单双]")
                .matcher(content).find();
        boolean excessiveAmountPrecision = Pattern.compile("(?:各|=)\\d+\\.\\d{2,}$")
                .matcher(content).find();
        boolean leadingDotReverseAmount = Pattern.compile(
                "^[0-9]{4}倒(?:各|=)\\.\\d+$")
                .matcher(content).find();
        // The short 倒 form accepts a decimal digit pool. Longer inventories need an explicit rotation form.
        boolean oversizedBareReversePool = Pattern.compile("^[0-9]{11,}倒(?:各|=)")
                .matcher(content).find();
        boolean bareSibling = Pattern.compile("(?:取|除)兄弟").matcher(content).find();
        Matcher sharedPositionPool = Pattern.compile("^(?:头百十尾|千百十个)[0-9]+")
                .matcher(content);
        Matcher laterPositionFilter = Pattern.compile("(?:取|除)(?:头|千|百|十|尾|个)[0-9]+")
                .matcher(content);
        boolean sharedPositionPoolThenPositionFilter = sharedPositionPool.find()
                && laterPositionFilter.find(sharedPositionPool.end())
                // A trailing position filter is valid once all sum filters have been declared. Keep
                // rejecting the historically malformed word order that resumes position-sum clauses
                // after a position filter, because that otherwise changes the filter branch silently.
                && Pattern.compile("(?:头|千|百|十|尾|个){1,4}合[0-9]+")
                .matcher(content.substring(laterPositionFilter.end())).find();
        boolean multiplePositionFiltersAfterContains = false;
        Matcher containsFilter = Pattern.compile("含[0-9]+").matcher(content);
        if (containsFilter.find()) {
            Matcher positionFilter = Pattern.compile("(?:取|除)(?:头|千|百|十|尾|个)[0-9]+")
                    .matcher(content.substring(containsFilter.end()));
            int positionFilterCount = 0;
            while (positionFilter.find()) positionFilterCount++;
            multiplePositionFiltersAfterContains = positionFilterCount > 1;
        }
        boolean inheritedFullAttribute = Pattern.compile("(?:取|除)全[大小单双]全[大小单双]")
                .matcher(content).find();
        boolean digitPoolAroundGroupedPositions = Pattern.compile(
                "^[0-9]+(?:头|千|百|十|尾|个|五){2,}[0-9]+")
                .matcher(content).find();
        boolean unscopedShapeAfterNumberSum = Pattern.compile(
                "(?:两|三|四)数合[0-9]+(?:两双重|双双重|双重|三重|四重|[二三四两]兄弟)")
                .matcher(content).find();
        boolean directNumberPoolFourFixed = Pattern.compile("^[0-9]+四定(?:各|=)")
                .matcher(content).find();
        if (positionFirstWalkWithoutMode || reverseModeJunk
                || bareShapePrefix || malformedValue || malformedSumJoin || implicitMultiDigitUpper
                || malformedBrother || duplicateSumPosition || danglingPositionAction
                || leadingJunkBeforePositionAction || malformedRepeat || missingReverseMode
                || modeWithoutBase || modeBeforeBareNumberPool || pairedTwoFixedWithTrailingFilters
                || danglingAction || mixedHeadSumAlias || isolatedLeadingPositionPool
                || leadingPoolBeforeExplicitMode
                || unscopedShapeAfterPairing || danglingPositionLabels || duplicatedBareBrother
                || attributeAfterRepeat || excessiveAmountPrecision || leadingDotReverseAmount || oversizedBareReversePool
                || bareSibling || sharedPositionPoolThenPositionFilter
                || multiplePositionFiltersAfterContains
                || inheritedFullAttribute || digitPoolAroundGroupedPositions
                || unscopedShapeAfterNumberSum || directNumberPoolFourFixed) {
            throw exception(BET_CONTENT_INVALID);
        }
        Matcher standaloneAttributes = Pattern.compile(
                "^([大小单双龙虎和]+)(?:各|=)(" + AMOUNT_VALUE_PATTERN + ")$").matcher(content);
        if (standaloneAttributes.matches() && standaloneAttributes.group(1).length() > 4
                && standaloneAttributes.group(1).length() != 8) {
            throw exception(BET_CONTENT_INVALID);
        }

        int attributePositions = content.contains("五位二定") ? 5 : 4;
        Matcher attributeFilter = Pattern.compile(
                "(?:取|除)([大小单双X+]{2,5})(?![大小单双X+重])").matcher(content);
        while (attributeFilter.find()) {
            if (attributeFilter.group(1).length() != attributePositions) {
                throw exception(BET_CONTENT_INVALID);
            }
        }

        boolean incompleteThreeRule = Pattern.compile("(?:取|除)三(?!重|兄弟|数合)")
                .matcher(content).find();
        boolean incompleteFourRule = Pattern.compile("(?:取|除)四(?!重|兄弟|数合|[大小单双])")
                .matcher(content).find();
        boolean bareSumRule = Pattern.compile("(?<![头千百十尾个五数])合[0-9]+")
                .matcher(content).find();
        boolean repeatedFullReverse = Pattern.compile("全倒.*全倒").matcher(content).find();
        boolean malformedSiblingRule = Pattern.compile("(?:取|除)(?:二|两|三|四)?弟")
                .matcher(content).find();
        if (content.contains("取除")
                || Pattern.compile("(?<![两二三四])数合[0-9]+").matcher(content).find()
                || bareSumRule || repeatedFullReverse || malformedSiblingRule
                || incompleteThreeRule || incompleteFourRule) {
            throw exception(BET_CONTENT_INVALID);
        }

        Matcher positionedBase = Pattern.compile(
                "^(?:取|除)?((?:(?:千|百|十|个|五)+[0-9]+)+)(?:五位二定|[二三四]定)")
                .matcher(content);
        if (positionedBase.find()) {
            Set<Integer> declaredPositions = new HashSet<>();
            Matcher declaration = Pattern.compile("((?:千|百|十|个|五)+)[0-9]+")
                    .matcher(positionedBase.group(1));
            while (declaration.find()) {
                for (char label : declaration.group(1).toCharArray()) {
                    Integer position = POSITION_INDEX.get(label);
                    if (position != null && !declaredPositions.add(position)) {
                        throw exception(BET_CONTENT_INVALID);
                    }
                }
            }
        }
    }

    private DocBase parseDocumentBase(String expression) {
        Matcher fiveReverse = Pattern.compile("^([0-9]+)倒五位二定").matcher(expression);
        if (fiveReverse.find()) {
            String inventory = fiveReverse.group(1);
            if (inventory.length() < 2) throw exception(BET_CONTENT_INVALID);
            return new DocBase(reverseFixedSpace(inventory, 2, 5, true), "五位二定",
                    FIVE_POSITION_TWO_ODD_CODE, fiveReverse.end());
        }

        Matcher implicitUpper = Pattern.compile("^([0-9]+)上奖(?:(\\d+)组)?$").matcher(expression);
        if (implicitUpper.matches()) {
            String upperDigits = implicitUpper.group(1);
            if (implicitUpper.group(2) == null && upperDigits.length() == 1) {
                return new DocBase(singleDigitUpperPrizeSelections(upperDigits.charAt(0)),
                        "二定位", "regex2d", expression.length());
            }
            int requested = implicitUpper.group(2) == null ? 40 : Integer.parseInt(implicitUpper.group(2));
            if (requested <= 0) throw exception(BET_CONTENT_INVALID);
            List<String> selections = fullFixedSpace(4).stream()
                    .filter(value -> matchesUpperPrizeInventory(value, Set.of(), upperDigits))
                    .sorted()
                    .limit(requested)
                    .toList();
            if (selections.size() < requested) throw exception(BET_CONTENT_INVALID);
            return new DocBase(selections, "四定位", "regex4d", expression.length());
        }

        Matcher fifthWalk = Pattern.compile("^五([0-9大小单双]+)走([0-9大小单双]+)").matcher(expression);
        if (fifthWalk.find()) {
            Set<Character> fifth = documentPool(fifthWalk.group(1));
            Set<Character> moving = documentPool(fifthWalk.group(2));
            List<String> selections = new ArrayList<>();
            for (int position = 0; position < 4; position++) {
                for (Character digit : moving) {
                    for (Character fifthDigit : fifth) {
                        char[] pattern = "XXXXX".toCharArray();
                        pattern[position] = digit;
                        pattern[4] = fifthDigit;
                        selections.add(new String(pattern));
                    }
                }
            }
            return new DocBase(selections, "五位二定", FIVE_POSITION_TWO_ODD_CODE, fifthWalk.end());
        }

        Matcher positionedWalk = Pattern.compile(
                "^(?:([0-9]+)([千百十个])|([千百十个])([0-9]+))走([0-9]+)(?:([二三四])定)?")
                .matcher(expression);
        if (positionedWalk.find()) {
            String fixedDigits = positionedWalk.group(1) != null
                    ? positionedWalk.group(1) : positionedWalk.group(4);
            int fixedPosition = POSITION_INDEX.get((positionedWalk.group(2) != null
                    ? positionedWalk.group(2) : positionedWalk.group(3)).charAt(0));
            String movingDigits = positionedWalk.group(5);
            int count = positionedWalk.group(6) == null
                    ? 2 : CHINESE_COUNT.get(positionedWalk.group(6).charAt(0));
            if (movingDigits.length() < count - 1) throw exception(BET_CONTENT_INVALID);
            List<String> arrangements = new ArrayList<>();
            multisetArrangements(movingDigits, count - 1, new StringBuilder(),
                    new boolean[movingDigits.length()], arrangements);
            List<Integer> available = new ArrayList<>(List.of(0, 1, 2, 3));
            available.remove(Integer.valueOf(fixedPosition));
            Set<String> selections = new LinkedHashSet<>();
            for (char fixedDigit : fixedDigits.toCharArray()) {
                for (List<Integer> positions : combinations(available, count - 1)) {
                    for (String arrangement : arrangements) {
                        char[] pattern = "XXXX".toCharArray();
                        pattern[fixedPosition] = fixedDigit;
                        for (int index = 0; index < positions.size(); index++) {
                            pattern[positions.get(index)] = arrangement.charAt(index);
                        }
                        selections.add(new String(pattern));
                    }
                }
            }
            return new DocBase(new ArrayList<>(selections), chineseCount(count) + "定位", "regex" + count + "d",
                    positionedWalk.end());
        }

        Matcher poolPlay = Pattern.compile("^([0-9]+)(?:倒)?([二三四])(定|现)").matcher(expression);
        if (poolPlay.find()) {
            String pool = poolPlay.group(1);
            int count = CHINESE_COUNT.get(poolPlay.group(2).charAt(0));
            if ("定".equals(poolPlay.group(3))) {
                List<String> selections = reverseFixedSpace(pool, count, 4, false);
                return new DocBase(selections, chineseCount(count) + "定位", "regex" + count + "d",
                        poolPlay.end());
            }
            List<String> selections = currentSelectionsFromPool(pool, count);
            if (selections.isEmpty()) throw exception(BET_CONTENT_INVALID);
            return new DocBase(selections, chineseCount(count) + "字现", "regex" + count + "x",
                    poolPlay.end());
        }

        DocBase positioned = parseDocumentPositionModeBase(expression);
        if (positioned == null) positioned = parseDocumentPositionBase(expression);
        if (positioned != null) return applyPositionedRotation(positioned, expression);

        DocBase direct = parseDocumentDirectBase(expression);
        if (direct != null) return direct;

        // The four-slot attribute pattern supplies the omitted play for these filter-only commands.
        if (isImplicitFourFixedNumberSum(expression)
                || (Pattern.compile("^(?:取|除)?值(?:范围)?[0-9]+").matcher(expression).find()
                && FOUR_POSITION_ATTRIBUTE_FILTER.matcher(expression).find()
                && validateDocumentFilters(expression))) {
            return new DocBase(fullFixedSpace(4), "四定位", "regex4d", 0);
        }
        return null;
    }

    private boolean isImplicitFourFixedNumberSum(String expression) {
        return LEADING_NUMBER_SUM_FILTER.matcher(expression).find()
                && FOUR_POSITION_ATTRIBUTE_FILTER.matcher(expression).find()
                && validateDocumentFilters(expression);
    }

    private DocBase parseDocumentDirectBase(String expression) {
        Matcher matcher = Pattern.compile("^([0-9X|]+)(现)?").matcher(expression);
        if (!matcher.find()) return null;
        String token = matcher.group(1);
        boolean current = matcher.group(2) != null;
        String remainder = expression.substring(matcher.end());
        if (!remainder.isEmpty() && !remainder.matches(
                "^(?:取|除|两数合|二数合|三数合|四数合|值|排除|上奖|含).*$")) {
            return null;
        }
        if (current) {
            if (!token.matches("\\d{2,4}")) throw exception(BET_CONTENT_INVALID);
            int count = token.length();
            return new DocBase(List.of(token), chineseCount(count) + "字现", "regex" + count + "x",
                    matcher.end());
        }
        if (token.matches("\\d{2,3}")) {
            int count = token.length();
            return new DocBase(List.of(token), chineseCount(count) + "字现", "regex" + count + "x",
                    matcher.end());
        }
        if (token.matches("\\d{4}")) {
            return new DocBase(List.of(token), "四定位", "regex4d", matcher.end());
        }
        if (token.matches("\\d")) return null;
        if (token.matches("\\d+")) throw exception(BET_CONTENT_INVALID);

        List<Set<Character>> slots = directPoolSlots(token);
        int patternLength = slots.size();
        if (patternLength != 4 && patternLength != 5) throw exception(BET_CONTENT_INVALID);
        List<Integer> positions = new ArrayList<>();
        Map<Integer, Set<Character>> groups = new HashMap<>();
        for (int index = 0; index < slots.size(); index++) {
            if (slots.get(index) == null) continue;
            positions.add(index);
            groups.put(index, slots.get(index));
        }
        List<String> selections = new ArrayList<>();
        expandCartesian(positions, groups, 0, "X".repeat(patternLength).toCharArray(), selections);
        if (patternLength == 5) {
            if (positions.size() != 2 || !positions.contains(4)
                    || positions.stream().filter(position -> position < 4).count() != 1) {
                throw exception(BET_CONTENT_INVALID);
            }
            return new DocBase(selections, "五位二定", FIVE_POSITION_TWO_ODD_CODE, matcher.end());
        }
        int count = positions.size();
        if (count < 2 || count > 4) throw exception(BET_CONTENT_INVALID);
        return new DocBase(selections, chineseCount(count) + "定位", "regex" + count + "d",
                matcher.end());
    }

    private List<Set<Character>> directPoolSlots(String token) {
        List<Set<Character>> result = new ArrayList<>();
        if (!token.contains("|") && (token.length() == 4 || token.length() == 5)) {
            for (char value : token.toCharArray()) {
                result.add(value == 'X' ? null : chars(String.valueOf(value)));
            }
            return result;
        }
        StringBuilder digits = new StringBuilder();
        for (int index = 0; index < token.length(); index++) {
            char value = token.charAt(index);
            if (Character.isDigit(value)) {
                digits.append(value);
                continue;
            }
            if (!digits.isEmpty()) {
                result.add(chars(digits.toString()));
                digits.setLength(0);
            }
            if (value == 'X') result.add(null);
            else if (value != '|') throw exception(BET_CONTENT_INVALID);
        }
        if (!digits.isEmpty()) result.add(chars(digits.toString()));
        return result;
    }

    private DocBase parseDocumentPositionBase(String expression) {
        Map<Integer, Set<Character>> groups = new LinkedHashMap<>();
        int cursor = 0;
        while (cursor < expression.length()) {
            String remaining = expression.substring(cursor);
            Matcher forward = Pattern.compile("^((?:千|百|十|个|五)+)([0-9]+|[大小单双])")
                    .matcher(remaining);
            Matcher reverse = Pattern.compile("^([0-9]+|[大小单双])((?:千|百|十|个|五)+)")
                    .matcher(remaining);
            String labels;
            String pool;
            int consumed;
            if (forward.find()) {
                labels = forward.group(1);
                pool = forward.group(2);
                consumed = forward.end();
            } else if (reverse.find()) {
                pool = reverse.group(1);
                labels = reverse.group(2);
                consumed = reverse.end();
            } else {
                break;
            }
            Set<Character> digits = documentPool(pool);
            for (char label : labels.toCharArray()) {
                int position = POSITION_INDEX.get(label);
                if (groups.putIfAbsent(position, digits) != null) throw exception(BET_CONTENT_INVALID);
            }
            cursor += consumed;
        }
        if (groups.isEmpty()) return null;

        String playToken = null;
        Matcher playMatcher = Pattern.compile("^(五位二定|[二三四](?:定|现))")
                .matcher(expression.substring(cursor));
        if (playMatcher.find()) {
            playToken = playMatcher.group(1);
            cursor += playMatcher.end();
        }

        if (groups.containsKey(4)) {
            if (playToken != null && !"五位二定".equals(playToken)) throw exception(BET_CONTENT_INVALID);
            Set<Character> fifth = groups.get(4);
            List<String> selections = new ArrayList<>();
            List<Integer> firstPositions = groups.keySet().stream().filter(position -> position < 4).toList();
            if (firstPositions.isEmpty()) firstPositions = List.of(0);
            for (Integer position : firstPositions) {
                Set<Character> first = groups.getOrDefault(position, chars(DIGITS));
                for (Character left : first) {
                    for (Character right : fifth) {
                        char[] pattern = "XXXXX".toCharArray();
                        pattern[position] = left;
                        pattern[4] = right;
                        selections.add(new String(pattern));
                    }
                }
            }
            return new DocBase(selections, "五位二定", FIVE_POSITION_TWO_ODD_CODE, cursor);
        }
        if ("五位二定".equals(playToken) || playToken != null && playToken.endsWith("现")) {
            return null;
        }
        if (playToken == null) {
            addImplicitPositionSumSlots(groups, expression.substring(cursor));
        }
        // A lone digit with its position is 一定位. Legacy multi-digit pools still default to 二定位.
        int minimumPositions = expression.matches("[千百十个][0-9]|[0-9][千百十个]") ? 1 : 2;
        int count = playToken == null ? Math.max(minimumPositions, groups.size()) : CHINESE_COUNT.get(playToken.charAt(0));
        if (groups.size() > count) {
            // Four distinct positions with one digit each can explicitly choose two or three slots.
            if (!expression.matches("(?:[千百十个][0-9]){4}[二三]定")) {
                throw exception(BET_CONTENT_INVALID);
            }
            List<String> selections = new ArrayList<>();
            for (List<Integer> positions : choosePositions(count)) {
                expandCartesian(positions, groups, 0, "XXXX".toCharArray(), selections);
            }
            return new DocBase(selections, chineseCount(count) + "定位", "regex" + count + "d", cursor);
        }
        String filters = expression.substring(cursor);
        boolean upperPrize = filters.startsWith("上奖");
        if (!upperPrize) {
            inferredThreeFixedLayout(expression).forEach(position -> groups.putIfAbsent(position, chars(DIGITS)));
        }
        List<String> selections = expandDocumentPositionGroups(groups, count, upperPrize);
        return new DocBase(selections, chineseCount(count) + "定位", "regex" + count + "d", cursor);
    }

    private DocBase applyPositionedRotation(DocBase base, String expression) {
        boolean fifth = FIVE_POSITION_TWO_ODD_CODE.equals(base.code());
        if (!fifth && !base.code().matches("regex[234]d")) return base;
        Matcher rotation = Pattern.compile("^倒([0-9]+)").matcher(expression.substring(base.consumed()));
        if (!rotation.find()) return base;
        int count = fifth ? 2 : base.code().charAt(5) - '0';
        Set<String> rotated = new HashSet<>(reverseFixedSpace(rotation.group(1), count, fifth ? 5 : 4, fifth));
        List<String> selections = base.selections().stream().filter(rotated::contains).toList();
        return new DocBase(selections, base.play(), base.code(), base.consumed() + rotation.end());
    }

    /**
     * The legacy quick-pick text can put the take/remove mode before a run of position pools, for example
     * {@code 除千14706百25870十03694三定}.  Remove mode subtracts the complete cartesian block, rather than
     * complementing every pool independently.  Every declared position must be present in the resulting fixed bet.
     */
    private DocBase parseDocumentPositionModeBase(String expression) {
        Matcher matcher = Pattern.compile(
                "^(取|除)((?:(?:千|百|十|个|五)+[0-9]+)+)(五位二定|[二三四]定)")
                .matcher(expression);
        if (!matcher.find()) return null;

        boolean take = "取".equals(matcher.group(1));
        List<PositionDigitRule> rules = positionDigitRules(matcher.group(2));
        if (rules.isEmpty()) return null;
        Set<Integer> constrained = rules.stream().flatMap(rule -> rule.positions().stream())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        String playToken = matcher.group(3);
        boolean fifth = "五位二定".equals(playToken);
        int count = fifth ? 2 : CHINESE_COUNT.get(playToken.charAt(0));
        String play = fifth ? playToken : chineseCount(count) + "定位";
        String code = fifth ? FIVE_POSITION_TWO_ODD_CODE : "regex" + count + "d";
        if (fifth && constrained.stream().filter(position -> position < 4).count() > 1) {
            return new DocBase(List.of(), play, code, matcher.end());
        }
        if (!fifth && (constrained.size() > count || constrained.contains(4))) {
            throw exception(BET_CONTENT_INVALID);
        }

        List<String> selections = fifth ? fullFiveTwoSpace(chars(DIGITS)) : fullFixedSpace(count);
        selections.removeIf(value -> constrained.stream()
                .anyMatch(position -> position >= value.length() || value.charAt(position) == 'X'));
        selections.removeIf(value -> matchesPositionDigitRules(value, rules) != take);
        return new DocBase(selections, play, code, matcher.end());
    }

    private List<String> singleDigitUpperPrizeSelections(char upperDigit) {
        List<String> selections = new ArrayList<>(40);
        for (char digit : DIGITS.toCharArray()) selections.add("" + upperDigit + digit + "XX");
        for (char digit : DIGITS.toCharArray()) selections.add("X" + upperDigit + digit + "X");
        for (char digit : DIGITS.toCharArray()) selections.add("XX" + upperDigit + digit);
        for (char digit : DIGITS.toCharArray()) selections.add("" + digit + "XX" + upperDigit);
        return selections;
    }

    /**
     * A position sum filter also identifies the positions that must exist in an implicit positioning command.
     * For example, {@code 千1个2千百合3十个合4} is a four-position command: the unlisted 百、十 positions
     * use the full digit pool before the filters are applied. An explicit 二定/三定/四定 token still wins and
     * is therefore handled without this inference.
     */
    private void addImplicitPositionSumSlots(Map<Integer, Set<Character>> groups, String filters) {
        Matcher sums = Pattern.compile("(?:取|除)?((?:头|千|百|十|尾|个){1,4})合[0-9]+")
                .matcher(filters);
        while (sums.find()) {
            for (Integer position : positionIndexes(sums.group(1))) {
                groups.putIfAbsent(position, chars(DIGITS));
            }
        }
    }

    private Set<Integer> inferredThreeFixedLayout(String command) {
        Matcher base = SINGLE_POSITION_THREE_FIXED.matcher(command);
        if (!base.find()) return Set.of();

        int declaredPosition = POSITION_INDEX.get(base.group(1).charAt(0));
        Set<Integer> required = new LinkedHashSet<>(Set.of(declaredPosition));
        Matcher sums = REQUIRED_POSITION_SUM.matcher(command).region(base.end(), command.length());
        while (sums.find()) required.addAll(positionIndexes(sums.group(1)));
        // The default expansion leaves the last undeclared position blank. Only replace it for a complete layout.
        int defaultBlank = declaredPosition == 3 ? 2 : 3;
        return required.size() == 3 && required.contains(defaultBlank) ? required : Set.of();
    }

    private List<String> expandDocumentPositionGroups(Map<Integer, Set<Character>> groups, int count,
                                                      boolean allOpenPositionCombinations) {
        List<Integer> missingPositions = new ArrayList<>(List.of(0, 1, 2, 3));
        missingPositions.removeAll(groups.keySet());
        int missing = count - groups.size();
        if (missing < 0 || missing > missingPositions.size()) throw exception(BET_CONTENT_INVALID);
        List<String> result = new ArrayList<>();
        List<List<Integer>> openPositionSets = allOpenPositionCombinations
                ? combinations(missingPositions, missing)
                : List.of(missingPositions.subList(0, missing));
        for (List<Integer> openPositions : openPositionSets) {
            Map<Integer, Set<Character>> all = new HashMap<>(groups);
            openPositions.forEach(position -> all.put(position, chars(DIGITS)));
            List<Integer> positions = all.keySet().stream().sorted().toList();
            expandCartesian(positions, all, 0, "XXXX".toCharArray(), result);
        }
        return result;
    }

    private List<String> currentSelectionsFromPool(String pool, int count) {
        List<String> arrangements = new ArrayList<>();
        multisetArrangements(pool, count, new StringBuilder(), new boolean[pool.length()], arrangements);
        Set<String> result = new java.util.TreeSet<>();
        for (String arrangement : arrangements) {
            char[] digits = arrangement.toCharArray();
            Arrays.sort(digits);
            result.add(new String(digits));
        }
        return new ArrayList<>(result);
    }

    private Set<Character> documentPool(String token) {
        if (token.matches("\\d+")) return chars(token);
        return switch (token) {
            case "大" -> chars("56789");
            case "小" -> chars("01234");
            case "单" -> chars("13579");
            case "双" -> chars("02468");
            default -> throw exception(BET_CONTENT_INVALID);
        };
    }

    private String normalizeQuickTranslation(String value) {
        String normalized = normalizeOppositePairSuffixAlias(value.trim().replaceAll("[，,、；;\\s]+", "")
                .replace('x', 'X').replace('+', 'X')
                .replace("中肚", "百十").replace('头', '千').replace('尾', '个').replace('末', '个')
                .replace("直码", "四定")
                .replace("二字定", "二定").replace("三字定", "三定").replace("四字定", "四定")
                .replace("二定位", "二定").replace("三定位", "三定").replace("四定位", "四定")
                .replace("二字现", "二现").replace("三字现", "三现").replace("四字现", "四现")
                .replace('跑', '走').replace('移', '走')
                .replace("不要", "除")
                .replace("全倒", "倒").replace("全转", "倒").replace('转', '倒'));
        Matcher reverseMode = Pattern.compile("^([0-9]+)([二三四])定倒(.*)$").matcher(normalized);
        if (reverseMode.matches()) {
            normalized = reverseMode.group(1) + "倒" + reverseMode.group(2) + "定" + reverseMode.group(3);
        }
        return normalizeLegacyGrammar(normalizeModeBeforePoolReverse(normalized));
    }

    private boolean validateDocumentFilters(String filters) {
        if (filters.isEmpty()) return true;
        List<Pattern> tokens = List.of(
                Pattern.compile("^上奖[0-9]+"),
                Pattern.compile("^(取|除)(?:千|百|十|个|五)(?:大|小|单|双)"),
                Pattern.compile("^(取|除)(?:千|百|十|个|五)+[0-9]+"),
                // A digit-before-position token that follows a leading shared position pool is a
                // reference-room compatibility token. It is accepted but does not add another
                // position constraint; see normalizeLegacyGrammar.
                Pattern.compile("^(取|除)[0-9]+(?:千|百|十|个|五)"),
                Pattern.compile("^(?:取|除)?(?:千|百|十|个|五)+合[0-9]+"),
                LEADING_TWO_NUMBER_SUM_FILTER,
                Pattern.compile("^除(?:两|二)数合[0-9]+"),
                Pattern.compile("^三数合[0-9]+"),
                Pattern.compile("^四数合[0-9]+"),
                Pattern.compile("^(?:取|除)?含[0-9]+"),
                Pattern.compile("^(取|除)配[0-9]+(?:配[0-9]+)*"),
                Pattern.compile("^排除[0-9]+"),
                Pattern.compile("^(?:取|除)?(?:值[0-9]+值[0-9]+|值范围[0-9]+-[0-9]+|值[0-9]+)"),
                Pattern.compile("^(取|除)(?:两|二)对数"),
                Pattern.compile("^(取|除)对数[0-9]*"),
                // Match repeat/sibling rules before positional attribute strings. Otherwise
                // "除双双重" is prematurely consumed as "除双双" and leaves an invalid "重".
                Pattern.compile("^(取|除)(?:两双重|双双重|双重|三重|四重|(?:二|两|三|四)?兄弟)"),
                Pattern.compile("^(取|除)[大小单双X]{2,5}"),
                Pattern.compile("^(取|除)(?:四|全)[大小单双]"),
                Pattern.compile("^(取|除)乘号位置(?:千|百|十|个|五)+"),
                Pattern.compile("^(?:两双重|双双重|双重|三重|四重|(?:二|两|三|四)?兄弟)"));
        String remaining = filters;
        while (!remaining.isEmpty()) {
            int consumed = 0;
            for (Pattern token : tokens) {
                Matcher matcher = token.matcher(remaining);
                if (!matcher.find()) continue;
                consumed = matcher.end();
                break;
            }
            if (consumed == 0) return false;
            remaining = remaining.substring(consumed);
        }

        Set<Integer> constrained = new HashSet<>();
        Matcher positionFilter = Pattern.compile("(取|除)((?:千|百|十|个|五)+)(?:[0-9]+|[大小单双])")
                .matcher(filters);
        while (positionFilter.find()) {
            for (Integer position : positionIndexes(positionFilter.group(2))) {
                if (!constrained.add(position)) throw exception(BET_CONTENT_INVALID);
            }
        }
        return true;
    }

    private List<ParsedBet> parseFixedPatternGroups(String rawContent, BetPricing pricing) {
        String content = rawContent == null ? "" : rawContent.trim();
        if (!content.contains("*") && !content.matches(
                "(?s)(?:[0-9]{4}[.、/,，@；;\\s]+)+[0-9]{4}各" + AMOUNT_VALUE_PATTERN + "[；;]?")) {
            return null;
        }
        Matcher amountMatcher = Pattern.compile("各(" + AMOUNT_VALUE_PATTERN + ")[；;]?$", Pattern.DOTALL)
                .matcher(content);
        if (!amountMatcher.find()) throw exception(BET_CONTENT_INVALID);
        String[] groups = content.substring(0, amountMatcher.start()).split("[.、/,，@；;\\s]+", -1);
        BigDecimal perBetAmount = amount(amountMatcher.group(1));
        List<ParsedBet> result = new ArrayList<>(groups.length);
        for (String group : groups) {
            if (!group.matches("[0-9*]{4}")) throw exception(BET_CONTENT_INVALID);
            int fixedCount = (int) group.chars().filter(Character::isDigit).count();
            if (fixedCount == 0) throw exception(BET_CONTENT_INVALID);
            result.add(configuredBet(chineseCount(fixedCount) + "定位", group.replace('*', 'X'),
                    perBetAmount, "regex" + fixedCount + "d", pricing));
            if (result.size() > MAX_SINGLE_COMMAND_ITEMS) throw exception(BET_LIMIT_INVALID);
        }
        return result;
    }

    public DrawResult deriveDraw(String rawResult) {
        List<Integer> digits = rawResult.chars().filter(Character::isDigit).map(value -> value - '0').boxed().toList();
        if (digits.size() < 3 || digits.size() > 5) {
            throw exception(BET_CONTENT_INVALID);
        }
        List<Integer> settlementDigits = digits.stream().limit(SETTLEMENT_BALL_COUNT).toList();
        int sum = settlementDigits.stream().mapToInt(Integer::intValue).sum();
        int threshold = (int) Math.ceil(settlementDigits.size() * 4.5);
        int first = settlementDigits.get(0);
        int last = settlementDigits.get(settlementDigits.size() - 1);
        return new DrawResult(digits.stream().map(String::valueOf).reduce((a, b) -> a + "," + b).orElse(""),
                digits, sum >= threshold ? "大" : "小", sum % 2 == 0 ? "双" : "单",
                dragonTiger(first, last));
    }

    static String dragonTiger(int first, int last) {
        return first == last ? "和" : first > last ? "龙" : "虎";
    }

    public boolean isWinning(ParsedBet bet, DrawResult draw) {
        if ("大小".equals(bet.play())) return bet.selection().equals(draw.bigSmall());
        if ("单双".equals(bet.play())) return bet.selection().equals(draw.oddEven());
        if ("龙虎".equals(bet.play())) return bet.selection().equals(draw.dragonTiger());
        String digits = draw.digits().stream().limit(SETTLEMENT_BALL_COUNT)
                .map(String::valueOf).reduce("", String::concat);
        if ("五位二定".equals(bet.play())) {
            String fiveDigits = draw.digits().stream().map(String::valueOf).reduce("", String::concat);
            if (fiveDigits.length() != 5 || !bet.selection().matches("(?i)(?:[0-9]XXX[0-9]|X[0-9]XX[0-9]|XX[0-9]X[0-9]|XXX[0-9][0-9])")) {
                return false;
            }
            for (int i = 0; i < fiveDigits.length(); i++) {
                char expected = bet.selection().charAt(i);
                if (Character.toUpperCase(expected) != 'X' && expected != fiveDigits.charAt(i)) return false;
            }
            return true;
        }
        if (bet.play().endsWith("定位")) {
            if (bet.selection().contains("X")) {
                if (digits.length() != bet.selection().length()) return false;
                for (int i = 0; i < digits.length(); i++) {
                    char expected = bet.selection().charAt(i);
                    if (expected != 'X' && expected != digits.charAt(i)) return false;
                }
                return true;
            }
            return digits.startsWith(bet.selection());
        }
        if ("四条".equals(bet.play())) {
            return digits.chars().filter(value -> value == bet.selection().charAt(0)).count() >= 4;
        }
        if (bet.play().endsWith("字现")) {
            List<Character> remaining = digits.chars().mapToObj(value -> (char) value).collect(java.util.stream.Collectors.toList());
            for (char value : bet.selection().toCharArray()) {
                if (!remaining.remove(Character.valueOf(value))) return false;
            }
            return true;
        }
        return false;
    }

    private List<IndexedBet> parseReference(String content, BetPricing pricing) {
        Matcher amountMatcher = Pattern.compile("各(" + AMOUNT_VALUE_PATTERN + ")$").matcher(content);
        if (!amountMatcher.find()) return List.of();
        String expression = content.substring(0, amountMatcher.start());
        if (!Pattern.compile("[头千百十尾个倒定合含除取现配]").matcher(expression).find()) return List.of();
        if (!LEGACY_EXPRESSION_CHARACTERS.matcher(expression).matches()) {
            throw exception(BET_CONTENT_INVALID);
        }
        BigDecimal amount = amount(amountMatcher.group(1));

        // A pool following 走/移/取 must never be silently ignored and replaced with 0-9.
        // With one positioned pool, the remaining fixed digits come from that pool without replacement.
        Matcher positionedWalk = Pattern.compile("^(?:([0-9]+)([头千百十尾个])|([头千百十尾个])([0-9]+))[走移取]([0-9]+)([二三四])定")
                .matcher(expression);
        if (positionedWalk.find()) {
            if (expression.substring(positionedWalk.end()).matches(".*[走移].*")) throw exception(BET_CONTENT_INVALID);
            String fixedDigits = positionedWalk.group(1) != null ? positionedWalk.group(1) : positionedWalk.group(4);
            char fixedLabel = (positionedWalk.group(2) != null ? positionedWalk.group(2) : positionedWalk.group(3)).charAt(0);
            int fixedPosition = POSITION_INDEX.get(fixedLabel);
            String openDigits = positionedWalk.group(5);
            int count = CHINESE_COUNT.get(positionedWalk.group(6).charAt(0));
            if (openDigits.length() < count - 1) throw exception(BET_CONTENT_INVALID);
            BigDecimal rate = pricing.configuredRate("regex" + count + "d", amount);
            List<String> arrangements = new ArrayList<>();
            multisetArrangements(openDigits, count - 1, new StringBuilder(),
                    new boolean[openDigits.length()], arrangements);
            List<Integer> available = new ArrayList<>(List.of(0, 1, 2, 3));
            available.remove(Integer.valueOf(fixedPosition));
            Set<String> values = new LinkedHashSet<>();
            for (char fixedDigit : fixedDigits.toCharArray()) {
                for (List<Integer> positions : combinations(available, count - 1)) {
                    for (String arrangement : arrangements) {
                        char[] pattern = "XXXX".toCharArray();
                        pattern[fixedPosition] = fixedDigit;
                        for (int index = 0; index < positions.size(); index++) {
                            pattern[positions.get(index)] = arrangement.charAt(index);
                        }
                        values.add(new String(pattern));
                    }
                }
            }
            List<String> selections = applyFilters(new ArrayList<>(values), expression);
            return indexed(selections, chineseCount(count) + "定位", amount, rate, content.length());
        }
        if (expression.indexOf('走') >= 0 || expression.indexOf('移') >= 0) {
            // Preserve the legacy unpositioned 前池走后池 form below, but reject malformed
            // positioned-pool commands instead of accepting a much larger Cartesian product.
            Matcher legacyWalk = UNPOSITIONED_WALK.matcher(expression);
            if (!legacyWalk.find() || expression.substring(legacyWalk.end()).matches(".*[走移].*")) {
                throw exception(BET_CONTENT_INVALID);
            }
            // Reject a pasted copy of an entire distinct-digit pool. Individual repeated digits
            // still determine inventory in valid legacy commands such as 98走112三定.
            Matcher copiedPool = COPIED_DIGIT_POOL.matcher(legacyWalk.group(1));
            if (copiedPool.matches()
                    && copiedPool.group(1).chars().distinct().count() == copiedPool.group(1).length()) {
                throw exception(BET_CONTENT_INVALID);
            }
        }

        if (expression.contains("五位二定") || expression.matches("(?s).*(?:千|百|十|个)[0-9]+五[0-9]+.*")
                || expression.matches("(?s).*五[0-9]+(?:千|百|十|个)[0-9]+.*")) {
            BigDecimal rate = pricing.configuredRate(FIVE_POSITION_TWO_ODD_CODE, amount);
            int modeAt = expression.indexOf("五位二定");
            String before = modeAt < 0 ? expression : expression.substring(0, modeAt);
            String after = modeAt < 0 ? "" : expression.substring(modeAt + "五位二定".length());
            String source = before + after;
            Matcher reverse = Pattern.compile("([0-9]+)(?:全)?倒").matcher(source);
            Matcher excludedReverse = Pattern.compile("除全转([0-9]+)").matcher(source);
            RotatedFixed rotatedFixed = extractRotatedFiveTwo(expression);
            List<String> selections;
            if (rotatedFixed != null) {
                selections = applyRotatedFixedFilter(fullFiveTwoSpace(chars(DIGITS)), rotatedFixed);
            } else if (reverse.find()) {
                selections = reverseFixedSpace(reverse.group(1), 2, 5, true);
            } else if (excludedReverse.find()) {
                selections = fullFiveTwoSpace(chars(DIGITS));
            } else if (source.startsWith("倒") || source.startsWith("全倒")) {
                throw exception(BET_CONTENT_INVALID);
            } else {
                // Preserve the legacy word order: once the mode token follows a positioned pool,
                // trailing text is filter text rather than another position declaration.
                String groupSource = modeAt > 0 && Pattern.compile("[千百十个五]").matcher(before).find()
                        ? before : source;
                Map<Integer, Set<Character>> groups = extractFivePositionGroups(groupSource);
                selections = groups.isEmpty()
                        ? fullFiveTwoSpace(chars(DIGITS))
                        : expandFiveTwoPositionExpression(groups);
            }
            selections = applyFilters(selections, expression);
            return indexed(new ArrayList<>(new java.util.TreeSet<>(selections)), "五位二定",
                    amount, rate, content.length());
        }

        Matcher currentMatcher = Pattern.compile("([二三四])(?:字)?现").matcher(expression);
        if (currentMatcher.find()) {
            int count = CHINESE_COUNT.get(currentMatcher.group(1).charAt(0));
            String code = "regex" + count + "x";
            BigDecimal rate = pricing.configuredRate(code, amount);
            List<String> selections = currentBaseSelections(expression, currentMatcher, count);
            Matcher fullReverse = Pattern.compile("全倒([0-9]+)").matcher(expression);
            if (fullReverse.find()) {
                List<String> arrangements = new ArrayList<>();
                multisetArrangements(fullReverse.group(1), count, new StringBuilder(),
                        new boolean[fullReverse.group(1).length()], arrangements);
                Set<String> allowed = new HashSet<>();
                for (String arrangement : arrangements) {
                    char[] digits = arrangement.toCharArray();
                    Arrays.sort(digits);
                    allowed.add(new String(digits));
                }
                selections.removeIf(selection -> !allowed.contains(selection));
            }
            selections = applyFilters(selections, expression, count == 4);
            return indexed(selections, chineseCount(count) + "字现", amount, rate, content.length());
        }

        Matcher inventoryPaired = Pattern.compile(
                "^([0-9]+)倒配([0-9]+(?:配[0-9]+)*)([二三四])(?:字)?定")
                .matcher(expression);
        if (inventoryPaired.find()) {
            int count = CHINESE_COUNT.get(inventoryPaired.group(3).charAt(0));
            BigDecimal rate = pricing.configuredRate("regex" + count + "d", amount);
            RotatedFixed paired = new RotatedFixed(Arrays.stream(inventoryPaired.group(2).split("配"))
                    .map(this::chars).toList(), count, false);
            List<String> selections = reverseFixedSpace(inventoryPaired.group(1), count, 4, false);
            selections = applyRotatedFixedFilter(applyFilters(selections, expression), paired);
            return indexed(new ArrayList<>(new java.util.TreeSet<>(selections)), chineseCount(count) + "定位",
                    amount, rate, content.length());
        }

        MixedPositionRotatedFixed mixedPositionRotatedFixed = extractMixedPositionRotatedFixed(expression);
        if (mixedPositionRotatedFixed != null) {
            BigDecimal rate = pricing.configuredRate("regex4d", amount);
            List<String> selections = expandPositionExpression(
                    mixedPositionRotatedFixed.positionExpression() + "四定", 4);
            selections = applyFilters(selections, expression);
            selections = applyRotatedFixedFilter(selections, mixedPositionRotatedFixed.rotatedFixed());
            return indexed(new ArrayList<>(new java.util.TreeSet<>(selections)), "四定位",
                    amount, rate, content.length());
        }

        RotatedFixed rotatedFixed = extractRotatedFixed(expression);

        Matcher reverseMatcher = Pattern.compile("([0-9]+)(?:全)?倒([一二三四])定").matcher(expression);
        if (reverseMatcher.find()) {
            int count = CHINESE_COUNT.get(reverseMatcher.group(2).charAt(0));
            BigDecimal rate = pricing.configuredRate("regex" + count + "d", amount);
            List<String> arrangements = new ArrayList<>();
            multisetArrangements(reverseMatcher.group(1), count, new StringBuilder(), new boolean[reverseMatcher.group(1).length()], arrangements);
            Set<String> values = new LinkedHashSet<>();
            for (List<Integer> positions : choosePositions(count)) {
                for (String arrangement : arrangements) {
                    char[] pattern = "XXXX".toCharArray();
                    for (int i = 0; i < positions.size(); i++) pattern[positions.get(i)] = arrangement.charAt(i);
                    values.add(new String(pattern));
                }
            }
            List<String> selections = applyFilters(new ArrayList<>(values), expression);
            Matcher pairedAfterMode = Pattern.compile("(?:全)?倒[一二三四]定配([0-9]+(?:配[0-9]+)+)")
                    .matcher(expression);
            if (pairedAfterMode.find()) {
                RotatedFixed paired = new RotatedFixed(Arrays.stream(pairedAfterMode.group(1).split("配"))
                        .map(this::chars).toList(), count, false);
                selections = applyRotatedFixedFilter(selections, paired);
            }
            return indexed(selections, chineseCount(count) + "定位",
                    amount, rate, content.length());
        }

        // 旧指令“前池走后池三定”按后池展开，前池不是可下注号码池。
        Matcher poolMatcher = Pattern.compile("^(?:[0-9]+走)?([0-9]+)([二三四])定").matcher(expression);
        if (poolMatcher.find()) {
            int count = CHINESE_COUNT.get(poolMatcher.group(2).charAt(0));
            BigDecimal rate = pricing.configuredRate("regex" + count + "d", amount);
            List<String> arrangements = new ArrayList<>();
            multisetArrangements(poolMatcher.group(1), count, new StringBuilder(),
                    new boolean[poolMatcher.group(1).length()], arrangements);
            Set<String> values = new LinkedHashSet<>();
            for (List<Integer> positions : choosePositions(count)) {
                for (String arrangement : arrangements) {
                    char[] pattern = "XXXX".toCharArray();
                    for (int i = 0; i < positions.size(); i++) pattern[positions.get(i)] = arrangement.charAt(i);
                    values.add(new String(pattern));
                }
            }
            return indexed(applyFilters(new ArrayList<>(values), expression), chineseCount(count) + "定位",
                    amount, rate, content.length());
        }

        String structuralRemainder = expression.replaceAll("(?:取|除)配[0-9]+(?:配[0-9]+)*", "");
        if (rotatedFixed == null && Pattern.compile("[倒配]").matcher(structuralRemainder).find()) {
            // Structural keywords must be consumed by one of the explicit grammars above. Letting an
            // incomplete reverse/pool expression reach the generic position parser can silently ignore
            // its base and produce a plausible but unrelated bet count.
            throw exception(BET_CONTENT_INVALID);
        }
        int count = rotatedFixed == null ? detectFixedCount(expression) : rotatedFixed.count();
        BigDecimal rate = pricing.configuredRate("regex" + count + "d", amount);
        List<String> selections = rotatedFixed == null
                ? expandPositionExpression(expression, count)
                : fullFixedSpace(count);
        selections = applyFilters(selections, expression);
        if (rotatedFixed != null) selections = applyRotatedFixedFilter(selections, rotatedFixed);
        return indexed(new ArrayList<>(new java.util.TreeSet<>(selections)), chineseCount(count) + "定位",
                amount, rate, content.length());
    }

    private List<String> expandPositionExpression(String expression, int count) {
        Matcher leadingMode = Pattern.compile("^(?:全倒|倒)?[一二三四]定").matcher(expression);
        if (leadingMode.find()) {
            String afterMode = expression.substring(leadingMode.end());
            boolean hasLeadingPositionPool = Pattern.compile(
                    "^(?:(?:头|千|百|十|尾|个)+[0-9]+|[0-9]+(?:头|千|百|十|尾|个)+)")
                    .matcher(afterMode).find();
            if (!hasLeadingPositionPool) {
                // An explicit play token followed immediately by filters starts from the complete
                // fixed-position space. Do not scan later filter text as a base position pool: in
                // "四定...三数合5678千百十个合...", the old loose scan mistook
                // "5678千" across the filter boundary for a 千位 pool and dropped valid bets.
                return fullFixedSpace(count);
            }
        }
        String base = expression.split("。")[0].split("(?:除|含|取|上奖)")[0];
        boolean startsWithPositionPool = Pattern.compile(
                "^(?:(?:头|千|百|十|尾|个)+[0-9]+|[0-9]+(?:头|千|百|十|尾|个)+)")
                .matcher(base).find();
        Map<Integer, Set<Character>> leadingGroups = startsWithPositionPool
                ? extractPositionGroups(base) : Map.of();
        Map<Integer, Set<Character>> groups;
        if (leadingGroups.isEmpty()) {
            // Some legacy commands put a global filter before the position pools, for example
            // “含12345千...百...十...四定”.  Splitting at 含/取/除 leaves an empty base and used to
            // expand all four positions as 0-9, silently ignoring the later explicit pools.  Scan
            // complete label+digit clauses instead; position-sum clauses contain 合 before their
            // digits and therefore cannot be mistaken for a base pool.  Explicit 取/除 position
            // filters remain filters and are deliberately skipped here.
            groups = extractUnscopedPositionGroups(expression);
        } else {
            groups = leadingGroups;
        }
        if (groups.isEmpty() && explicitFixedCount(expression) != null) {
            return fullFixedSpace(count);
        }
        if (groups.isEmpty() && expression.contains("合")) {
            boolean hasPositionSum = Pattern.compile("(?:头|千|百|十|尾|个){1,4}合")
                    .matcher(expression).find();
            return hasPositionSum ? completeSumSpace(expression) : fullFixedSpace(count);
        }
        if (groups.isEmpty()) throw exception(BET_CONTENT_INVALID);
        if (groups.size() >= count) {
            List<String> result = new ArrayList<>();
            for (List<Integer> selected : combinations(groups.keySet().stream().sorted().toList(), count)) {
                Map<Integer, Set<Character>> selectedGroups = new HashMap<>();
                selected.forEach(position -> selectedGroups.put(position, groups.get(position)));
                expandCartesian(selected, selectedGroups, 0, "XXXX".toCharArray(), result);
            }
            return result;
        }
        List<Integer> missingPositions = new ArrayList<>(List.of(0, 1, 2, 3));
        missingPositions.removeAll(groups.keySet());
        int missing = count - groups.size();
        if (missing < 0) throw exception(BET_CONTENT_INVALID);
        List<List<Integer>> openCombinations = combinations(missingPositions, missing);
        if (openCombinations.isEmpty() && missing == 0) openCombinations = List.of(List.of());
        List<String> result = new ArrayList<>();
        for (List<Integer> open : openCombinations) {
            Map<Integer, Set<Character>> all = new HashMap<>(groups);
            for (Integer position : open) all.put(position, new LinkedHashSet<>(DIGITS.chars().mapToObj(v -> (char) v).toList()));
            expandCartesian(new ArrayList<>(all.keySet().stream().sorted().toList()), all, 0, "XXXX".toCharArray(), result);
        }
        return result;
    }

    private Map<Integer, Set<Character>> extractUnscopedPositionGroups(String expression) {
        Map<Integer, Set<Character>> result = new HashMap<>();
        Matcher matcher = Pattern.compile("(?:(?:头|千|百|十|尾|个)+[0-9]+)+").matcher(expression);
        while (matcher.find()) {
            if (matcher.start() > 0) {
                char action = expression.charAt(matcher.start() - 1);
                if (action == '取' || action == '除') continue;
            }
            extractPositionGroups(matcher.group()).forEach((position, digits) ->
                    result.computeIfAbsent(position, ignored -> new LinkedHashSet<>()).addAll(digits));
        }
        return result;
    }

    private List<String> completeSumSpace(String expression) {
        Set<Integer> positions = new LinkedHashSet<>();
        Matcher sum = Pattern.compile("((?:头|千|百|十|尾|个){1,4})合").matcher(expression);
        while (sum.find()) {
            positions.addAll(positionIndexes(sum.group(1)));
        }
        if (positions.isEmpty()) throw exception(BET_CONTENT_INVALID);
        Map<Integer, Set<Character>> groups = new HashMap<>();
        Set<Character> digits = new LinkedHashSet<>(DIGITS.chars().mapToObj(value -> (char) value).toList());
        positions.forEach(position -> groups.put(position, digits));
        List<String> result = new ArrayList<>();
        expandCartesian(positions.stream().sorted().toList(), groups, 0, "XXXX".toCharArray(), result);
        return result;
    }

    private Map<Integer, Set<Character>> extractPositionGroups(String value) {
        String positionExpression = value.replaceFirst("^(?:全倒|倒)?[一二三四]定", "");
        Map<Integer, Set<Character>> result = new HashMap<>();
        Matcher shared = Pattern.compile("^([0-9]+)((?:头|千|百|十|尾|个){2,4})").matcher(positionExpression);
        if (shared.find()) {
            for (char label : shared.group(2).toCharArray()) addDigits(result, POSITION_INDEX.get(label), shared.group(1));
            return result;
        }
        Matcher sharedSuffix = Pattern.compile("^((?:头|千|百|十|尾|个){2,4})([0-9]+)").matcher(positionExpression);
        if (sharedSuffix.find()) {
            for (char label : sharedSuffix.group(1).toCharArray()) {
                addDigits(result, POSITION_INDEX.get(label), sharedSuffix.group(2));
            }
            return result;
        }
        boolean positionFirst = !positionExpression.isEmpty()
                && POSITION_LABELS.indexOf(positionExpression.charAt(0)) >= 0;
        Matcher matcher = Pattern.compile(positionFirst ? "([头千百十尾个])([0-9]+)" : "([0-9]+)([头千百十尾个])")
                .matcher(positionExpression);
        while (matcher.find()) {
            char label = matcher.group(positionFirst ? 1 : 2).charAt(0);
            String digits = matcher.group(positionFirst ? 2 : 1);
            addDigits(result, POSITION_INDEX.get(label), digits);
        }
        return result;
    }

    private Map<Integer, Set<Character>> extractFivePositionGroups(String value) {
        String positionExpression = value.replace("五位二定", "");
        Map<Integer, Set<Character>> result = new HashMap<>();
        Matcher shared = Pattern.compile("^([0-9]+)((?:千|百|十|个|五){2,5})").matcher(positionExpression);
        if (shared.find()) {
            for (char label : shared.group(2).toCharArray()) {
                addDigits(result, POSITION_INDEX.get(label), shared.group(1));
            }
            return result;
        }
        Matcher sharedSuffix = Pattern.compile("^((?:千|百|十|个|五){2,5})([0-9]+)").matcher(positionExpression);
        if (sharedSuffix.find()) {
            for (char label : sharedSuffix.group(1).toCharArray()) {
                addDigits(result, POSITION_INDEX.get(label), sharedSuffix.group(2));
            }
            return result;
        }
        boolean positionFirst = !positionExpression.isEmpty()
                && "千百十个五".indexOf(positionExpression.charAt(0)) >= 0;
        Matcher matcher = Pattern.compile(positionFirst ? "([千百十个五])([0-9]+)" : "([0-9]+)([千百十个五])")
                .matcher(positionExpression);
        while (matcher.find()) {
            char label = matcher.group(positionFirst ? 1 : 2).charAt(0);
            String digits = matcher.group(positionFirst ? 2 : 1);
            addDigits(result, POSITION_INDEX.get(label), digits);
        }
        return result;
    }

    private List<String> expandFiveTwoPositionExpression(Map<Integer, Set<Character>> groups) {
        Set<Character> fifth = groups.getOrDefault(4, chars(DIGITS));
        List<String> result = new ArrayList<>();
        for (int position = 0; position < 4; position++) {
            Set<Character> first = groups.get(position);
            if (first == null) continue;
            for (Character left : first) {
                for (Character right : fifth) {
                    char[] pattern = "XXXXX".toCharArray();
                    pattern[position] = left;
                    pattern[4] = right;
                    result.add(new String(pattern));
                }
            }
        }
        if (!result.isEmpty()) return result;
        if (!groups.containsKey(4)) throw exception(BET_CONTENT_INVALID);
        for (int position = 0; position < 4; position++) {
            for (Character left : chars(DIGITS)) {
                for (Character right : fifth) {
                    char[] pattern = "XXXXX".toCharArray();
                    pattern[position] = left;
                    pattern[4] = right;
                    result.add(new String(pattern));
                }
            }
        }
        return result;
    }

    private List<String> fullFiveTwoSpace(Set<Character> pool) {
        Map<Integer, Set<Character>> groups = new HashMap<>();
        for (int position = 0; position < 5; position++) groups.put(position, pool);
        return expandFiveTwoPositionExpression(groups);
    }

    private List<String> reverseFixedSpace(String digits, int count, int patternLength, boolean fifthPair) {
        List<String> arrangements = new ArrayList<>();
        multisetArrangements(digits, count, new StringBuilder(), new boolean[digits.length()], arrangements);
        List<List<Integer>> positionSets;
        if (fifthPair) {
            positionSets = List.of(List.of(0, 4), List.of(1, 4), List.of(2, 4), List.of(3, 4));
        } else {
            List<Integer> available = new ArrayList<>();
            for (int position = 0; position < patternLength; position++) available.add(position);
            positionSets = combinations(available, count);
        }
        Set<String> result = new LinkedHashSet<>();
        for (List<Integer> positions : positionSets) {
            for (String arrangement : arrangements) {
                char[] pattern = "X".repeat(patternLength).toCharArray();
                for (int index = 0; index < positions.size(); index++) {
                    pattern[positions.get(index)] = arrangement.charAt(index);
                }
                result.add(new String(pattern));
            }
        }
        return new ArrayList<>(result);
    }

    private List<String> currentBaseSelections(String expression, Matcher currentMatcher, int count) {
        List<String> full = new ArrayList<>();
        combinationsWithReplacement(new ArrayList<>(), new ArrayList<>(chars(DIGITS)), 0, count, full);

        String before = expression.substring(0, currentMatcher.start());
        String after = expression.substring(currentMatcher.end());
        Matcher trailingPool = Pattern.compile("^([0-9]+)$").matcher(after);
        if (trailingPool.find()) {
            List<String> result = new ArrayList<>();
            combinationsWithReplacement(new ArrayList<>(), new ArrayList<>(chars(trailingPool.group(1))), 0, count, result);
            return result;
        }

        Matcher paired = Pattern.compile("^(取|除)?配?([0-9]+(?:配[0-9]+)+)$").matcher(before);
        if (!paired.matches()) {
            if (before.matches("^(?:取|除)?配.*")) throw exception(BET_CONTENT_INVALID);
            return full;
        }
        List<String> pools = Arrays.asList(paired.group(2).split("配"));
        if (pools.size() != count) throw exception(BET_CONTENT_INVALID);
        Set<String> matched = new LinkedHashSet<>();
        expandCurrentPools(pools, 0, new StringBuilder(), matched);
        if (!"除".equals(paired.group(1))) return new ArrayList<>(matched);
        full.removeIf(matched::contains);
        return full;
    }

    private void expandCurrentPools(List<String> pools, int index, StringBuilder current, Set<String> result) {
        if (index == pools.size()) {
            char[] value = current.toString().toCharArray();
            Arrays.sort(value);
            result.add(new String(value));
            return;
        }
        for (Character digit : chars(pools.get(index))) {
            current.append(digit);
            expandCurrentPools(pools, index + 1, current, result);
            current.deleteCharAt(current.length() - 1);
        }
    }

    private List<String> applyFilters(List<String> input, String expression) {
        return applyFilters(input, expression, false);
    }

    private List<String> applyFilters(List<String> input, String expression, boolean unorderedAttributes) {
        List<String> result = new ArrayList<>(input);
        boolean implicitGroupedUpper = expression.matches("^[0-9]+上奖(?:[0-9]+组)?$");
        Matcher upper = Pattern.compile("上奖([0-9]+)").matcher(expression);
        Matcher leadingUpper = Pattern.compile("^([0-9]+)上奖").matcher(expression);
        boolean hasUpper = upper.find();
        boolean hasLeadingUpper = leadingUpper.find();
        if (!implicitGroupedUpper && (hasUpper || hasLeadingUpper)) {
            String upperDigits = hasUpper ? upper.group(1) : leadingUpper.group(1);
            int upperStart = hasUpper ? upper.start() : leadingUpper.start();
            String beforeUpper = expression.substring(0, upperStart);
            Set<Integer> constrained = (expression.contains("五位二定")
                    ? extractFivePositionGroups(beforeUpper)
                    : extractPositionGroups(beforeUpper)).keySet();
            result.removeIf(value -> !matchesUpperPrizeInventory(value, constrained, upperDigits));
        }

        Matcher positionAttribute = Pattern.compile("(取|除)([头千百十尾个五])([大小单双])")
                .matcher(expression);
        while (positionAttribute.find()) {
            boolean take = "取".equals(positionAttribute.group(1));
            int position = POSITION_INDEX.get(positionAttribute.group(2).charAt(0));
            char attribute = positionAttribute.group(3).charAt(0);
            result.removeIf(value -> {
                if (position >= value.length() || value.charAt(position) == 'X') return take;
                int digit = value.charAt(position) - '0';
                boolean matches = switch (attribute) {
                    case '大' -> digit >= 5;
                    case '小' -> digit < 5;
                    case '单' -> digit % 2 == 1;
                    case '双' -> digit % 2 == 0;
                    default -> false;
                };
                return matches != take;
            });
        }

        Matcher positionConstraint = Pattern.compile(
                "(取|除)((?:(?:头|千|百|十|尾|个|五)+[0-9]+)+)").matcher(expression);
        while (positionConstraint.find()) {
            boolean take = "取".equals(positionConstraint.group(1));
            List<PositionDigitRule> rules = positionDigitRules(positionConstraint.group(2));
            result.removeIf(value -> matchesPositionDigitRules(value, rules) != take);
        }

        Matcher implicitPositionConstraint = Pattern.compile(
                "((?:(?:头|千|百|十|尾|个|五)+[0-9]+)+)$").matcher(expression);
        while (implicitPositionConstraint.find()) {
            if (expression.contains("五位二定")) continue;
            if (implicitPositionConstraint.start() > 0
                    && (expression.charAt(implicitPositionConstraint.start() - 1) == '取'
                    || expression.charAt(implicitPositionConstraint.start() - 1) == '除')) continue;
            List<PositionDigitRule> rules = positionDigitRules(implicitPositionConstraint.group(1));
            result.removeIf(value -> !matchesPositionDigitRules(value, rules));
        }

        // In a rotated fixed expression the position pool immediately following the play name is a
        // positive constraint, even though the legacy text omits an explicit "取".  It cannot be used as
        // the Cartesian base because 配 first creates the full rotated space; apply it here alongside the
        // other filters instead.  Example: 配0134四定百012345689...
        Matcher rotatedPositionConstraint = Pattern.compile(
                "[一二三四](?:字)?定((?:(?:头|千|百|十|尾|个)+[0-9]+)+)")
                .matcher(expression);
        while (rotatedPositionConstraint.find()) {
            List<PositionDigitRule> rules = positionDigitRules(rotatedPositionConstraint.group(1));
            result.removeIf(value -> !matchesPositionDigitRules(value, rules));
        }

        Pattern positionSumPattern = Pattern.compile("(取|除)?((?:头|千|百|十|尾|个|五){1,5})合([0-9]+)");
        Set<String> ignoredDuplicateExcludedSumPositions = new HashSet<>();
        if (Pattern.compile("^除(?:(?:头|千|百|十|尾|个|五)+[0-9]+)+(?:二|三|四)定")
                .matcher(expression).find()) {
            Map<String, Integer> excludedPositionSumCounts = new HashMap<>();
            Matcher excludedPositionSums = positionSumPattern.matcher(expression);
            while (excludedPositionSums.find()) {
                if ("除".equals(excludedPositionSums.group(1))) {
                    excludedPositionSumCounts.merge(excludedPositionSums.group(2), 1, Integer::sum);
                }
            }
            excludedPositionSumCounts.forEach((positions, count) -> {
                if (count > 1) ignoredDuplicateExcludedSumPositions.add(positions);
            });
        }
        Matcher sumMatcher = positionSumPattern.matcher(expression);
        String sumAction = null;
        int previousSumEnd = -1;
        List<PositionSumRule> sumGroup = new ArrayList<>();
        while (sumMatcher.find()) {
            String explicitAction = sumMatcher.group(1);
            if ("除".equals(explicitAction)
                    && ignoredDuplicateExcludedSumPositions.contains(sumMatcher.group(2))) {
                continue;
            }
            boolean separated = previousSumEnd >= 0 && sumMatcher.start() != previousSumEnd;
            boolean actionChanged = explicitAction != null && !explicitAction.equals(sumAction);
            if (!sumGroup.isEmpty() && (actionChanged || separated)) {
                applyPositionSumGroup(result, sumAction, sumGroup);
                sumGroup.clear();
                sumAction = null;
            }
            if (explicitAction != null) sumAction = explicitAction;
            if (sumAction == null) sumAction = "取";
            sumGroup.add(new PositionSumRule(positionIndexes(sumMatcher.group(2)), chars(sumMatcher.group(3))));
            previousSumEnd = sumMatcher.end();
        }
        if (!sumGroup.isEmpty()) applyPositionSumGroup(result, sumAction, sumGroup);
        Matcher twoSum = Pattern.compile("(取|除)?(?:两|二)数合([0-9]+)").matcher(expression);
        while (twoSum.find()) {
            boolean take = !"除".equals(twoSum.group(1));
            Set<Character> allowed = chars(twoSum.group(2));
            result.removeIf(value -> matchesCombinationSum(value, 2, allowed) != take);
        }
        Matcher threeSum = Pattern.compile("(取|除)?三数合([0-9]+)").matcher(expression);
        while (threeSum.find()) {
            boolean take = !"除".equals(threeSum.group(1));
            Set<Character> allowed = chars(threeSum.group(2));
            result.removeIf(value -> matchesCombinationSum(value, 3, allowed) != take);
        }
        Matcher fourSum = Pattern.compile("(取|除)?四数合([0-9]+)").matcher(expression);
        while (fourSum.find()) {
            boolean take = !"除".equals(fourSum.group(1));
            Set<Character> allowed = chars(fourSum.group(2));
            result.removeIf(value -> matchesCombinationSum(value, 4, allowed) != take);
        }
        Matcher contains = Pattern.compile("(取|除)?含([0-9]+)").matcher(expression);
        while (contains.find()) {
            boolean take = !"除".equals(contains.group(1));
            Set<Character> allowed = chars(contains.group(2));
            result.removeIf(value -> value.chars().filter(v -> v != 'X')
                    .anyMatch(v -> allowed.contains((char) v)) != take);
        }

        Matcher compoundContains = Pattern.compile(
                "(取|除)?(?:(?:五位二定)|(?:[二三四](?:字)?(?:定|现)))?复式([0-9]+)")
                .matcher(expression);
        while (compoundContains.find()) {
            boolean take = !"除".equals(compoundContains.group(1));
            Set<Character> allowed = chars(compoundContains.group(2));
            result.removeIf(value -> {
                boolean matches = value.chars().filter(item -> item != 'X')
                        .allMatch(item -> allowed.contains((char) item));
                return matches != take;
            });
        }

        Matcher exclude = Pattern.compile("排除([0-9]+)").matcher(expression);
        while (exclude.find()) {
            Set<Character> denied = chars(exclude.group(1));
            result.removeIf(value -> value.chars().filter(v -> v != 'X')
                    .anyMatch(v -> denied.contains((char) v)));
        }
        Matcher rotated = Pattern.compile("(取|除)全转([0-9]+)").matcher(expression);
        while (rotated.find()) {
            boolean take = "取".equals(rotated.group(1));
            int patternLength = result.stream().findFirst().map(String::length).orElse(4);
            int count = result.stream().findFirst()
                    .map(value -> (int) value.chars().filter(item -> item != 'X').count()).orElse(0);
            Set<String> allowed = new HashSet<>(reverseFixedSpace(rotated.group(2), count, patternLength,
                    patternLength == 5));
            result.removeIf(value -> allowed.contains(value) != take);
        }

        Matcher rotatedPools = Pattern.compile("(取|除)配([0-9]+(?:配[0-9]+)*)")
                .matcher(expression);
        while (rotatedPools.find()) {
            boolean take = "取".equals(rotatedPools.group(1));
            List<Set<Character>> pools = Arrays.stream(rotatedPools.group(2).split("配"))
                    .map(this::chars)
                    .toList();
            result.removeIf(value -> matchesRotatedPools(value, pools, 0,
                    new boolean[value.length()]) != take);
        }

        Matcher range = Pattern.compile(
                "(取|除)?值(\\d+)值(\\d+)|(取|除)?值范围(\\d+)-(\\d+)|(取|除)?值(\\d+)")
                .matcher(expression);
        if (range.find()) {
            boolean legacyRange = range.group(2) != null;
            boolean namedRange = range.group(5) != null;
            String action = legacyRange ? range.group(1) : namedRange ? range.group(4) : range.group(7);
            int first = Integer.parseInt(range.group(legacyRange ? 2 : namedRange ? 5 : 8));
            int second = legacyRange || namedRange
                    ? Integer.parseInt(range.group(legacyRange ? 3 : 6)) : first;
            boolean take = !"除".equals(action);
            int min = Math.min(first, second);
            int max = Math.max(first, second);
            result.removeIf(value -> {
                int total = value.chars().filter(v -> v != 'X').map(v -> v - '0').sum();
                boolean matches = total >= min && total <= max;
                return matches != take;
            });
        }

        Matcher twoOppositePairs = Pattern.compile("(取|除)(?:两|二)对数").matcher(expression);
        while (twoOppositePairs.find()) {
            boolean take = "取".equals(twoOppositePairs.group(1));
            result.removeIf(value -> hasTwoDisjointOppositePairs(value) != take);
        }

        List<String> takeOppositeGroups = new ArrayList<>();
        List<String> excludeOppositeGroups = new ArrayList<>();
        Matcher opposite = Pattern.compile("(取|除)对数([0-9]*)").matcher(expression);
        while (opposite.find()) {
            if (opposite.group(2).length() == 1) continue;
            List<String> groups = "取".equals(opposite.group(1))
                    ? takeOppositeGroups : excludeOppositeGroups;
            groups.add(opposite.group(2));
        }
        if (!takeOppositeGroups.isEmpty()) {
            // Repeated take groups are alternatives: 取对数05取对数16 means 05 OR 16.
            result.removeIf(value -> takeOppositeGroups.stream()
                    .noneMatch(sequence -> matchesOppositeSequence(value, sequence)));
        }
        if (!excludeOppositeGroups.isEmpty()) {
            result.removeIf(value -> excludeOppositeGroups.stream()
                    .anyMatch(sequence -> matchesOppositeSequence(value, sequence)));
        }

        List<Predicate<String>> attributeFilters = new ArrayList<>();
        Matcher quickPickAttributes = Pattern.compile("(取|除)([大小单双+]{2,5})(?![大小单双重])")
                .matcher(expression);
        while (quickPickAttributes.find()) {
            boolean take = "取".equals(quickPickAttributes.group(1));
            String pattern = quickPickAttributes.group(2);
            attributeFilters.add(value -> matchesAttributePattern(value, pattern, false) == take);
        }
        Matcher attributes = Pattern.compile("(取|除)([大小单双X]{2,5})(?![大小单双X+重])")
                .matcher(expression);
        while (attributes.find()) {
            boolean take = "取".equals(attributes.group(1));
            String pattern = attributes.group(2);
            attributeFilters.add(value -> matchesAttributePattern(value, pattern, !take) == take);
        }
        Matcher inheritedAttributes = Pattern.compile("(?<![大小单双X+取除])([大小单双X]{2,5})(?![大小单双重])")
                .matcher(expression);
        while (inheritedAttributes.find()) {
            String action = lastFilterAction(expression, inheritedAttributes.start());
            if (action == null) continue;
            boolean take = "取".equals(action);
            String pattern = inheritedAttributes.group(1);
            attributeFilters.add(value -> matchesAttributePattern(value, pattern, !take) == take);
        }
        if (!attributeFilters.isEmpty()) {
            Predicate<String> matches = value -> attributeFilters.stream().allMatch(filter -> filter.test(value));
            result.removeIf(unorderedAttributes
                    ? value -> !matchesAnyAttributeArrangement(value, matches)
                    : matches.negate());
        }

        Matcher allAttributes = Pattern.compile("(取|除)(四|全)([大小单双])(?![大小单双])")
                .matcher(expression);
        while (allAttributes.find()) {
            boolean take = "取".equals(allAttributes.group(1));
            boolean requireFourPositions = "四".equals(allAttributes.group(2));
            char attribute = allAttributes.group(3).charAt(0);
            result.removeIf(value -> matchesAllAttribute(value, attribute, requireFourPositions) != take);
        }

        Matcher wildcardPositions = Pattern.compile("(取|除)乘号位置((?:头|千|百|十|尾|个|五)+)").matcher(expression);
        while (wildcardPositions.find()) {
            boolean take = "取".equals(wildcardPositions.group(1));
            Set<Integer> positions = positionIndexes(wildcardPositions.group(2));
            result.removeIf(value -> {
                Set<Integer> actual = new LinkedHashSet<>();
                for (int index = 0; index < value.length(); index++) {
                    if (value.charAt(index) == 'X') actual.add(index);
                }
                return actual.equals(positions) != take;
            });
        }

        String shapeToken = "(?:两双重|双双重|双重|三重|四重|[二三四两]?兄弟)";
        Matcher shapeChains = Pattern.compile("(取|除)(" + shapeToken + "+)").matcher(expression);
        while (shapeChains.find()) {
            boolean take = "取".equals(shapeChains.group(1));
            Matcher rules = Pattern.compile(shapeToken).matcher(shapeChains.group(2));
            while (rules.find()) {
                String rule = rules.group();
                if (rule.endsWith("兄弟")) {
                    int length = rule.equals("兄弟") || rule.charAt(0) == '二' || rule.charAt(0) == '两'
                            ? 2 : rule.charAt(0) == '三' ? 3 : 4;
                    result.removeIf(value -> hasSiblingRun(value, length) != take);
                } else {
                    String normalizedRule = "两双重".equals(rule) ? "双双重" : rule;
                    result.removeIf(value -> matchesRepeat(value, normalizedRule) != take);
                }
            }
        }
        return result;
    }

    private boolean matchesCombinationSum(String value, int count, Set<Character> allowed) {
        // This filter sits on the hot path for high-volume four-position commands. The former generic
        // combination helper created boxed integers, lists and streams for every candidate (up to 10,000 per
        // subcommand). Evaluate the supported two-, three- and four-number position combinations directly
        // without per-candidate allocation.
        if (count == 2) {
            for (int first = 0; first < value.length(); first++) {
                char left = value.charAt(first);
                if (left == 'X') continue;
                for (int second = first + 1; second < value.length(); second++) {
                    char right = value.charAt(second);
                    if (right != 'X' && allowed.contains((char) ('0' + (left - '0' + right - '0') % 10))) {
                        return true;
                    }
                }
            }
            return false;
        }
        if (count == 3) {
            for (int first = 0; first < value.length(); first++) {
                char left = value.charAt(first);
                if (left == 'X') continue;
                for (int second = first + 1; second < value.length(); second++) {
                    char middle = value.charAt(second);
                    if (middle == 'X') continue;
                    for (int third = second + 1; third < value.length(); third++) {
                        char right = value.charAt(third);
                        if (right != 'X' && allowed.contains((char) ('0'
                                + (left - '0' + middle - '0' + right - '0') % 10))) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
        if (count == 4) {
            for (int first = 0; first < value.length(); first++) {
                char firstDigit = value.charAt(first);
                if (firstDigit == 'X') continue;
                for (int second = first + 1; second < value.length(); second++) {
                    char secondDigit = value.charAt(second);
                    if (secondDigit == 'X') continue;
                    for (int third = second + 1; third < value.length(); third++) {
                        char thirdDigit = value.charAt(third);
                        if (thirdDigit == 'X') continue;
                        for (int fourth = third + 1; fourth < value.length(); fourth++) {
                            char fourthDigit = value.charAt(fourth);
                            if (fourthDigit != 'X' && allowed.contains((char) ('0'
                                    + (firstDigit - '0' + secondDigit - '0' + thirdDigit - '0'
                                    + fourthDigit - '0') % 10))) {
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        }
        return false;
    }

    private List<PositionDigitRule> positionDigitRules(String clauses) {
        List<PositionDigitRule> rules = new ArrayList<>();
        Matcher matcher = Pattern.compile("((?:头|千|百|十|尾|个|五)+)([0-9]+)").matcher(clauses);
        int cursor = 0;
        while (matcher.find()) {
            if (matcher.start() != cursor) return List.of();
            rules.add(new PositionDigitRule(positionIndexes(matcher.group(1)), chars(matcher.group(2))));
            cursor = matcher.end();
        }
        return cursor == clauses.length() ? rules : List.of();
    }

    private boolean matchesPositionDigitRules(String value, List<PositionDigitRule> rules) {
        return !rules.isEmpty() && rules.stream().allMatch(rule -> rule.positions().stream().allMatch(position -> {
            if (position >= value.length()) return false;
            char digit = value.charAt(position);
            return digit != 'X' && rule.allowed().contains(digit);
        }));
    }

    private Set<Integer> positionIndexes(String labels) {
        Set<Integer> result = new LinkedHashSet<>();
        for (char label : labels.toCharArray()) {
            Integer position = POSITION_INDEX.get(label);
            if (position != null) result.add(position);
        }
        return result;
    }

    private boolean matchesPositionSum(String value, Set<Integer> positions, Set<Character> allowed) {
        int sum = 0;
        for (Integer position : positions) {
            if (position >= value.length()) return false;
            char digit = value.charAt(position);
            if (digit == 'X') return false;
            sum += digit - '0';
        }
        return allowed.contains((char) ('0' + sum % 10));
    }

    private void applyPositionSumGroup(List<String> values, String action, List<PositionSumRule> rules) {
        boolean take = !"除".equals(action);
        values.removeIf(value -> rules.stream()
                .allMatch(rule -> matchesPositionSum(value, rule.positions(), rule.allowed())) != take);
    }

    private boolean matchesUpperPrizeInventory(String value, Set<Integer> constrained, String upperDigits) {
        Map<Character, Integer> upperInventory = new HashMap<>();
        upperDigits.chars().forEach(item -> upperInventory.merge((char) item, 1, Integer::sum));
        Map<Character, Integer> actualInventory = new HashMap<>();
        int openPositionCount = 0;
        for (int index = 0; index < value.length(); index++) {
            char digit = value.charAt(index);
            if (digit == 'X' || constrained.contains(index)) continue;
            openPositionCount++;
            actualInventory.merge(digit, 1, Integer::sum);
        }
        if (upperDigits.length() >= openPositionCount) {
            return actualInventory.entrySet().stream()
                    .allMatch(entry -> upperInventory.getOrDefault(entry.getKey(), 0) >= entry.getValue());
        }
        return upperInventory.entrySet().stream()
                .allMatch(entry -> actualInventory.getOrDefault(entry.getKey(), 0) >= entry.getValue());
    }

    private boolean matchesOppositeSequence(String value, String sequence) {
        if (sequence.isEmpty()) return hasOppositePair(value);
        Set<Character> required = chars(sequence);
        Set<Character> actual = value.chars().filter(item -> item != 'X')
                .mapToObj(item -> (char) item).collect(java.util.stream.Collectors.toSet());
        return actual.containsAll(required);
    }

    private boolean hasOppositePair(String value) {
        for (int first = 0; first < value.length(); first++) {
            for (int second = first + 1; second < value.length(); second++) {
                if (isOppositePair(value, first, second)) return true;
            }
        }
        return false;
    }

    private boolean hasTwoDisjointOppositePairs(String value) {
        for (int first = 0; first < value.length(); first++) {
            for (int second = first + 1; second < value.length(); second++) {
                if (!isOppositePair(value, first, second)) continue;
                for (int third = 0; third < value.length(); third++) {
                    if (third == first || third == second) continue;
                    for (int fourth = third + 1; fourth < value.length(); fourth++) {
                        if (fourth == first || fourth == second) continue;
                        if (isOppositePair(value, third, fourth)) return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isOppositePair(String value, int first, int second) {
        char left = value.charAt(first);
        char right = value.charAt(second);
        return left != 'X' && right != 'X' && Math.abs(left - right) == 5;
    }

    private boolean matchesAnyAttributeArrangement(String value, Predicate<String> matches) {
        if (matches.test(value)) return true;
        // 四字现 checks all position filters on the same arrangement, then keeps the original combination.
        List<String> arrangements = new ArrayList<>();
        multisetArrangements(value, value.length(), new StringBuilder(), new boolean[value.length()], arrangements);
        return arrangements.stream().anyMatch(matches);
    }

    private boolean matchesAttributePattern(String value, String pattern, boolean requireBlankX) {
        int comparedLength = Math.min(value.length(), pattern.length());
        // 字现仍用四位筛选模板，超出号码长度的空位只能是占位符。
        if (pattern.substring(comparedLength).chars().anyMatch(item -> item != '+' && item != 'X')) return false;
        for (int index = 0; index < comparedLength; index++) {
            char digit = value.charAt(index);
            if (pattern.charAt(index) == '+') continue;
            if (pattern.charAt(index) == 'X') {
                // Keep legacy take-pattern wildcard behavior; in an exclusion, X denotes an empty position.
                if (requireBlankX && digit != 'X') return false;
                continue;
            }
            if (digit == 'X') return false;
            int number = digit - '0';
            boolean matches = switch (pattern.charAt(index)) {
                case '大' -> number >= 5;
                case '小' -> number < 5;
                case '单' -> number % 2 == 1;
                case '双' -> number % 2 == 0;
                default -> false;
            };
            if (!matches) return false;
        }
        return true;
    }

    private boolean matchesAllAttribute(String value, char attribute, boolean requireFourPositions) {
        int count = 0;
        for (int index = 0; index < value.length(); index++) {
            char digit = value.charAt(index);
            if (digit == 'X') continue;
            count++;
            int number = digit - '0';
            boolean matches = switch (attribute) {
                case '大' -> number >= 5;
                case '小' -> number < 5;
                case '单' -> number % 2 == 1;
                case '双' -> number % 2 == 0;
                default -> false;
            };
            if (!matches) return false;
        }
        return requireFourPositions ? count == 4 : count > 0;
    }

    private RotatedFixed extractRotatedFixed(String expression) {
        Matcher modeFirstSinglePool = Pattern.compile(
                "^([二三四])(?:字)?定(取|除)?配([0-9]+)"
                        + "(?=(?:两|二)数合|三数合|四数合|含|取|除|值|各|=|$)")
                .matcher(expression);
        if (modeFirstSinglePool.find()) {
            int count = CHINESE_COUNT.get(modeFirstSinglePool.group(1).charAt(0));
            return new RotatedFixed(List.of(chars(modeFirstSinglePool.group(3))), count,
                    "除".equals(modeFirstSinglePool.group(2)));
        }
        // A single leading 配 pool means that at least one of the fixed positions must hit the pool.
        Matcher singlePool = Pattern.compile("^(取|除)?配([0-9]+)([二三四])(?:字)?定")
                .matcher(expression);
        if (singlePool.find()) {
            int count = CHINESE_COUNT.get(singlePool.group(3).charAt(0));
            return new RotatedFixed(List.of(chars(singlePool.group(2))), count,
                    "除".equals(singlePool.group(1)));
        }
        // The legacy room also accepts the play name before the two rotated pools: 四定配A配B.
        Matcher modeFirst = Pattern.compile("^([二三四])(?:字)?定(取|除)?配([0-9]+(?:配[0-9]+)+)")
                .matcher(expression);
        if (modeFirst.find()) {
            int count = CHINESE_COUNT.get(modeFirst.group(1).charAt(0));
            List<Set<Character>> pools = Arrays.stream(modeFirst.group(3).split("配"))
                    .map(this::chars)
                    .toList();
            if (pools.size() < 2 || pools.size() > count) throw exception(BET_CONTENT_INVALID);
            return new RotatedFixed(pools, count, "除".equals(modeFirst.group(2)));
        }
        Matcher matcher = Pattern.compile("^(取|除)?(?:配)?([0-9]+(?:配[0-9]+)+)"
                        + "(?:配?([二三四])(?:字)?定|配(?=.+))")
                .matcher(expression);
        if (!matcher.find()) return null;
        // A closing 配 before valid filters can stand for 配四定 in the legacy suffix form.
        String mode = matcher.group(3);
        if (mode == null && !validateDocumentFilters(expression.substring(matcher.end()))) return null;
        int count = mode == null ? 4 : CHINESE_COUNT.get(mode.charAt(0));
        List<Set<Character>> pools = Arrays.stream(matcher.group(2).split("配"))
                .map(this::chars)
                .toList();
        if (pools.size() < 2 || pools.size() > count) throw exception(BET_CONTENT_INVALID);
        return new RotatedFixed(pools, count, "除".equals(matcher.group(1)));
    }

    private MixedPositionRotatedFixed extractMixedPositionRotatedFixed(String expression) {
        Matcher matcher = MIXED_FOUR_FIXED.matcher(expression);
        if (!matcher.find()) return null;

        Map<Integer, Set<Character>> positionGroups = extractPositionGroups(matcher.group(1));
        if (positionGroups.isEmpty() || positionGroups.size() > 3) throw exception(BET_CONTENT_INVALID);
        List<Set<Character>> pools = Arrays.stream(matcher.group(3).split("配"))
                .map(this::chars)
                .toList();
        if (pools.size() < 2 || pools.size() > 4) throw exception(BET_CONTENT_INVALID);
        return new MixedPositionRotatedFixed(matcher.group(1),
                new RotatedFixed(pools, 4, "除".equals(matcher.group(2))));
    }

    private RotatedFixed extractRotatedFiveTwo(String expression) {
        Matcher matcher = Pattern.compile("^(除)?(?:配)?([0-9]+配[0-9]+)配?五位二定")
                .matcher(expression);
        if (!matcher.find()) return null;
        List<Set<Character>> pools = Arrays.stream(matcher.group(2).split("配"))
                .map(this::chars)
                .toList();
        return new RotatedFixed(pools, 2, matcher.group(1) != null);
    }

    private List<String> applyRotatedFixedFilter(List<String> input, RotatedFixed rotatedFixed) {
        List<String> result = new ArrayList<>(input);
        result.removeIf(value -> matchesRotatedPools(value, rotatedFixed.pools(), 0, new boolean[value.length()])
                == rotatedFixed.exclude());
        return result;
    }

    private boolean matchesRotatedPools(String value, List<Set<Character>> pools, int poolIndex,
                                        boolean[] usedPositions) {
        if (poolIndex == pools.size()) return true;
        Set<Character> pool = pools.get(poolIndex);
        for (int position = 0; position < value.length(); position++) {
            if (usedPositions[position] || value.charAt(position) == 'X' || !pool.contains(value.charAt(position))) {
                continue;
            }
            usedPositions[position] = true;
            if (matchesRotatedPools(value, pools, poolIndex + 1, usedPositions)) return true;
            usedPositions[position] = false;
        }
        return false;
    }

    private Integer explicitFixedCount(String expression) {
        Matcher matcher = Pattern.compile("(?:全倒|倒)?([一二三四])定").matcher(expression);
        return matcher.find() ? CHINESE_COUNT.get(matcher.group(1).charAt(0)) : null;
    }

    private List<String> fullFixedSpace(int count) {
        return fullFixedSpace(count, 4, chars(DIGITS));
    }

    private List<String> fullFixedSpace(int count, int patternLength, Set<Character> digits) {
        List<String> result = new ArrayList<>();
        List<Integer> available = new ArrayList<>();
        for (int position = 0; position < patternLength; position++) available.add(position);
        for (List<Integer> positions : combinations(available, count)) {
            Map<Integer, Set<Character>> groups = new HashMap<>();
            positions.forEach(position -> groups.put(position, digits));
            expandCartesian(positions, groups, 0, "X".repeat(patternLength).toCharArray(), result);
        }
        return result;
    }

    private int detectFixedCount(String expression) {
        Integer explicit = explicitFixedCount(expression);
        if (explicit != null) return explicit;

        // “四数合” evaluates the sum across all four lottery positions. When it is the leading
        // unscoped condition, it therefore supplies the otherwise omitted 四定位 base space.
        if (Pattern.compile("^四数合[0-9]+").matcher(expression).find()) return 4;

        // Keep count detection aligned with expandPositionExpression: only the leading position pools
        // form the implicit base, while position-sum filters add every position they reference. Scanning
        // the complete expression as a position pool can cross a filter boundary and misread text such
        // as "千百合012356789千百十个合..." as the pool "012356789千", incorrectly producing 一定位.
        String base = expression.split("。")[0].split("(?:除|含|取|上奖)")[0];
        boolean startsWithPositionPool = Pattern.compile(
                "^(?:(?:头|千|百|十|尾|个)+[0-9]+|[0-9]+(?:头|千|百|十|尾|个)+)")
                .matcher(base).find();
        Set<Integer> positions = startsWithPositionPool
                ? new LinkedHashSet<>(extractPositionGroups(base).keySet()) : new LinkedHashSet<>();
        Matcher sums = Pattern.compile("((?:头|千|百|十|尾|个){1,4})合").matcher(expression);
        while (sums.find()) {
            positions.addAll(positionIndexes(sums.group(1)));
        }
        if (!positions.isEmpty() && positions.size() <= 4) return positions.size();
        throw exception(BET_CONTENT_INVALID);
    }

    private ParsedBet basicBet(String selection, BigDecimal amount, BetPricing pricing) {
        String play = "大小".contains(selection) ? "大小" : "单双".contains(selection) ? "单双" : "龙虎";
        if ("龙虎".equals(play)) {
            String code = "和".equals(selection) ? "regexh" : "regexlh";
            return configuredBet(play, selection, amount, code, pricing);
        }
        return new ParsedBet(play, selection, amount, pricing.basicRate(selection));
    }

    private ParsedBet configuredBet(String play, String selection, BigDecimal amount, String code, BetPricing pricing) {
        return new ParsedBet(play, selection, amount, pricing.configuredRate(code, amount));
    }

    private record BetPricing(List<OddDO> odds, boolean preview) {

        private BigDecimal basicRate(String selection) {
            if (preview) return null;
            OddDO configured = odds.stream().filter(item -> "启用".equals(item.getStatus())
                    && (selection.equals(item.getItem()) || selection.equals(item.getPlay()))).findFirst().orElse(null);
            return configured == null ? new BigDecimal("1.98") : configured.getRate();
        }

        private BigDecimal configuredRate(String code, BigDecimal amount) {
            if (preview) return null;
            OddDO odd = odds.stream().filter(item -> code.equals(item.getCode())).findFirst().orElse(null);
            if (odd == null && FIVE_POSITION_TWO_ODD_CODE.equals(code)) {
                // Legacy owners can inherit 二定位 until they have a dedicated 五位二定 row.
                odd = odds.stream().filter(item -> "regex2d".equals(item.getCode())).findFirst().orElse(null);
            }
            if (odd == null || !"启用".equals(odd.getStatus()) || odd.getRate() == null || odd.getRate().signum() <= 0) {
                throw exception(PLAY_TYPE_DISABLED);
            }
            if (odd.getMinLimit() != null && amount.compareTo(odd.getMinLimit()) < 0) {
                throw exception(BET_LIMIT_INVALID);
            }
            if (odd.getMaxLimit() != null && amount.compareTo(odd.getMaxLimit()) > 0) {
                throw exception(BET_AMOUNT_ABOVE_MAX);
            }
            return odd.getRate();
        }
    }

    private BigDecimal amount(String value) {
        try {
            BigDecimal raw = new BigDecimal(value);
            if (raw.scale() > 2) throw new NumberFormatException();
            BigDecimal amount = raw.stripTrailingZeros();
            if (amount.signum() <= 0) throw new NumberFormatException();
            return amount;
        } catch (NumberFormatException ex) {
            throw exception(BET_CONTENT_INVALID);
        }
    }

    private List<String> splitCommands(String rawContent) {
        return splitCommandGroups(rawContent).stream()
                .flatMap(command -> splitSharedAmountCommands(command).stream()).toList();
    }

    private List<String> splitCommandGroups(String rawContent) {
        String value = trimCommandSeparators(rawContent);
        if (value.isEmpty()) return List.of(value);
        // A copied Markdown line break may leave a backslash after the amount.
        List<String> explicitCommands = splitExplicitCommands(value);
        if (explicitCommands.size() > 1 && explicitCommands.stream().allMatch(this::hasAmountSuffix)) {
            return explicitCommands.stream().flatMap(command -> splitCommandGroups(command).stream()).toList();
        }
        validateQuickTranslationLineGrouping(value);
        // A sequence of numeric slash bets has no "各金额" marker. Split it before
        // normalization removes separators and joins the next number into the amount.
        List<String> slashCommands = List.of(value.split("[，,、；;\\s]+"));
        if (slashCommands.size() > 1 && slashCommands.stream()
                .allMatch(command -> command.matches("\\d{1,4}/" + AMOUNT_VALUE_PATTERN))) {
            return slashCommands;
        }
        boolean fixedPatternInput = value.contains("*") || value.matches(
                "(?s)[0-9]{4}各" + AMOUNT_VALUE_PATTERN
                        + "(?:[.、/,，@；;\\s]+[0-9]{4}各" + AMOUNT_VALUE_PATTERN + ")+[；;]?");
        String separatorPattern = fixedPatternInput ? "[，,、；;./@\\s]+" : "[，,、；;\\s]+";
        Matcher amountMatcher = COMMAND_AMOUNT_PATTERN.matcher(value);
        List<String> commands = new ArrayList<>();
        int start = 0;
        while (amountMatcher.find()) {
            String command = value.substring(start, amountMatcher.end())
                    .replaceFirst("^" + separatorPattern, "")
                    .trim();
            if (!command.isEmpty()) commands.add(command);
            start = amountMatcher.end();
        }
        String remaining = value.substring(start).replaceAll(separatorPattern, "");
        return !remaining.isEmpty() || commands.size() <= 1 ? List.of(value) : commands;
    }

    private List<String> splitSharedAmountCommands(String value) {
        List<String> inherited = splitInheritedMultilineCommands(value);
        if (inherited == null) inherited = splitInheritedReverseNumbers(value);
        return inherited != null ? inherited : splitSharedReverseFixedAmount(value);
    }

    private List<String> splitSharedReverseFixedAmount(String value) {
        if (value.indexOf('倒') == value.lastIndexOf('倒')) return List.of(value);
        Matcher amount = SHARED_REVERSE_AMOUNT.matcher(value);
        if (!amount.find()) return List.of(value);

        // Each clause declares its own rotation size and inherits only the final unit amount.
        Matcher clause = SHARED_REVERSE_FIXED_CLAUSE.matcher(value).region(0, amount.start());
        List<String> commands = new ArrayList<>();
        int end = 0;
        while (clause.find()) {
            commands.add(clause.group(1) + amount.group());
            end = clause.end();
        }
        return end == amount.start() && commands.size() > 1 ? commands : List.of(value);
    }

    private List<String> splitExplicitCommands(String value) {
        return COMMAND_SEPARATOR.splitAsStream(value).map(String::trim).filter(command -> !command.isEmpty()).toList();
    }

    private String trimCommandSeparators(String rawContent) {
        return rawContent == null ? "" : rawContent.trim().replaceFirst("[，,、；;\\s]+$", "");
    }

    /**
     * Digit-only lines inherit the final line's 上奖四定, 字现, or reverse mode and unit amount.
     * Each expanded line is parsed independently, including any overlapping selections.
     */
    private List<String> splitInheritedMultilineCommands(String value) {
        List<String> lines = Arrays.stream(value.split("\\R+", -1)).map(String::trim).toList();
        if (lines.size() < 2) return null;
        String finalLine = lines.get(lines.size() - 1);
        Matcher finalCommand = INHERITED_MULTILINE_SUFFIX.matcher(finalLine);
        if (finalCommand.matches()) {
            return inheritNumberSuffix(lines, "[0-9]+", finalCommand.group(1));
        }
        Matcher slash = INHERITED_FOUR_DIGIT_SLASH.matcher(finalLine);
        return slash.matches() ? inheritNumberSuffix(lines, "[0-9]{4}", "各" + slash.group(1)) : null;
    }

    private List<String> splitInheritedReverseNumbers(String value) {
        List<String> parts = splitExplicitCommands(value);
        if (parts.size() < 2) return null;
        Matcher reverse = INHERITED_REVERSE_SUFFIX.matcher(parts.get(parts.size() - 1));
        if (!reverse.matches()) return null;

        String filters = reverse.group(2);
        if (!filters.isEmpty() && (!reverse.group(1).matches(EXPLICIT_REVERSE_FIXED_MODE)
                || !validateDocumentFilters(normalizeQuickTranslation(filters)))) return null;
        return inheritNumberSuffix(parts, "[0-9]+", reverse.group(1) + filters + reverse.group(3));
    }

    private List<String> inheritNumberSuffix(List<String> parts, String poolPattern, String suffix) {
        int last = parts.size() - 1;
        List<String> commands = new ArrayList<>(parts.size());
        for (String pool : parts.subList(0, last)) {
            if (!pool.matches(poolPattern)) return null;
            commands.add(pool + suffix);
        }
        commands.add(parts.get(last));
        return commands;
    }

    private void validateQuickTranslationLineGrouping(String value) {
        boolean hasStandaloneBatchAmount = Arrays.stream(value.split("\\R+", -1))
                .map(String::trim)
                .anyMatch(line -> line.matches("(?:各|=)" + AMOUNT_VALUE_PATTERN));
        if (hasStandaloneBatchAmount) {
            Matcher allAmounts = COMMAND_AMOUNT_PATTERN.matcher(value);
            int amountCount = 0;
            while (allAmounts.find()) amountCount++;
            if (amountCount > 1) throw exception(BET_CONTENT_INVALID);
        }
        for (String line : value.split("\\R+", -1)) {
            Matcher matcher = COMMAND_AMOUNT_PATTERN.matcher(line);
            List<String> commands = new ArrayList<>();
            int start = 0;
            boolean hasUnseparatedBoundary = false;
            while (matcher.find()) {
                if (start > 0 && start < line.length()
                        && !line.substring(start, start + 1).matches("[，,、；;./@\\s]")) {
                    hasUnseparatedBoundary = true;
                }
                String command = line.substring(start, matcher.end())
                        .replaceFirst("^[，,、；;./@\\s]+", "").trim();
                if (!command.isEmpty()) commands.add(command);
                start = matcher.end();
            }
            if (commands.size() <= 1) continue;
            String remaining = line.substring(start).replaceAll("[，,、；;./@\\s]+", "");
            if (!remaining.isEmpty()) {
                throw exception(BET_CONTENT_INVALID);
            }
            boolean concatenatedFixedCommands = line.matches(
                    "^(?:[0-9]{4}(?:各|=)(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?){2,}$");
            boolean concatenatedDottedPositionCommands = hasUnseparatedBoundary && line.contains("。");
            boolean concatenatedInferredThreeFixed = hasUnseparatedBoundary && commands.stream()
                    .map(command -> command.replaceAll("\\h+", ""))
                    .anyMatch(command -> !inferredThreeFixedLayout(command).isEmpty());
            if (concatenatedFixedCommands || concatenatedDottedPositionCommands || concatenatedInferredThreeFixed) {
                throw exception(BET_CONTENT_INVALID);
            }
        }
    }

    private String normalize(String value) {
        if (value == null) return "";
        return normalizeLegacyGrammar(normalizeOppositePairSuffixAlias(
                value.trim().replaceAll("[，,、；;\\s]+", "")
                        .replace('：', ':').replace('末', '尾').replace("两定", "二定")
                        .replace('跑', '走').replace('移', '走')));
    }

    private String normalizeLegacyGrammar(String value) {
        String reverseModeNormalized = NUMERIC_REVERSE_FIXED_MODE.matcher(value)
                .replaceAll(mode -> mode.group(1) + "一二三四".charAt(mode.group(2).charAt(0) - '1'));
        String normalized = normalizeHyphenatedOppositePairs(reverseModeNormalized)
                .replaceAll("值(\\d+)-(\\d+)", "值范围$1-$2")
                // A bare trailing take does not add a second opposite-pair rule after an explicit exclusion.
                .replaceAll("(除对数[0-9]{2,})取对数(?=各|=|$)", "$1")
                .replaceFirst("^([0-9]+(?:全)?倒[二三四])字定", "$1定")
                .replaceFirst("^([0-9]+)倒三(?:字)?现(?=各|=|$)", "$1三现")
                .replaceFirst("^([0-9]{4})四(?:字)?定(?=各|=|$)", "$1倒四定");
        if (CLOSING_PAIR_POOL.matcher(normalized).find()) {
            // In the closing-配 form, a lone digit between these two exclusions is ignored.
            normalized = STRAY_DIGIT_AFTER_SIBLING_EXCLUSION.matcher(normalized).replaceAll("$1");
        }
        boolean leadingSharedPositionPool = Pattern.compile(
                "^(?:头|千|百|十|尾|个|五){2,5}[0-9]+")
                .matcher(normalized).find();
        if (!leadingSharedPositionPool) {
            normalized = normalized.replaceAll(
                    "(取|除)([0-9]+)(头|千|百|十|尾|个|五)", "$1$3$2");
        }
        normalized = normalized
                .replaceAll("除双(?![大小单双重X+])", "除双重")
                .replaceAll("排(?!除)(?=\\d)", "排除")
                .replace("除取", "取");
        Matcher modeBeforePositionWalk = Pattern.compile(
                "^([二三四])定((?:千|百|十|个)[0-9]+走[0-9]+)(.*)$").matcher(normalized);
        if (modeBeforePositionWalk.matches()) {
            normalized = modeBeforePositionWalk.group(2) + modeBeforePositionWalk.group(1) + "定"
                    + modeBeforePositionWalk.group(3);
        }
        Matcher modeBeforeReverse = Pattern.compile("^([二三四])定([0-9]+)倒(.*)$").matcher(normalized);
        if (modeBeforeReverse.matches()) {
            normalized = modeBeforeReverse.group(2) + "倒" + modeBeforeReverse.group(1) + "定"
                    + modeBeforeReverse.group(3);
        }
        Matcher singleDigitUpperTwoFixed = Pattern.compile("^([0-9])上奖(?:二|两)(?:字)?定$")
                .matcher(normalized);
        if (singleDigitUpperTwoFixed.matches()) {
            // The reference room treats "3上奖二定" as the same 40-item upper-prize template as
            // "3上奖".  Do not rewrite it to "二定上奖3", which would apply a generic digit filter
            // to all six position pairs and incorrectly expand to 6 * 19 = 114 items.
            return singleDigitUpperTwoFixed.group(1) + "上奖";
        }
        Matcher upperBeforeMode = Pattern.compile("^([0-9]+)上奖([二三四])(?:字)?定(.*)$")
                .matcher(normalized);
        if (upperBeforeMode.matches()) {
            normalized = upperBeforeMode.group(2) + "定上奖" + upperBeforeMode.group(1)
                    + upperBeforeMode.group(3);
        }
        Matcher upperAfterMode = Pattern.compile("^([二三四])(?:字)?定([0-9]+)上奖(.*)$")
                .matcher(normalized);
        if (upperAfterMode.matches()) {
            normalized = upperAfterMode.group(1) + "定上奖" + upperAfterMode.group(2)
                    + upperAfterMode.group(3);
        }
        Matcher upperReversePool = Pattern.compile("^([二三四])定上奖([0-9]+)(?:全)?倒([0-9]+)(.*)$")
                .matcher(normalized);
        if (upperReversePool.matches()) {
            normalized = upperReversePool.group(3) + "倒" + upperReversePool.group(1) + "定上奖"
                    + upperReversePool.group(2) + upperReversePool.group(4);
        }
        Matcher modeBeforeUpper = Pattern.compile("^([0-9]+)([二三四])定上奖(.*)$").matcher(normalized);
        if (modeBeforeUpper.matches()) {
            normalized = modeBeforeUpper.group(2) + "定上奖" + modeBeforeUpper.group(1)
                    + modeBeforeUpper.group(3);
        }
        Matcher implicitPairedFour = Pattern.compile("^([0-9]+(?:配[0-9]+)+)。(.*)$").matcher(normalized);
        if (implicitPairedFour.matches()) {
            normalized = "取配" + implicitPairedFour.group(1) + "四定" + implicitPairedFour.group(2);
        }
        Matcher implicitLeadingPairedFour = Pattern.compile("^(配[0-9]+配[0-9]+)"
                        + "(?=含|两数合|三数合|四数合|取|除|值|(?:头|千)百十(?:尾|个)合[0-9]+)(.*)$")
                .matcher(normalized);
        if (implicitLeadingPairedFour.matches()) {
            normalized = "取" + implicitLeadingPairedFour.group(1) + "四定"
                    + implicitLeadingPairedFour.group(2);
        }
        normalized = normalizeMixedFourFixedMode(inferFourFixedForPairedFilters(normalized));
        if (normalized.contains("取兄弟") && (MIXED_FOUR_FIXED.matcher(normalized).find()
                || isImplicitFourFixedNumberSum(QUICK_PICK_AMOUNT_SUFFIX.matcher(normalized).replaceFirst(""))
                || supportsSiblingAliasWithBase(normalized)
                || Pattern.compile(
                        "^(?:除配[0-9]+配[0-9]+四(?:字)?定(?:位)?"
                                + "|四(?:字)?定(?:位)?(?:(?:取|除)?配[0-9]+(?:配[0-9]+){1,3})?"
                                + "(?:取|除)?[头千百十尾个]{2,4}合[0-9]+)")
                .matcher(normalized).find())) {
            normalized = normalized.replace("取兄弟", "取两兄弟");
        }
        // A leading sibling filter may precede the position pools of a 四定 command.
        normalized = normalized.replaceFirst(
                "^(取|除)兄弟(?=(?:含[0-9]+)?[头千百十尾个][0-9]+.*四(?:字)?定)", "$1两兄弟");
        return normalized;
    }

    private String inferFourFixedForPairedFilters(String expression) {
        Matcher pools = LEADING_PAIR_POOLS.matcher(expression);
        if (!pools.find()) return expression;

        String tail = expression.substring(pools.end());
        String filters = normalizedDocumentFilterText(tail);
        boolean implied = pools.group(1) == null
                ? EXPLICIT_POSITION_SUM_START.matcher(filters).find() && hasFourPositionSum(filters)
                : LEADING_TWO_NUMBER_SUM_FILTER.matcher(filters).find()
                    && FOUR_POSITION_ATTRIBUTE_FILTER.matcher(filters).find();
        if (!implied || !validateDocumentFilters(filters)) return expression;
        return pools.group() + "四定" + tail;
    }

    private boolean supportsSiblingAliasWithBase(String expression) {
        String command = normalizedDocumentFilterText(expression);
        Matcher base = SIBLING_ALIAS_WITH_BASE.matcher(command);
        if (base.find()) {
            // Treat 取两数合 as a positive sum when checking the alias. Keep the explicit action in the command.
            String filters = command.substring(base.end()).replaceAll("取(?=(?:两|二)数合[0-9]+)", "");
            return validateDocumentFilters(filters);
        }

        // A filter-only command beginning with a position sum can omit 四定 when a sum uses all four positions.
        return EXPLICIT_POSITION_SUM_START.matcher(command).find()
                && hasFourPositionSum(command) && validateDocumentFilters(command);
    }

    private String normalizedDocumentFilterText(String value) {
        return QUICK_PICK_AMOUNT_SUFFIX.matcher(value).replaceFirst("")
                .replace('头', '千').replace('尾', '个').replace('+', 'X');
    }

    private boolean hasFourPositionSum(String expression) {
        return FOUR_POSITION_SUM.matcher(expression).results()
                .anyMatch(sum -> positionIndexes(sum.group(1)).size() == 4);
    }

    private String normalizeMixedFourFixedMode(String expression) {
        Matcher mixed = MIXED_FOUR_FIXED_WITH_LEADING_OR_OMITTED_MODE.matcher(expression);
        if (!mixed.find()) return expression;

        String tail = expression.substring(mixed.end());
        if (mixed.group(1) == null) {
            // A sum over all four positions supplies the omitted mode.
            String filters = normalizedDocumentFilterText(tail);
            if (!hasFourPositionSum(filters) || !validateDocumentFilters(filters)) {
                return expression;
            }
        }
        return expression.substring(mixed.start(2), mixed.end()) + "四定" + tail;
    }

    private String normalizeHyphenatedOppositePairs(String value) {
        Matcher matcher = Pattern.compile("(取|除)对数([0-9]{2}(?:-[0-9]{2})+)").matcher(value);
        StringBuffer normalized = new StringBuffer();
        while (matcher.find()) {
            String action = matcher.group(1);
            String replacement = Arrays.stream(matcher.group(2).split("-"))
                    .map(group -> action + "对数" + group)
                    .reduce("", String::concat);
            matcher.appendReplacement(normalized, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(normalized);
        return normalized.toString();
    }

    private String lastFilterAction(String expression, int endExclusive) {
        Matcher action = Pattern.compile("(?<!排)(取|除)").matcher(expression.substring(0, endExclusive));
        String result = null;
        while (action.find()) result = action.group(1);
        return result;
    }

    private boolean hasAmountSuffix(String command) {
        return normalizeTerminalAmountPoint(command).matches("(?s).+(?:各|=|/)(?:" + AMOUNT_VALUE_PATTERN + ")$");
    }

    private String normalizeTerminalAmountPoint(String content) {
        return TRAILING_INTEGER_AMOUNT_POINT.matcher(content).replaceFirst("$1");
    }

    private boolean hasZeroPaddedFullReverseAmount(String command) {
        return command.contains("全倒") && ZERO_PADDED_IMPLICIT_FULL_REVERSE_AMOUNT.matcher(
                normalizeTerminalAmountPoint(command).replaceAll("\\h+", "")).matches();
    }

    private String normalizeOppositePairSuffixAlias(String value) {
        Matcher matcher = Pattern.compile(
                "(?:(取|除))?([0-9]{2})对(?=各|=|$|取|除|含|排除|上奖|(?:两|二)数合|三数合|四数合|值|千|百|十|个|五)")
                .matcher(value);
        StringBuffer normalized = new StringBuffer();
        while (matcher.find()) {
            String action = matcher.group(1) == null ? "取" : matcher.group(1);
            matcher.appendReplacement(normalized,
                    Matcher.quoteReplacement(action + "对数" + matcher.group(2)));
        }
        matcher.appendTail(normalized);
        return normalized.toString();
    }

    private void validateOppositePairTokens(String value) {
        String remaining = value.replaceAll("(?:取|除)(?:(?:两|二)对数|对数[0-9]*)", "");
        if (remaining.indexOf('对') >= 0) throw exception(BET_CONTENT_INVALID);
    }

    private String normalizeReferenceAmountAlias(String content) {
        Matcher matcher = Pattern.compile(
                "^(.*(?:倒[一二三四]定|[二三四]定倒))/(" + AMOUNT_VALUE_PATTERN + ")$").matcher(content);
        if (!matcher.matches()) return content;
        return matcher.group(1) + "各" + matcher.group(2);
    }

    private String normalizeReverseFixedAlias(String content) {
        String modeBeforePool = normalizeModeBeforePoolReverse(content);
        if (!modeBeforePool.equals(content)) return modeBeforePool;
        Matcher suffixInventory = Pattern.compile(
                "^((?:(?:头|千|百|十|尾|个)+[0-9]+)+)([二三四])(?:字)?定(.*?)(?:全)?倒([0-9]+)"
                        + "(各" + AMOUNT_VALUE_PATTERN + ")$")
                .matcher(content);
        if (suffixInventory.matches()) {
            return suffixInventory.group(4) + "倒" + suffixInventory.group(2) + "定"
                    + suffixInventory.group(1) + suffixInventory.group(3) + suffixInventory.group(5);
        }
        Matcher pairedWithDelayedMode = Pattern.compile(
                "^([0-9]+)(?:全)?倒配([0-9]+(?:配[0-9]+)*)(.*?)([二三四])(?:字)?定"
                        + "(.*各" + AMOUNT_VALUE_PATTERN + ")$")
                .matcher(content);
        if (pairedWithDelayedMode.matches()) {
            return pairedWithDelayedMode.group(1) + "倒配" + pairedWithDelayedMode.group(2)
                    + pairedWithDelayedMode.group(4) + "定" + pairedWithDelayedMode.group(3)
                    + pairedWithDelayedMode.group(5);
        }
        Matcher matcher = Pattern.compile(
                "^([0-9]+)([二三四])定倒(.*各" + AMOUNT_VALUE_PATTERN + ")$").matcher(content);
        if (matcher.matches()) {
            return matcher.group(1) + "倒" + matcher.group(2) + "定" + matcher.group(3);
        }
        Matcher implicitFour = Pattern.compile(
                "^([0-9]+)(?:全)?倒(?![一二三四]定|五位二定|配)(.*各" + AMOUNT_VALUE_PATTERN + ")$").matcher(content);
        if (implicitFour.matches()) {
            return implicitFour.group(1) + "倒四定" + implicitFour.group(2);
        }
        return content;
    }

    private String normalizeModeBeforePoolReverse(String content) {
        Matcher matcher = Pattern.compile("^([二三四]定|五位二定)(?:全)?倒([0-9]+)(.*)$").matcher(content);
        return matcher.matches()
                ? matcher.group(2) + "倒" + matcher.group(1) + matcher.group(3)
                : content;
    }

    private String expandNumericFixedShorthand(String content) {
        Matcher matcher = Pattern.compile("^(\\d{1,4})各(" + AMOUNT_VALUE_PATTERN + ")$").matcher(content);
        if (!matcher.matches()) return content;
        String digits = matcher.group(1);
        String positions = switch (digits.length()) {
            case 1 -> "个";
            case 2 -> "十个";
            case 3 -> "百十个";
            default -> "千百十个";
        };
        StringBuilder expanded = new StringBuilder();
        for (int index = 0; index < digits.length(); index++) {
            expanded.append(positions.charAt(index)).append(digits.charAt(index));
        }
        return expanded.append("各").append(matcher.group(2)).toString();
    }

    private List<IndexedBet> indexed(List<String> selections, String play, BigDecimal amount, BigDecimal odds, int index) {
        if (selections.isEmpty()) throw new NoMatchingSelections();
        return selections.stream().map(selection -> new IndexedBet(index,
                new ParsedBet(play, selection, amount, odds))).toList();
    }

    private void addPositionProduct(Set<String> values, int left, int right, String leftDigits, String rightDigits) {
        for (char a : leftDigits.toCharArray()) for (char b : rightDigits.toCharArray()) {
            char[] pattern = "XXXX".toCharArray();
            pattern[left] = a;
            pattern[right] = b;
            values.add(new String(pattern));
        }
    }

    private void addDigits(Map<Integer, Set<Character>> result, int position, String values) {
        result.computeIfAbsent(position, ignored -> new LinkedHashSet<>()).addAll(chars(values));
    }

    private Set<Character> chars(String value) {
        Set<Character> result = new LinkedHashSet<>();
        for (char item : value.toCharArray()) result.add(item);
        return result;
    }

    private void combinationsWithReplacement(List<Character> current, int start, int count, List<String> result) {
        combinationsWithReplacement(current, new ArrayList<>(chars(DIGITS)), start, count, result);
    }

    private void combinationsWithReplacement(List<Character> current, List<Character> source,
                                             int start, int count, List<String> result) {
        if (current.size() == count) {
            result.add(current.stream().map(String::valueOf).reduce("", String::concat));
            return;
        }
        for (int index = start; index < source.size(); index++) {
            current.add(source.get(index));
            combinationsWithReplacement(current, source, index, count, result);
            current.remove(current.size() - 1);
        }
    }

    private void multisetArrangements(String digits, int count, StringBuilder current, boolean[] used, List<String> result) {
        if (current.length() == count) {
            result.add(current.toString());
            return;
        }
        Set<Character> level = new HashSet<>();
        for (int index = 0; index < digits.length(); index++) {
            if (used[index] || !level.add(digits.charAt(index))) continue;
            used[index] = true;
            current.append(digits.charAt(index));
            multisetArrangements(digits, count, current, used, result);
            current.deleteCharAt(current.length() - 1);
            used[index] = false;
        }
    }

    private List<List<Integer>> choosePositions(int count) {
        return combinations(List.of(0, 1, 2, 3), count);
    }

    private <T> List<List<T>> combinations(List<T> source, int count) {
        List<List<T>> result = new ArrayList<>();
        combine(source, count, 0, new ArrayList<>(), result);
        return result;
    }

    private <T> void combine(List<T> source, int count, int start, List<T> current, List<List<T>> result) {
        if (current.size() == count) {
            result.add(new ArrayList<>(current));
            return;
        }
        for (int index = start; index < source.size(); index++) {
            current.add(source.get(index));
            combine(source, count, index + 1, current, result);
            current.remove(current.size() - 1);
        }
    }

    private void expandCartesian(List<Integer> positions, Map<Integer, Set<Character>> values, int index,
                                 char[] pattern, List<String> result) {
        if (index == positions.size()) {
            result.add(new String(pattern));
            return;
        }
        int position = positions.get(index);
        for (Character value : values.get(position)) {
            pattern[position] = value;
            expandCartesian(positions, values, index + 1, pattern, result);
        }
        pattern[position] = 'X';
    }

    private boolean matchesRepeat(String value, String rule) {
        Map<Character, Integer> counts = new HashMap<>();
        value.chars().filter(item -> item != 'X').forEach(item -> counts.merge((char) item, 1, Integer::sum));
        if ("双双重".equals(rule)) return counts.values().stream().mapToInt(count -> count / 2).sum() >= 2;
        int expected = "双重".equals(rule) ? 2 : "三重".equals(rule) ? 3 : 4;
        return counts.values().stream().anyMatch(count -> count >= expected);
    }

    private boolean hasSiblingRun(String value, int expected) {
        Set<Integer> values = new HashSet<>();
        value.chars().filter(item -> item != 'X').forEach(item -> values.add(item - '0'));
        for (int start = 0; start < 10; start++) {
            boolean matches = true;
            for (int offset = 0; offset < expected; offset++) {
                if (!values.contains((start + offset) % 10)) {
                    matches = false;
                    break;
                }
            }
            if (matches) return true;
        }
        return false;
    }

    private String chineseCount(int value) {
        return switch (value) {
            case 1 -> "一";
            case 2 -> "二";
            case 3 -> "三";
            case 4 -> "四";
            default -> String.valueOf(value);
        };
    }

    private record IndexedBet(int index, ParsedBet bet) {
    }

    private record DocBase(List<String> selections, String play, String code, int consumed) {
    }

    private static final class NoMatchingSelections extends RuntimeException {
    }

    private record RotatedFixed(List<Set<Character>> pools, int count, boolean exclude) {
    }

    private record MixedPositionRotatedFixed(String positionExpression, RotatedFixed rotatedFixed) {
    }

    private record PositionSumRule(Set<Integer> positions, Set<Character> allowed) {
    }

    private record PositionDigitRule(Set<Integer> positions, Set<Character> allowed) {
    }
}
