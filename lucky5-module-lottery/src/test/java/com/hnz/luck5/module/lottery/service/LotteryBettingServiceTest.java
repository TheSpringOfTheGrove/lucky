package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.framework.common.exception.ServiceException;
import com.hnz.luck5.module.lottery.dal.dataobject.OddDO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.BET_AMOUNT_ABOVE_MAX;
import static com.hnz.luck5.module.lottery.enums.ErrorCodeConstants.BET_LIMIT_INVALID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

class LotteryBettingServiceTest {

    private final LotteryBettingService service = new LotteryBettingService();
    private List<OddDO> odds;

    @BeforeEach
    void setUp() {
        odds = List.of(
                odd("regex1d", "一定位", "9"), odd("regex2d", "二定位", "96"),
                odd("regex5d2", "五位二定", "88"),
                odd("regex3d", "三定位", "960"), odd("regex4d", "四定位", "9600"),
                odd("regex2x", "二字现", "9"), odd("regex3x", "三字现", "45"),
                odd("regex4x", "四字现", "360"), odd("regex4d4", "四条", "7000"),
                odd("regexlh", "龙虎", "0"), odd("regexh", "和", "0"));
    }

    @Test
    void followsQuickTranslationDirectNumberAndPoolRules() {
        assertThat(service.parse("12XX=1", odds))
                .extracting(LotteryBettingService.ParsedBet::play,
                        LotteryBettingService.ParsedBet::selection)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("二定位", "12XX"));
        assertThat(service.parse("123X各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("123X");
        assertThat(service.parse("1XXX2各1", odds))
                .extracting(LotteryBettingService.ParsedBet::play,
                        LotteryBettingService.ParsedBet::selection)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("五位二定", "1XXX2"));
        assertThat(service.parse("123|123XX各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("11XX", "12XX", "13XX", "21XX", "22XX", "23XX",
                        "31XX", "32XX", "33XX");
        assertThat(service.parse("123XX123各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("1XX1", "1XX2", "1XX3", "2XX1", "2XX2", "2XX3",
                        "3XX1", "3XX2", "3XX3");
        assertThat(service.parse("12各1", odds))
                .extracting(LotteryBettingService.ParsedBet::play,
                        LotteryBettingService.ParsedBet::selection)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("二字现", "12"));
        assertThat(service.parse("123各1", odds))
                .extracting(LotteryBettingService.ParsedBet::play,
                        LotteryBettingService.ParsedBet::selection)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("三字现", "123"));
        assertThat(service.parse("1234=1", odds))
                .extracting(LotteryBettingService.ParsedBet::play,
                        LotteryBettingService.ParsedBet::selection)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("四定位", "1234"));
        assertThat(service.parse("1234现各1", odds).get(0).play()).isEqualTo("四字现");
        assertThat(service.parse("12xx=1", odds)).containsExactlyElementsOf(service.parse("12++=1", odds));
        assertThat(service.parse("头12尾34各1", odds)).containsExactlyElementsOf(
                service.parse("千12个34各1", odds));
        assertThat(service.parse("1234\n2345\n3456\n=1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("1234", "2345", "3456");
        assertThat(service.parse("千12二字定\n百34二字定\n=1", odds)).hasSize(40);
    }

    @Test
    void followsQuickTranslationPositionAndPlayRules() {
        assertThat(service.parse("千123百123十123个123各1", odds)).hasSize(81);
        assertThat(service.parse("123千123百123十各1", odds)).hasSize(27);
        assertThat(service.parse("千百123各1", odds)).hasSize(9);
        assertThat(service.parse("中肚123各1", odds)).hasSize(9);
        assertThat(service.parse("千大百小各1", odds)).hasSize(25);
        assertThat(service.parse("123二字定各1", odds)).hasSize(36);
        assertThat(service.parse("123二字现各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("12", "13", "23");
        assertThat(service.parse("千123四字定各1", odds)).hasSize(3_000);
        assertThat(service.parse("千12二字定各1", odds)).hasSize(20);
        assertThat(service.parse("千12三字定=1", odds)).hasSize(200);
        assertThat(service.parse("个12二字定各1", odds)).hasSize(20);
        assertThat(service.parse("千12各1", odds)).hasSize(20)
                .allSatisfy(item -> assertThat(item.play()).isEqualTo("二定位"));
    }

    @Test
    void matchesReferenceQuickPickCompoundOppositeUpperAndAttributeRules() {
        assertThat(service.parse("二定复式123各1", odds)).hasSize(54);
        assertThat(service.parse("二定除二定复式123各1", odds)).hasSize(546);
        assertThat(service.parse("千1二定复式12各1", odds)).hasSize(6);
        assertThat(service.parse("1配2二现复式12各1", odds)).hasSize(1);
        assertThat(service.parse("二现除二现复式123各1", odds)).hasSize(49);
        assertThat(service.parse("五位二定复式12各1", odds)).hasSize(16);
        assertThat(service.parse("五位二定除五位二定复式12各1", odds)).hasSize(384);

        assertThat(service.parse("二定上奖112各1", odds)).hasSize(18);
        assertThat(service.parse("二定上奖12各1", odds)).hasSize(12);
        assertThat(service.parse("四定除双重取对数各1", odds)).hasSize(3_120);

        assertThat(service.parse("二定取单+++取大+++各1", odds)).hasSize(90);
        assertThat(service.parse("二定除单+++各1", odds)).hasSize(450);
        assertThat(service.parse("二定除单单++各1", odds)).hasSize(575);
    }

    @Test
    void followsQuickTranslationDocumentedFilterCounts() {
        assertThat(service.parse("千12四字定取百双除个单各1", odds)).hasSize(500);
        assertThat(service.parse("千12直码取百双不要个单各1", odds)).hasSize(500);
        assertThat(service.parse("千123百345除双重各1", odds)).hasSize(8);
        assertThat(service.parse(
                "千12百345四字定两数合45值范围15-35除个1234除双重除二兄弟各1", odds))
                .hasSize(31);
        assertThat(service.parse("千123五3456两数合45678除双重各1", odds)).hasSize(10);
    }

    @Test
    void followsQuickTranslationFifthPositionRules() {
        assertThat(service.parse("123XXX123各1", odds)).hasSize(9)
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("1XXX1", "1XXX2", "1XXX3", "2XXX1", "2XXX2", "2XXX3",
                        "3XXX1", "3XXX2", "3XXX3");
        assertThat(service.parse("千123五123各1", odds)).hasSize(9);
        assertThat(service.parse("千123五123除双重各1", odds)).hasSize(6);
        assertThat(service.parse("五123各1", odds)).hasSize(30)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("五位二定");
                    assertThat(item.selection()).matches("[0-9]XXX[123]");
                });
        assertThat(service.parse("五123跑45各1", odds)).hasSize(24);
    }

    @Test
    void rejectsQuickTranslationAmbiguityAndInvalidAmounts() {
        assertThatThrownBy(() -> service.parse("1234=1-2", odds)).hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("12345各1", odds)).hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("12XXXX各1", odds)).hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("千123百123十123二字定各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("12345二字定取千12除千34各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("千123二字定,百123二字定各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("千123二字定 百123二字定各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("1234=1\n2345\n=2", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("12三字定各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("二定49各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("1234=0.001", odds)).hasMessageContaining("无法识别");
    }

    @Test
    void rejectsAmbiguousLegacyStructureInsteadOfFallingBackToPositionParsing() {
        assertThatThrownBy(() -> service.parse("配12配34错误四定各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("千12百34四定配56各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("123倒错误四定各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("配12配34四定错误各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("123倒四定错误各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("123走456三定错误各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse(
                "除千14709百2587百3690三定取千百合1234567809千百十合183456790"
                        + "两数合23456含23456取值3值22各0.1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse(
                "千62457890百234567890十123456790个12567890四定两数合025"
                        + "除两双重三重取除三兄弟各0.3", odds))
                .hasMessageContaining("无法识别");
    }

    @Test
    void supportsFullReversePairedPoolsWithDelayedFixedMode() {
        String command = "8122334455667789900全倒配14769配25803配12345678配12465780"
                + "千百个合123456780除千百合56789百十合56789千十合56789十个合56789"
                + "四定两数合13579三数合56789取值7值29含0123456除对数10各0.1";
        String canonical = "8122334455667789900倒配14769配25803配12345678配12465780四定"
                + "千百个合123456780除千百合56789百十合56789千十合56789十个合56789"
                + "两数合13579三数合56789取值7值29含0123456除对数10各0.1";

        assertThat(service.parse(command, odds)).hasSize(4_859)
                .containsExactlyElementsOf(service.parse(canonical, odds))
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                });
    }

    @Test
    void supportsFullReverseSinglePairedPoolWithDelayedFixedMode() {
        String command = "8122334455667789900全倒配14769千百个合123456780除千百合56789"
                + "百十合56789千十合56789十个合56789四定两数合13579三数合56789"
                + "取值7值29含0123456除对数10各0.1";
        String canonical = "8122334455667789900倒配14769四定千百个合123456780除千百合56789"
                + "百十合56789千十合56789十个合56789两数合13579三数合56789"
                + "取值7值29含0123456除对数10各0.1";

        assertThat(service.parse(command, odds)).hasSize(5_345)
                .containsExactlyElementsOf(service.parse(canonical, odds))
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                });
    }

    @Test
    void supportsImplicitReverseFourFixedModeBeforeCompoundFilters() {
        String command = "8122334455667789900全倒千百个合123456780除千百合56789"
                + "百十合56789千十合56789十个合56789四定两数合13579三数合56789"
                + "取值7值29含0123456除对数10各0.1";

        assertThat(service.parse(command, odds)).hasSize(5_751)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                });
    }

    @Test
    void parsesBasicConfiguredAndPositionBets() {
        assertThat(service.parse("大100 单50", odds)).hasSize(2);
        assertThat(service.parse("大单各100", odds)).hasSize(2);
        assertThat(service.parse("123/10", odds).get(0))
                .extracting(LotteryBettingService.ParsedBet::play, LotteryBettingService.ParsedBet::selection)
                .containsExactly("三字现", "123");
        assertThat(service.parse("123定/10", odds).get(0))
                .extracting(LotteryBettingService.ParsedBet::play, LotteryBettingService.ParsedBet::selection)
                .containsExactly("三定位", "123");
        assertThat(service.parse("千12百34二定各10", odds)).hasSize(4);
        assertThat(service.parse("12配34配二定各10", odds)).hasSize(48);
    }

    @Test
    void treatsLeadingDecimalAmountsAsZeroPointAmounts() {
        assertThat(service.parse("大.2", odds)).singleElement()
                .satisfies(item -> assertThat(item.amount()).isEqualByComparingTo("0.2"));
        assertThat(service.parse("123/.2", odds)).singleElement()
                .satisfies(item -> assertThat(item.amount()).isEqualByComparingTo("0.2"));
        assertThat(service.parse("0759三定各.2", odds))
                .hasSize(96)
                .allSatisfy(item -> assertThat(item.amount()).isEqualByComparingTo("0.2"));
        assertThat(service.parse("24567861倒三定/.2", odds))
                .allSatisfy(item -> assertThat(item.amount()).isEqualByComparingTo("0.2"));
    }

    @Test
    void parsesSeparatedNumericSlashBetsAsIndividualCommands() {
        for (String content : List.of("123/1\n456/1\n564/1", "123/1;456/1;564/1;")) {
            List<LotteryBettingService.ParsedCommand> commands = service.parseCommands(content, odds);
            assertThat(commands).extracting(LotteryBettingService.ParsedCommand::content)
                    .containsExactly("123/1", "456/1", "564/1");
            assertThat(commands).allSatisfy(command -> {
                assertThat(command.items()).hasSize(1);
                assertThat(command.items().get(0).play()).isEqualTo("三字现");
                assertThat(command.items().get(0).amount()).isEqualByComparingTo("1");
            });
            assertThat(service.parse(content, odds))
                    .extracting(LotteryBettingService.ParsedBet::selection)
                    .containsExactly("123", "456", "564");
        }
        assertThat(service.parse("123/1;123/1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("123", "123");
    }

    @Test
    void fourPositionSizePatternIsOneFixedCommandWithCartesianDigits() {
        List<LotteryBettingService.ParsedBet> bets = service.parse("大大小小各1", odds);

        assertThat(bets).hasSize(625)
                .allSatisfy(bet -> {
                    assertThat(bet.play()).isEqualTo("四定位");
                    assertThat(bet.amount()).isEqualByComparingTo("1");
                });
        assertThat(bets).extracting(LotteryBettingService.ParsedBet::selection)
                .contains("5500", "9944")
                .doesNotContain("4499", "5555");
        assertThat(bets).containsExactlyElementsOf(service.parse(
                "千56789百56789十01234个01234各1", odds));
        assertThat(service.parse("大小各1", odds)).hasSize(2);
    }

    @Test
    void fourPositionMixedSizeAndParityPatternsUseFiveDigitsPerPosition() {
        List<LotteryBettingService.ParsedBet> mixed = service.parse("大双小单各1", odds);
        List<LotteryBettingService.ParsedBet> parity = service.parse("单单双双各1", odds);

        assertThat(mixed).hasSize(625).containsExactlyElementsOf(service.parse(
                "千56789百02468十01234个13579各1", odds));
        assertThat(parity).hasSize(625).containsExactlyElementsOf(service.parse(
                "千13579百13579十02468个02468各1", odds));
        assertThat(mixed).extracting(LotteryBettingService.ParsedBet::selection)
                .contains("5001", "9849")
                .doesNotContain("4999", "5501");
        assertThat(parity).extracting(LotteryBettingService.ParsedBet::selection)
                .contains("1100", "9988")
                .doesNotContain("0000", "1111");
        assertThat(service.parse("单双各1", odds)).hasSize(2);
    }

    @Test
    void rejectsOversizedStandaloneAttributeGroups() {
        assertThatThrownBy(() -> service.parse("大大小小小小各1", odds))
                .hasMessageContaining("无法识别");
    }

    @Test
    void rejectsIncompleteQuickTranslationFilters() {
        List<String> invalidCommands = List.of(
                "配98617配23569四定千百合123456789千百十个合123567890两数合127三数合3456"
                        + "含5739除四重除三重除双双除三兄弟除对数698各1",
                "配98617配23569四定千百合123456789千百十个合123567890两数合127三数合3456"
                        + "含268除四重除三重除双双除三兄弟除对数698各1",
                "除配0配0四定千百合123456789千百十个合123567890两数合127三数合3456"
                        + "除四重除三重除双双除四兄弟除对数698各1",
                "除配0配0四定千百合123456789千百十个合123567890两数合1三数合3456"
                        + "除四重除三重除双双除四兄弟除对数698各1",
                "四定千百合123456789千百十个合123567890两数合127三数合3456含573"
                        + "除四重除三重除双双取两兄弟除对数698各1",
                "四定1234567890千百十个合123567890数合24680三数合3456"
                        + "除四重除三除四兄弟各1");

        invalidCommands.forEach(command -> assertThatThrownBy(() -> service.parse(command, odds))
                .as(command)
                .hasMessageContaining("无法识别"));
    }

    @Test
    void parsesFourCharacterFixedGroupsWithSharedAmount() {
        List<LotteryBettingService.ParsedCommand> commands = service.parseCommands(
                "123*\n*123\n7*89\n**78各1；", odds);

        assertThat(commands).hasSize(1);
        assertThat(commands.get(0).items()).hasSize(4);
        assertThat(commands.get(0).items()).extracting(LotteryBettingService.ParsedBet::play)
                .containsExactly("三定位", "三定位", "三定位", "二定位");
        assertThat(commands.get(0).items()).extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("123X", "X123", "7X89", "XX78");
        assertThat(commands.get(0).items()).allSatisfy(bet ->
                assertThat(bet.amount()).isEqualByComparingTo("1"));
    }

    @Test
    void parsesPunctuationSeparatedFixedGroupsIncludingFourDigits() {
        assertThat(service.parse("123*.*123/7*89、**78，1234@5678各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("123X", "X123", "7X89", "XX78", "1234", "5678");
        assertThat(service.parse("1234/5678各1", odds))
                .extracting(LotteryBettingService.ParsedBet::play)
                .containsExactly("四定位", "四定位");
        assertThat(service.parse("1234各1", odds)).extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("1234");
    }

    @Test
    void parsesFixedGroupsWithSeparateAmountsAndPreservesDuplicates() {
        assertThat(service.parseCommands("7*89各1\n*123各1", odds)).hasSize(2);
        assertThat(service.parse("123*各1/123*各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("123X", "123X");
        assertThat(service.parse("1234各1@5678各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("1234", "5678");
        assertThat(service.parse("***7各1", odds)).extracting(LotteryBettingService.ParsedBet::play)
                .containsExactly("一定位");
        assertThatThrownBy(() -> service.parse("****各1", odds)).hasMessageContaining("无法识别");
    }

    @Test
    void parsesFullFourPositionCartesianCommand() {
        List<LotteryBettingService.ParsedBet> bets = service.parse(
                "千0123456789百0123456789十0123456789尾0123456789各0.1", odds);

        assertThat(bets).hasSize(10_000)
                .allSatisfy(bet -> {
                    assertThat(bet.play()).isEqualTo("四定位");
                    assertThat(bet.amount()).isEqualByComparingTo("0.1");
                });
        assertThat(bets.stream().map(LotteryBettingService.ParsedBet::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("1000");
    }

    @Test
    void parsesDocumentBareNumbersBeforeLegacySingleDigitShorthand() {
        assertThat(service.parse("5874各2", odds))
                .containsExactlyElementsOf(service.parse("千5百8十7个4各2", odds));
        assertThat(service.parse("8888各1", odds))
                .containsExactlyElementsOf(service.parse("千8百8十8个8各1", odds));

        assertThat(service.parse("1各1", odds).get(0))
                .extracting(LotteryBettingService.ParsedBet::play, LotteryBettingService.ParsedBet::selection,
                        LotteryBettingService.ParsedBet::amount, LotteryBettingService.ParsedBet::odds)
                .containsExactly("一定位", "XXX1", new BigDecimal("1"), new BigDecimal("9"));
        assertThat(service.parse("12各1", odds).get(0))
                .extracting(LotteryBettingService.ParsedBet::play, LotteryBettingService.ParsedBet::selection)
                .containsExactly("二字现", "12");
        assertThat(service.parse("123各1", odds).get(0))
                .extracting(LotteryBettingService.ParsedBet::play, LotteryBettingService.ParsedBet::selection)
                .containsExactly("三字现", "123");
        assertThat(service.parse("5874各2", odds).get(0))
                .extracting(LotteryBettingService.ParsedBet::play, LotteryBettingService.ParsedBet::selection,
                        LotteryBettingService.ParsedBet::amount, LotteryBettingService.ParsedBet::odds)
                .containsExactly("四定位", "5874", new BigDecimal("2"), new BigDecimal("9600"));
        assertThat(service.parse("8888各1", odds).get(0))
                .extracting(LotteryBettingService.ParsedBet::play, LotteryBettingService.ParsedBet::selection,
                        LotteryBettingService.ParsedBet::odds)
                .containsExactly("四定位", "8888", new BigDecimal("9600"));

        assertThat(service.isWinning(service.parse("1各1", odds).get(0), service.deriveDraw("00010"))).isTrue();
        assertThat(service.isWinning(service.parse("1各1", odds).get(0), service.deriveDraw("10000"))).isFalse();
        assertThat(service.isWinning(service.parse("12各1", odds).get(0), service.deriveDraw("00120"))).isTrue();
        assertThat(service.isWinning(service.parse("123各1", odds).get(0), service.deriveDraw("01230"))).isTrue();
        assertThat(service.isWinning(service.parse("8888各1", odds).get(0), service.deriveDraw("88880"))).isTrue();
        assertThat(service.isWinning(service.parse("8888各1", odds).get(0), service.deriveDraw("88808"))).isFalse();
    }

    @Test
    void parsesReverseFixedAliasWithModeBeforeReverse() {
        assertThat(service.parse("257全倒二定各10", odds))
                .hasSize(36)
                .containsExactlyElementsOf(service.parse("257倒二定各10", odds));
        assertThat(service.parse("253二定倒各5", odds))
                .containsExactlyElementsOf(service.parse("253倒二定各5", odds));
        assertThat(service.parse("123三定倒各1", odds))
                .containsExactlyElementsOf(service.parse("123倒三定各1", odds));

        List<LotteryBettingService.ParsedBet> alias = service.parse("223344455667788四定倒各1", odds);
        List<LotteryBettingService.ParsedBet> canonical = service.parse("223344455667788倒四定各1", odds);
        assertThat(alias).hasSize(2_250).containsExactlyElementsOf(canonical)
                .allSatisfy(bet -> {
                    assertThat(bet.play()).isEqualTo("四定位");
                    assertThat(bet.amount()).isEqualByComparingTo("1");
                    assertThat(bet.odds()).isEqualByComparingTo("9600");
                });
        assertThat(alias.stream().map(LotteryBettingService.ParsedBet::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("2250");
    }

    @Test
    void parsesReverseFixedAliasWithModeBeforePool() {
        assertThat(service.parse("二定全倒1579各1", odds))
                .containsExactlyElementsOf(service.parse("1579全倒二定各1", odds));
        assertThat(service.parse("三定全倒1579各1", odds))
                .containsExactlyElementsOf(service.parse("1579全倒三定各1", odds));
        assertThat(service.parse("四定全倒1579各1", odds))
                .hasSize(24)
                .containsExactlyElementsOf(service.parse("1579全倒四定各1", odds));
        assertThat(service.parse("四定倒1579各1", odds))
                .containsExactlyElementsOf(service.parse("1579倒四定各1", odds));
        assertThat(service.parse("四定全倒1123各1", odds))
                .hasSize(12)
                .containsExactlyElementsOf(service.parse("1123全倒四定各1", odds));
        assertThat(service.parseCommands("四定全倒1579各1", odds).get(0).content())
                .isEqualTo("四定全倒1579各1");
    }

    @Test
    void parsesImplicitFullReverseAsFourPositionMultiset() {
        String command = "1133557799全倒各1";
        List<LotteryBettingService.ParsedBet> bets = service.parse(command, odds);

        assertThat(bets).hasSize(540)
                .containsExactlyElementsOf(service.parse("1133557799倒四定各1", odds))
                .allSatisfy(bet -> {
                    assertThat(bet.play()).isEqualTo("四定位");
                    assertThat(bet.amount()).isEqualByComparingTo("1");
                    assertThat(bet.odds()).isEqualByComparingTo("9600");
                });
        assertThat(service.parseCommands(command, odds).get(0).content()).isEqualTo(command);
        LotteryBettingService.ParsedBet exactFour = bets.stream()
                .filter(bet -> "1133".equals(bet.selection())).findFirst().orElseThrow();
        assertThat(service.isWinning(exactFour, service.deriveDraw("11330"))).isTrue();
        assertThat(service.isWinning(exactFour, service.deriveDraw("11303"))).isFalse();
        assertThat(service.parse("1111全倒各1", odds)).hasSize(1);
        assertThat(service.parse("1234全倒各1", odds)).hasSize(24);
    }

    @Test
    void parsesReverseFixedAmountSlashAliasWithoutChangingBasicSlashSyntax() {
        Map<String, Integer> expectedSizes = Map.of(
                "一", 28,
                "二", 258,
                "三", 912,
                "四", 1_020);
        expectedSizes.forEach((count, expectedSize) -> {
            List<LotteryBettingService.ParsedBet> slash = service.parse("24567861倒" + count + "定/1", odds);
            List<LotteryBettingService.ParsedBet> canonical = service.parse("24567861倒" + count + "定各1", odds);

            assertThat(slash).hasSize(expectedSize).containsExactlyElementsOf(canonical)
                    .allSatisfy(bet -> {
                        assertThat(bet.play()).isEqualTo(count + "定位");
                        assertThat(bet.amount()).isEqualByComparingTo("1");
                    });
        });
        assertThat(service.parse("24567861三定倒/0.5", odds))
                .containsExactlyElementsOf(service.parse("24567861倒三定各0.5", odds));
        assertThat(service.parse("24567861倒三定/1\n24567861倒三定/1", odds)).hasSize(1_824);
        assertThat(service.splitCommandsForDisplay("24567861倒三定/1\n24567861倒三定/1"))
                .containsExactly("24567861倒三定/1", "24567861倒三定/1");

        assertThat(service.parse("123/10", odds).get(0).play()).isEqualTo("三字现");
        assertThat(service.parse("123定/10", odds).get(0).play()).isEqualTo("三定位");
    }

    @Test
    void parsesHistoricalFixedPoolAndReverseAliases() {
        assertThat(service.parse("0759三定各0.1", odds)).hasSize(96);
        assertThat(service.parse("56790三定各0.2", odds)).hasSize(240);
        assertThat(service.parse("5679倒两定各1", odds)).hasSize(72);
        assertThat(service.parse("6651倒各1", odds)).hasSize(12);
    }

    @Test
    void requiresAnExplicitRotationForInventoriesLongerThanTenDigits() {
        assertThatThrownBy(() -> service.parse("1256987625697倒各0.3", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("11223344556677889900倒各0.1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("01234567890倒各1", odds))
                .hasMessageContaining("无法识别");
        assertThat(service.parse("0123456789倒各1", odds)).hasSize(5_040);
        assertThat(service.parse("22334400倒各1", odds)).hasSize(204);
        assertThat(service.parse("11223344556677889900倒四定各0.1", odds)).hasSize(9_630);
    }

    @Test
    void walkFixedUsesThePoolAfterWalkLikeTheReferenceSite() {
        List<LotteryBettingService.ParsedBet> walked = service.parse("12345走56789三定各1", odds);
        assertThat(walked).hasSize(240)
                .containsExactlyInAnyOrderElementsOf(service.parse("56789三定各1", odds));
        assertThat(walked).extracting(LotteryBettingService.ParsedBet::selection)
                .contains("567X", "X987")
                .allSatisfy(selection -> assertThat(selection).matches("[56789X]{4}"));
        assertThat(service.parse("98走123三定各1", odds)).hasSize(24)
                .containsExactlyInAnyOrderElementsOf(service.parse("123三定各1", odds));
        assertThat(service.parse("98走112三定各1", odds)).hasSize(12)
                .containsExactlyInAnyOrderElementsOf(service.parse("112三定各1", odds));
    }

    @Test
    void rejectsUnpositionedWalkWithACopiedDigitPool() {
        String invalid = "56走34783478三定各30";
        String valid = "56走3478三定各30";
        assertThatThrownBy(() -> service.parse(invalid, odds))
                .isInstanceOf(ServiceException.class).hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("56移123123四定各1", odds))
                .isInstanceOf(ServiceException.class).hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.previewQuickPickInput("56走34783478三定"))
                .isInstanceOf(ServiceException.class).hasMessageContaining("无法识别");
        var mixed = service.parseRoomCommands(invalid + "," + valid, odds, bet -> true);
        assertThat(mixed.rejected()).extracting(LotteryBettingService.RejectedCommand::content)
                .containsExactly(invalid);
        assertThat(mixed.accepted()).singleElement()
                .satisfies(command -> {
                    assertThat(command.content()).isEqualTo(valid);
                    assertThat(command.items()).hasSize(96);
                });
    }

    @Test
    void positionedWalkUsesRemainingPoolWithoutReplacement() {
        List<LotteryBettingService.ParsedBet> tail = service.parse("0413尾移9587三定各1", odds);
        assertThat(tail).hasSize(144)
                .allSatisfy(bet -> {
                    assertThat(bet.play()).isEqualTo("三定位");
                    assertThat(bet.amount()).isEqualByComparingTo("1");
                });
        assertThat(tail).extracting(LotteryBettingService.ParsedBet::selection)
                .contains("95X0", "X874")
                .doesNotContain("99X0", "11X0");
        assertThat(service.parse("0413尾取9587三定各1", odds))
                .containsExactlyInAnyOrderElementsOf(tail);

        List<LotteryBettingService.ParsedBet> tens = service.parse("01234十走5678三定各1", odds);
        assertThat(tens).hasSize(180)
                .allSatisfy(bet -> assertThat(bet.play()).isEqualTo("三定位"));
        assertThat(tens).extracting(LotteryBettingService.ParsedBet::selection)
                .contains("560X", "7X48")
                .doesNotContain("550X", "000X");

        assertThat(service.parse("十01234移5678三定各1", odds)).hasSize(180);
        assertThat(service.parse("12十走112三定各1", odds)).hasSize(18);
        assertThat(service.parse("12十走3456二定各1", odds)).hasSize(24);
        assertThat(service.parse("12十走3456四定各1", odds)).hasSize(48);
    }

    @Test
    void malformedPositionedWalkIsRejectedInsteadOfExpandingUnrestrictedDigits() {
        assertThatThrownBy(() -> service.parse("01234十走三定各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("01234十移56走78三定各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("01234十走5三定各1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("123走456三定走789各1", odds))
                .hasMessageContaining("无法识别");
    }

    @Test
    void splitsCombinedCommandsAndPreservesDuplicateCommands() {
        assertThat(service.parse("5679各1.1 9765各1", odds)).hasSize(2);
        assertThat(service.parse("0759三定各1\n0759三定各1", odds)).hasSize(192);
        assertThat(service.parse("千01234百01234十01234尾01234各1\n千01234百01234十01234尾01234各1", odds))
                .hasSize(1_250);
        assertThat(service.splitCommandsForDisplay("0759三定各1\n0759三定各1"))
                .containsExactly("0759三定各1", "0759三定各1");
        assertThat(service.parse("0759三定各1,0759三定各1", odds)).hasSize(192);
        assertThat(service.splitCommandsForDisplay("0759三定各1,0759三定各1"))
                .containsExactly("0759三定各1", "0759三定各1");
    }

    @Test
    void matchesHistoricalFourPositionFilterCounts() {
        assertThat(List.of(
                service.parse("除个4四定取千百十个合023697458百十个合623957104两数合0268除对数49除单单大双除四兄弟除四重除两双重各1", odds).size(),
                service.parse("除个7四定取千百合473018652百个合237460518三数合01258除对数38各0.5", odds).size(),
                service.parse("配01234配56789四定除千百十个合4三数合54321除单双双双取两兄弟各1.6", odds).size(),
                service.parse("四定千123457906百123567890十123457890取千百十个合123456789取千百个合012345689除三重除四重除四兄弟除对数371各0.8", odds).size(),
                service.parse("千百十尾23457890除大大大大除小小小小除单单单单除双双双双除千百十个合16各0.1", odds).size()))
                .containsExactly(5_823, 6_105, 4_876, 5_409, 2_590);
    }

    @Test
    void appliesSinglePositionSumAndBareOppositePairFilters() {
        String command = "四定取千百个合079654123千百十个合078965421"
                + "千十个合078965421个合079654123两数合246含0378取对数各0.1";
        List<LotteryBettingService.ParsedBet> bets = service.parse(command, odds);

        assertThat(bets).hasSize(2_465)
                .allSatisfy(bet -> {
                    assertThat(bet.play()).isEqualTo("四定位");
                    assertThat(bet.amount()).isEqualByComparingTo("0.1");
                    assertThat(bet.selection().charAt(3)).isNotEqualTo('8');
                    assertThat(hasOppositePair(bet.selection())).isTrue();
                });
        assertThat(service.parse("四定取个合079654123各1", odds)).hasSize(9_000);
        assertThat(service.parse("取个合079654123各1", odds)).hasSize(9);
        assertThat(service.parse("四定取对数各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .contains("0005").doesNotContain("0000", "0123");
        assertThat(service.parse("四定除对数各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .contains("0000", "0123").doesNotContain("0005");
    }

    private boolean hasOppositePair(String value) {
        for (int first = 0; first < value.length(); first++) {
            for (int second = first + 1; second < value.length(); second++) {
                if (value.charAt(first) != 'X' && value.charAt(second) != 'X'
                        && Math.abs(value.charAt(first) - value.charAt(second)) == 5) return true;
            }
        }
        return false;
    }

    @Test
    void excludesFourSmallNumbersInCompoundPositionCommand() {
        String command = "千523167890百128456790十163245890个124567390"
                + "千百十合241567890取千百十个合234567890两数合2846三数合124560"
                + "含234789除四小除对数18除值21值21除单单单双除大大小单除三兄弟各1.1";
        List<LotteryBettingService.ParsedBet> bets = service.parse(command, odds);

        assertThat(bets).hasSize(2_856);
        assertThat(service.parse("四定取四小各1", odds)).hasSize(625);
        assertThat(service.parse("四定除四小各1", odds)).hasSize(9_375);
        assertThat(service.parse("四定取四大各1", odds)).hasSize(625);
    }

    @Test
    void fivePositionTwoUpperPrizeDoesNotCountTheConstrainedFifthDigit() {
        List<LotteryBettingService.ParsedBet> bets = service.parse("五369五位二定上奖3569各15", odds);

        assertThat(bets).hasSize(12);
        assertThat(bets).allSatisfy(bet -> {
            assertThat(bet.play()).isEqualTo("五位二定");
            assertThat(bet.selection()).hasSize(5);
            assertThat("369").contains(String.valueOf(bet.selection().charAt(4)));
            assertThat("3569").contains(String.valueOf(bet.selection().replace("X", "").charAt(0)));
        });
    }

    @Test
    void doesNotTurnVisualFiltersIntoStandaloneBigSmallBets() {
        List<LotteryBettingService.ParsedBet> bets = service.parse(
                "112233445566778009倒四定配023578配234578千百合123456789两数合0248三数合234567含23456"
                        + "除大大小双除单单单大除三重除值19值19除四兄弟除大大大小除小小小大各0.3", odds);

        assertThat(bets).isNotEmpty().allSatisfy(bet -> {
            assertThat(bet.play()).isEqualTo("四定位");
            assertThat(bet.selection()).matches("[0-9X]{4}");
        });
    }

    @Test
    void matchesHistoricalInheritedFilterActionCounts() {
        assertThat(service.parse(
                "千9375百234571908十123457896取两数合1357三数合13579248除三兄弟三重各1", odds)).hasSize(139);
        assertThat(service.parse(
                "千9375百234571908十123457896取两数合2468三数合13579248除三兄弟三重各1", odds)).hasSize(206);
        assertThat(service.parse(
                "千234567980百234507896尾3957除三兄弟三重取两数合2468三数合13579248各1", odds)).hasSize(200);
    }

    @Test
    void parsesHistoricalConflictingFilterChainWithoutHardCodingItsReply() {
        // 该条存档回执与同一文件中其它已验证样本的筛选定义冲突，只锁定兼容解析能力。
        assertThat(service.parse(
                "千百十个1357902468除千百十个合7除千百合0除十个合7两数合0268除对数27除三重除两双重除三兄弟各0.6", odds)).isNotEmpty();
    }

    @Test
    void matchesHistoricalCombinedPairedCommandCount() {
        String suffix = "配四定取千123456789两数合0248含23568除四兄弟除对数27除值36值36各0.1";
        String content = List.of("035", "203", "028", "258", "235", "269", "429",
                        "640", "670", "709", "358", "047", "368", "568")
                .stream().map(right -> "13680配" + right + suffix)
                .collect(java.util.stream.Collectors.joining("\n"));

        assertThat(service.splitCommandsForDisplay(content)).hasSize(14);
        assertThat(service.parse(content, odds)).hasSize(69_141);
        assertThat(service.parseCommands(content, odds))
                .hasSize(14)
                .allSatisfy(command -> assertThat(command.content()).startsWith("13680配"));
        assertThat(service.parseCommands(content, odds).stream().mapToInt(command -> command.items().size()).sum())
                .isEqualTo(69_141);
    }

    @Test
    void infersPairedFourFixedModeFromFourPositionSumInCopiedBatch() {
        String pools = "配13570配24689";
        String exclusions = "除四兄弟除大大大小除单单单双两数合2460";
        List<String> filters = List.of(
                "千百十个合1234578690千百十合124567803" + exclusions + "三数合06248除对数49各0.1",
                "千百十个合123457869千百十合1245678039" + exclusions + "三数合06789除对数79各0.1",
                "千百十个合123457869千百十合1245678039" + exclusions + "三数合06789除对数49各0.1");
        List<String> commands = filters.stream().map(filter -> pools + filter).toList();
        List<String> explicitCommands = filters.stream().map(filter -> pools + "四定" + filter).toList();
        List<LotteryBettingService.ParsedBet> expected = service.parse(String.join("\n", explicitCommands), odds);
        String copied = String.join("\\\n", commands);

        assertThat(service.splitCommandsForDisplay(copied)).containsExactlyElementsOf(commands);
        assertThat(service.parseCommands(copied, odds))
                .extracting(command -> command.items().size()).containsExactly(5_766, 5_578, 5_582);
        assertThat(service.parse(copied, odds)).containsExactlyElementsOf(expected);
        assertThat(service.previewQuickPickInput(copied).items())
                .containsExactlyElementsOf(service.previewQuickPickInput(String.join("\n", explicitCommands)).items());
        assertThatThrownBy(() -> service.parse(pools + "千百十合1234各0.1", odds))
                .hasMessageContaining("无法识别");
    }

    @Test
    void matchesRemainingHistoricalCorpusCounts() {
        assertThat(service.parse(
                "089613三定各0.3\n7890三定各0.3\n8902三定各0.3\n0136三定各0.3\n1234三定各0.3\n0123三定各0.3", odds)).hasSize(960);
        assertThat(service.parse("1133445599778800倒四定各1.3", odds)).hasSize(3_864);
        assertThat(service.parse(
                "123456780头123467890百234567890十。两数合234567除三重除三兄弟各7", odds)).hasSize(650);
        assertThat(service.parse(
                "123456780头123467890百234567890十012346789个。两数合012345除三重各0.5", odds)).hasSize(6_264);
        assertThat(service.parse("12364790头12307698尾除双重各65", odds)).hasSize(57);
        assertThat(service.parse(
                "6516各8.8 6156各8.8\n6651倒各0.6\n5561倒各0.6\n1156倒各0.6", odds)).hasSize(38);
        assertThat(service.parse(
                "千234567980百234507896尾3957除三兄弟三重取两数合1357三数合13579248各0.9", odds)).hasSize(166);
        assertThat(service.parse("千364578百154378个024568各23", odds)).hasSize(216);
    }

    @Test
    void matchesOriginalReferenceFilters() {
        assertThat(service.parse("二现含12各3", odds)).hasSize(19);
        assertThat(service.parse("三现取三兄弟各1", odds)).hasSize(10);
        assertThat(service.parse("四现取双双重各2", odds)).hasSize(55);
        assertThat(service.parse("四定取千百合5十个合6各1", odds)).hasSize(100);
        assertThat(service.parse("千1二定上奖12各1", odds)).extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("11XX", "12XX", "1X1X", "1X2X", "1XX1", "1XX2");
        assertThat(service.parse("三现全倒112各1", odds)).hasSize(1);
        assertThat(service.parse("五位二定千12五34各1", odds)).hasSize(4);
        assertThat(service.parse("千12五34五位二定各1", odds)).hasSize(4);
        assertThat(service.parse("千12五位二定五34各1", odds)).hasSize(20);
        assertThat(service.parse("除12配34配二定各1", odds)).hasSize(552);
    }

    @Test
    void upperPrizeMatchesAnyUnspecifiedPositionLikeTheReferenceSite() {
        List<LotteryBettingService.ParsedBet> prefixed = service.parse("1上奖四定各1", odds);
        List<LotteryBettingService.ParsedBet> suffixed = service.parse("四定上奖1各1", odds);

        assertThat(prefixed).hasSize(3439);
        assertThat(suffixed).hasSize(3439);
        assertThat(prefixed).extracting(LotteryBettingService.ParsedBet::selection)
                .contains("1111", "7419").doesNotContain("0000", "9876");
        assertThat(prefixed).extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactlyElementsOf(suffixed.stream().map(LotteryBettingService.ParsedBet::selection).toList());
    }

    @Test
    void upperPrizeUsesReferenceRoomMultisetInventory() {
        assertThat(service.parse("四定上奖789各1", odds)).hasSize(204);
        assertThat(service.parse("四定上奖2579各1", odds)).hasSize(24);
        assertThat(service.parse("四定上奖02468各1", odds)).hasSize(120);
        assertThat(service.parse("四定上奖8888各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection).containsExactly("8888");
        assertThat(service.parse("千7四定上奖13579各1", odds)).hasSize(60);
        assertThat(service.parse("个0468三定上奖13579各1", odds)).hasSize(240);
        assertThat(service.parse("千0三定上奖55各1", odds)).hasSize(3);
    }

    @Test
    void supportsReferenceRoomUpperPrizeAliasesAndRequestedGroups() {
        assertThat(service.parse("000上奖四字定除两兄弟各1", odds)).hasSize(29);
        assertThat(service.parse("四定01上奖各1", odds)).hasSize(974);
        assertThat(service.parse("1上奖各1", odds)).hasSize(40)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("二定位");
                    assertThat(item.odds()).isEqualByComparingTo("96");
                })
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactlyInAnyOrder(
                        "10XX", "11XX", "12XX", "13XX", "14XX", "15XX", "16XX", "17XX", "18XX", "19XX",
                        "X10X", "X11X", "X12X", "X13X", "X14X", "X15X", "X16X", "X17X", "X18X", "X19X",
                        "XX10", "XX11", "XX12", "XX13", "XX14", "XX15", "XX16", "XX17", "XX18", "XX19",
                        "0XX1", "1XX1", "2XX1", "3XX1", "4XX1", "5XX1", "6XX1", "7XX1", "8XX1", "9XX1");
        List<LotteryBettingService.ParsedBet> singleDigitUpper = service.parse("3上奖各1", odds);
        assertThat(singleDigitUpper).hasSize(40);
        assertThat(service.parse("3上奖二定各1", odds))
                .containsExactlyInAnyOrderElementsOf(singleDigitUpper);
        assertThat(service.parse("3上奖两定各1", odds))
                .containsExactlyInAnyOrderElementsOf(singleDigitUpper);
        assertThat(service.parse("12上奖二定各1", odds)).hasSize(12);
        assertThat(service.parse("8上奖114组各1", odds)).hasSize(114)
                .allSatisfy(item -> assertThat(item.play()).isEqualTo("四定位"));
        assertThat(service.parse("两定上奖7全倒1579各1", odds)).hasSize(36);
        assertThat(service.parse("两定上奖5全倒35179各1", odds)).hasSize(48);
    }

    @Test
    void supportsMultilineUpperPrizePoolsWithSharedFourFixedSuffix() {
        String command = "554\n551上奖四定各1";
        List<LotteryBettingService.ParsedBet> expected = new java.util.ArrayList<>(
                service.parse("554上奖四定各1", odds));
        expected.addAll(service.parse("551上奖四定各1", odds));

        List<LotteryBettingService.ParsedCommand> parsed = service.parseCommands(command, odds);
        assertThat(parsed).extracting(LotteryBettingService.ParsedCommand::content)
                .containsExactly("554上奖四定各1", "551上奖四定各1");
        assertThat(parsed).flatExtracting(LotteryBettingService.ParsedCommand::items)
                .hasSize(212).containsExactlyElementsOf(expected);
        assertThat(service.splitCommandsForDisplay(command))
                .containsExactly("554上奖四定各1", "551上奖四定各1");

        assertThat(service.parse("221\n226\n225上奖四定各0.5", odds)).hasSize(318);
        assertThat(service.splitCommandsForDisplay("221\n226\n225上奖四定各0.5"))
                .containsExactly("221上奖四定各0.5", "226上奖四定各0.5", "225上奖四定各0.5");
    }

    @Test
    void supportsMultilinePoolsWithSharedReverseSuffix() {
        String command = "7799\n7999\n7779倒各0.1";
        List<LotteryBettingService.ParsedBet> expected = new java.util.ArrayList<>(
                service.parse("7799倒各0.1", odds));
        expected.addAll(service.parse("7999倒各0.1", odds));
        expected.addAll(service.parse("7779倒各0.1", odds));

        List<LotteryBettingService.ParsedCommand> parsed = service.parseCommands(command, odds);
        assertThat(parsed).extracting(LotteryBettingService.ParsedCommand::content)
                .containsExactly("7799倒各0.1", "7999倒各0.1", "7779倒各0.1");
        assertThat(parsed).flatExtracting(LotteryBettingService.ParsedCommand::items)
                .hasSize(14).containsExactlyElementsOf(expected);
        assertThat(service.splitCommandsForDisplay(command))
                .containsExactly("7799倒各0.1", "7999倒各0.1", "7779倒各0.1");
    }

    @Test
    void multilineDigitPoolsInheritTheExplicitReverseModeAndAmount() {
        String content = "1224\n1124\n2144倒四定各3";
        var commands = service.parseRoomCommands(content, odds, bet -> true);
        assertThat(commands.rejected()).isEmpty();
        assertThat(commands.accepted()).extracting(LotteryBettingService.ParsedCommand::content)
                .containsExactly("1224倒四定各3", "1124倒四定各3", "2144倒四定各3");
        assertThat(commands.accepted()).allSatisfy(command -> assertThat(command.items()).hasSize(12)
                .allSatisfy(bet -> {
                    assertThat(bet.play()).isEqualTo("四定位");
                    assertThat(bet.amount()).isEqualByComparingTo("3");
                }));
        var preview = service.previewQuickPickInput(content);
        assertThat(preview.items()).hasSize(36);
        assertThat(preview.items().stream().map(LotteryBettingService.QuickPickSelection::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("108");
        assertThat(service.parseCommands("1234各2\n" + content, odds))
                .extracting(LotteryBettingService.ParsedCommand::content)
                .containsExactly("1234各2", "1224倒四定各3", "1124倒四定各3", "2144倒四定各3");
        assertThat(service.parse("123\n456三定倒各2", odds)).hasSize(48);
    }

    @Test
    void multilineDigitPoolsAlsoInheritNumericReverseModes() {
        String content = "1167\n1667\n1677倒4定各3";
        var commands = service.parseRoomCommands(content, odds, bet -> true);
        assertThat(commands.rejected()).isEmpty();
        assertThat(commands.accepted()).extracting(LotteryBettingService.ParsedCommand::content)
                .containsExactly("1167倒4定各3", "1667倒4定各3", "1677倒4定各3");
        assertThat(commands.accepted()).allSatisfy(command -> assertThat(command.items()).hasSize(12)
                .allSatisfy(bet -> assertThat(bet.amount()).isEqualByComparingTo("3")));

        assertThat(service.parse("123\n456倒3定各2", odds)).hasSize(48)
                .containsExactlyElementsOf(service.parse("123\n456倒三定各2", odds));
    }

    @Test
    void sharesTheFinalAmountAcrossExplicitReverseFixedCommands() {
        String three = "133652769倒三定";
        String four = "1365537690倒四定";
        assertThat(service.parse(three + "各1", odds)).hasSize(984);
        assertThat(service.parse(four + "各1", odds)).hasSize(1_398);

        for (String separator : List.of("\n", "，", " ", "")) {
            String content = three + separator + four + "各1";
            var commands = service.parseRoomCommands(content, odds, bet -> true);
            assertThat(commands.rejected()).isEmpty();
            assertThat(commands.accepted())
                    .extracting(LotteryBettingService.ParsedCommand::content)
                    .containsExactly(three + "各1", four + "各1");
            assertThat(service.parse(content, odds)).hasSize(2_382);
        }

        String grouped = three + "\n" + four + "各1";
        assertThat(service.previewQuickPickInput(grouped).items()).hasSize(2_382);
        assertThat(service.parseCommands("1234各2\n" + grouped, odds))
                .extracting(LotteryBettingService.ParsedCommand::content)
                .containsExactly("1234各2", three + "各1", four + "各1");
        var mixed = service.parseRoomCommands(grouped + "，格式错误", odds, bet -> true);
        assertThat(mixed.accepted()).flatExtracting(LotteryBettingService.ParsedCommand::items).hasSize(2_382);
        assertThat(mixed.rejected()).extracting(LotteryBettingService.RejectedCommand::content)
                .containsExactly("格式错误");
    }

    @Test
    void supportsReferenceRoomInheritedFiltersAndInventoryPairing() {
        assertThat(service.parse("千01245679百01245679除对数除两数合1各1", odds)).hasSize(48);
        assertThat(service.parse("千13456789十03456789除两数合12除两兄弟各1", odds)).hasSize(39);
        assertThat(service.parse("千12456789百23456789除两兄弟除两数合01各1", odds)).hasSize(39);
        assertThat(service.parse("123467890千123567890百四定取两兄弟两数合4860三数合123478"
                + "含234678除三重除两双重除对数38取值8值27除全大除大大单大各1", odds))
                .hasSize(4103);
        assertThat(service.parse("00112233445566778899倒配2345678配2345678四定两数合0468"
                + "三数合23456含56789各1", odds)).hasSize(8010);
    }

    @Test
    void supportsReferenceRoomModeFirstPairingWalkAliasesAndMixedBatches() {
        assertThat(service.parse("四定取配1配2各1", odds))
                .containsExactlyElementsOf(service.parse("取配1配2四定各1", odds));
        assertThat(service.parse("23456789头23456701尾除双各1", odds)).hasSize(58);
        assertThat(service.parse("23456789头23456701五除双各1", odds)).hasSize(58);
        assertThat(service.parse("2580个走912各1", odds)).hasSize(36);
        assertThat(service.parse("0124579千走01279各1", odds)).hasSize(105);
        assertThat(service.parse("23678头跑14738269三定各1", odds)).hasSize(840);
        assertThat(service.parse("56789头跑6798/1", odds)).hasSize(60);
        assertThat(service.parse("52++/1", odds)).hasSize(1);

        assertThat(service.splitCommandsForDisplay("358倒两定各20,348倒两定各20"))
                .containsExactly("358倒两定各20", "348倒两定各20");
        assertThat(service.parseCommands("358倒两定各20,348倒两定各20", odds))
                .extracting(item -> item.items().size()).containsExactly(36, 36);
        assertThat(service.parseCommands("2639各40,2633各40", odds))
                .extracting(item -> item.items().size()).containsExactly(1, 1);
    }

    @Test
    void supportsLegacyQuickPickCurrentPoolsAndComplexPool() {
        assertThat(service.parse("12配34二现各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("13", "14", "23", "24");
        assertThat(service.parse("除12配34二现各1", odds)).hasSize(51);
        assertThat(service.parse("二现复式12各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("11", "12", "22");
    }

    @Test
    void supportsLegacyQuickPickPositionPoolsAndFifthBallPairs() {
        assertThatThrownBy(() -> service.parse("千12百2十3个4二定各1", odds))
                .hasMessageContaining("无法识别");
        assertThat(service.parse("百12五34五位二定各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("X1XX3", "X1XX4", "X2XX3", "X2XX4");
        assertThat(service.parse("千1百2十3个4五5五位二定各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("1XXX5", "X2XX5", "XX3X5", "XXX45");
    }

    @Test
    void supportsLegacyQuickPickRotatedFixedPools() {
        assertThat(service.parse("配12配3二定各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly(
                        "13XX", "1X3X", "1XX3", "23XX", "2X3X", "2XX3",
                        "31XX", "32XX", "3X1X", "3X2X", "3XX1", "3XX2",
                        "X13X", "X1X3", "X23X", "X2X3", "X31X", "X32X",
                        "X3X1", "X3X2", "XX13", "XX23", "XX31", "XX32");
        assertThat(service.parse("除配12配3二定各1", odds)).hasSize(576);
        assertThat(service.parse("配1配2配3三定各1", odds)).hasSize(24);
        assertThat(service.parse("配1配2配3配4四定各1", odds)).hasSize(24);
    }

    @Test
    void rejectsTrailingCompositeFiltersAfterPairedTwoFixedPools() {
        String first = "配1357906配2467801二定两数合2460含1357890值9值27各0.1";
        String second = "配1245780配2356890二定两数合2460含0145879值10值27各0.1";

        assertThatThrownBy(() -> service.parse(first, odds)).hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse(second, odds)).hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parseCommands(first + "\n" + second, odds))
                .hasMessageContaining("无法识别");
        assertThat(service.parse("配12配3二定各1", odds)).hasSize(24);
    }

    @Test
    void playNameBeforeRotatedPoolsUsesTheSameDistinctPositionMatching() {
        String firstFilters = "两数合15三数合1234含1368除对数05除四兄弟各1";
        List<LotteryBettingService.ParsedBet> first = service.parse(
                "四定配258369配258369" + firstFilters, odds);
        List<LotteryBettingService.ParsedBet> firstReordered = service.parse(
                "配258369配258369四定" + firstFilters, odds);

        String secondFilters = "两数合468三数合7890含1368除对数49除小小小大除四兄弟各1";
        List<LotteryBettingService.ParsedBet> second = service.parse(
                "四定配1234567配1234567" + secondFilters, odds);
        List<LotteryBettingService.ParsedBet> secondReordered = service.parse(
                "配1234567配1234567四定" + secondFilters, odds);
        assertThat(List.of(first.size(), second.size())).containsExactly(3_830, 5_529);
        assertThat(first).containsExactlyElementsOf(firstReordered);
        assertThat(second).containsExactlyElementsOf(secondReordered);
    }

    @Test
    void supportsTakeRotatedPoolsAndValueRangeWithoutChangingExcludePools() {
        assertThat(service.parse("取配1配2二定各1", odds))
                .containsExactlyElementsOf(service.parse("配1配2二定各1", odds));
        assertThat(service.parse("取配1配1四定各1", odds)).hasSize(523);
        assertThat(service.parse("除配12配3二定各1", odds)).hasSize(576);
        assertThat(service.parse("四定值范围8-28各1", odds))
                .containsExactlyElementsOf(service.parse("四定取值8值28各1", odds));
        assertThat(service.parse("四定除值范围8-28各1", odds))
                .containsExactlyElementsOf(service.parse("四定除值8值28各1", odds));
    }

    @Test
    void treatsHyphenValueEndpointsAsRangeAndKeepsWinningSelection() {
        String prefix = "千0123456789百2345601789十123456789个012345679"
                + "除四重除三重除四兄弟除全双除两双重取二兄弟";
        List<LotteryBettingService.ParsedBet> bets = service.parse(prefix + "取值8-30各3", odds);

        assertThat(bets).hasSize(5_236)
                .containsExactlyElementsOf(service.parse(prefix + "取值范围8-30各3", odds));
        assertThat(bets).filteredOn(item -> item.selection().equals("3810"))
                .singleElement()
                .satisfies(item -> {
                    assertThat(item.amount()).isEqualByComparingTo("3");
                    assertThat(service.isWinning(item, service.deriveDraw("38109"))).isTrue();
                });
        assertThat(service.parse("四定除值8-30各1", odds))
                .containsExactlyElementsOf(service.parse("四定除值范围8-30各1", odds));
        assertThat(service.parse("四定取值8各1", odds))
                .containsExactlyElementsOf(service.parse("四定取值8值8各1", odds));
    }

    @Test
    void bareValueEndpointsDefaultToTakeAfterOtherExcludeFilters() {
        String prefix = "四定含0218两数合0213三数合1234除千百十个合8除三兄弟除单单大大";
        assertThat(service.parse(prefix + "值9值25各0.1", odds))
                .hasSize(4_792)
                .containsExactlyElementsOf(service.parse(prefix + "取值9值25各0.1", odds));
        assertThat(service.parse("四定值9值25各1", odds))
                .containsExactlyElementsOf(service.parse("四定取值9值25各1", odds));
        assertThat(service.parse("四定除值9值25各1", odds))
                .containsExactlyElementsOf(service.parse("四定除值范围9-25各1", odds));
    }

    @Test
    void supportsSingleExactValueAndMatchesReferenceCompoundCount() {
        assertThat(service.parse("四定取值14各1", odds))
                .containsExactlyElementsOf(service.parse("四定取值14值14各1", odds));
        assertThat(service.parse("四定除值14各1", odds))
                .containsExactlyElementsOf(service.parse("四定除值14值14各1", odds));

        String prefix = "百786590234个214653879四定取千百十个合075368429百十个合164230879"
                + "千百合234658197取两兄弟三数合236498两数合";
        String suffix = "含02639除两双重四重除值14各0.1";
        List<String> commands = List.of("1", "4", "5", "2", "3").stream()
                .map(value -> prefix + value + suffix)
                .toList();
        List<Integer> counts = commands.stream().map(value -> service.parse(value, odds).size()).toList();

        assertThat(counts).containsExactly(2_099, 1_708, 2_061, 1_689, 2_121);
        assertThat(counts.stream().mapToInt(Integer::intValue).sum()).isEqualTo(9_678);
        assertThat(service.parse(String.join("", commands), odds)).hasSize(9_678);
    }

    @Test
    void supportsAllOddAndAllEvenFiltersInCombinedCommands() {
        assertThat(service.parse("四定除全单除全双各1", odds))
                .hasSize(8_750)
                .extracting(LotteryBettingService.ParsedBet::selection)
                .doesNotContain("1357", "0246")
                .contains("0123", "6789");

        String pools = "千347216980百234871690十234879160个072916834"
                + "两数合468三数合01289含01327";
        String first = pools + "除三兄弟除千十个合8各.2";
        String second = pools + "除四兄弟除千百个合8除全单除全双各.2";
        assertThat(service.parse(first, odds)).hasSize(3_928);
        assertThat(service.parse(second, odds)).hasSize(4_040);
        assertThat(service.parse(first + second, odds)).hasSize(7_968);
    }

    @Test
    void appliesAllAttributeFiltersToEveryActivePosition() {
        String filters = "除三重除全单两数合23451三数合123456780各0.1";
        String first = "千123459678百1230456789个234567180" + filters;
        List<String> commands = List.of(
                first,
                "千123456798百1234506789个234567810" + filters,
                "千123456798百1234560789个234567810" + filters,
                "千123456798百1234567089个234567810" + filters,
                "千123456798百1234560789个234567810" + filters,
                "千123456798百1234506789个234567810" + filters,
                "千123456789百1234506789个234567810" + filters,
                "千123456798百1230456789个234567810" + filters,
                "千123456798百1234056789个234567810" + filters,
                "千123456789百1230456789个234567810" + filters,
                "千123456789百1234056789个234567810" + filters,
                "千123456978百1203456789个234567810" + filters,
                "千123456978百1230456789个234567810" + filters);

        assertThat(service.parse(first, odds)).hasSize(572);
        assertThat(service.parse(String.join("", commands), odds)).hasSize(7_436);
    }

    @Test
    void supportsExcludedRotatedPoolsInsidePositionFilterChain() {
        String command = "除千14703百2587十3690三定取千百合1234567809"
                + "千百十合183456790除配16配27配05两数合23456含23456取值3值22各0.1";

        assertThat(service.parse(command, odds)).hasSize(620);
    }

    @Test
    void rejectsBareSumFilterWithoutPositionsOrNumberCount() {
        String command = "四定千百合123456789千百十个合123567890合357两数合127"
                + "三数合3456含573除三重除三重除双双重除三兄弟除对数698各0.1";

        assertThatThrownBy(() -> service.parse(command, odds)).hasMessageContaining("无法识别");
    }

    @Test
    void supportsSinglePoolPairedFourFixedReferenceCommands() {
        String first = "配1278四定取个123456789两数合0246三数合2378除大小大大"
                + "除+双双双取千百十个合012345689含01567各0.1";
        String second = "配1278四定取个023456789两数合0248三数合2378除大小大大"
                + "除+双双双取千百十个合012345789含01567各0.1";

        assertThat(service.parse(first, odds)).hasSize(4_923);
        assertThat(service.parse(second, odds)).hasSize(4_565);
        assertThat(service.parse(first + "，" + second, odds)).hasSize(9_488);
    }

    @Test
    void groupsAdjacentExplicitPositionSumExclusions() {
        String command = "除个1四定除千百十合6除千百十个合6三数合35467两数合2468"
                + "除大大大小除四重三兄弟除值12取配23058配27469各1";

        assertThat(service.parse(command, odds)).hasSize(5_375);
    }

    @Test
    void matchesReferenceComplexPairedFourAttributeFilters() {
        assertThat(List.of(
                betCount("配0134四定百012345689取千百十个合123456789两数合6208除小小小+"
                        + "除单双小双三数合01234除四兄弟取千百合012345678取值7值27取两兄弟各0.3"),
                betCount("配0134四定千012345689取千百十个合023456789两数合6408除小小小+"
                        + "除单双小双三数合01234除四兄弟取千百合012345678取值7值27取两兄弟除对数13各1.1"),
                betCount("配0246四定千012456789取千百十个合123456789两数合6408除+双双双"
                        + "除双单小单三数合12340除四兄弟两双重取千百合002345679各1.9"),
                betCount("配0246四定千012456789取千百十个合123456789两数合6408除+双双双"
                        + "除双单小单三数合12340除四兄弟两双重取千百合002345679取两兄弟各1.9"),
                betCount("配1324四定千0123456789取千百十个合123456789两数合6248除单单+单"
                        + "除单双小双三数合56789除四兄弟两双重取千百合0123456789除对数79各2"),
                betCount("配3519四定千023456789取千百十个合012345678两数合6408除小小小+"
                        + "除单双小单三数合56789除四兄弟两双重取千百合0123456789除对数04各0.5"),
                betCount("配5679四定十123456789取千百十个合012456789两数合6408除+小小小"
                        + "除双单小单三数合1234除四兄弟两双重取千百合023456789各1.9"),
                betCount("配5679四定十123456789取千百十个合012456789两数合6408除+小小小"
                        + "除双单小单三数合1234除四兄弟两双重取千百合023456789取两兄弟各1.9"),
                betCount("配5689四定千0123456789取千百十个合012345678两数合6208除单单+单"
                        + "除单双小双三数合56789除四兄弟两双重取千百合0123456789除对数27各2"),
                betCount("配5689四定十123456789取千百十个合012456789两数合6408除+小小小"
                        + "除双单小单三数合1234除四兄弟两双重取千百合013456789各1.9"),
                betCount("配5789四定千0123456789取千百十个合123456789两数合6248除单单+单"
                        + "除单双小双三数合56789除四兄弟两双重取千百合012345678除对数13各2.9"),
                betCount("配6785四定千012345679取千百十个合023456789两数合6248除小小小+"
                        + "除单双小双三数合01234除四兄弟取千百合012346789除对数24各2"),
                betCount("配6789四定千012345689取千百十个合023456789两数合6408除小小小+"
                        + "除单双小双三数合01234除四兄弟取千百合012345678取值7值27除对数24各1")))
                .containsExactly(3_121, 2_835, 3_979, 3_216, 5_384, 4_828, 4_916,
                        3_404, 5_189, 4_879, 4_797, 4_658, 4_363);
    }

    @Test
    void rejectsRepeatedReverseAndMalformedSiblingTokens() {
        assertThatThrownBy(() -> service.parse("15869全倒全倒各0.3", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("四定千百合234567890千百十个合14725896两数合356"
                + "千合234567890三数合3456取两弟除四重除两双重除三重除对数35除全单各0.6", odds))
                .hasMessageContaining("无法识别");
    }

    private int betCount(String command) {
        return service.parse(command, odds).size();
    }

    @Test
    void rejectsBareSiblingFilterWithoutExplicitCount() {
        String prefix = "除2配2四定除千百十个合1两数合0246三数合56789";
        String suffix = "除三兄弟值范围7-29排除39除两对数各1";
        assertThatThrownBy(() -> service.parse(prefix + "取兄弟" + suffix, odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("四定取兄弟各1", odds))
                .hasMessageContaining("无法识别");
        assertThat(service.parse(prefix + "取两兄弟" + suffix, odds)).hasSize(1_536);
    }

    @Test
    void acceptsBareTwoSiblingTakeInFourFixedPairExclusions() {
        String command = "除配0配0四定千百合123056784千百十个合147258036千合234568709两数合4三数合3456"
                + "含1256取兄弟除四重除两双重除三重除对数27除大双双双各0.8";

        LotteryBettingService.ParsedCommand parsed = service.parseCommands(command, odds).get(0);
        assertThat(parsed.content()).isEqualTo(command);
        assertThat(parsed.items()).hasSize(1_496)
                .containsExactlyElementsOf(service.parse(command.replace("取兄弟", "取两兄弟"), odds));
        assertThat(parsed.items().stream().map(LotteryBettingService.ParsedBet::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("1196.8");
    }

    @Test
    void acceptsBareTwoSiblingTakeAfterFourFixedPositionSums() {
        String expression = "四定千百合923814567两数合12三数合3546千百十个合147369580"
                + "除含9除对数168除两双重三重四重取兄弟除大单单单";
        String command = expression + "各1";
        LotteryBettingService.ParsedCommand parsed = service.parseCommands(command, odds).get(0);

        assertThat(parsed.content()).isEqualTo(command);
        assertThat(parsed.items()).hasSize(2_395)
                .containsExactlyElementsOf(service.parse(command.replace("取兄弟", "取两兄弟"), odds));
        assertThat(parsed.items().stream().map(LotteryBettingService.ParsedBet::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("2395");
        assertThat(service.previewQuickPickInput(expression).items()).isEqualTo(quickPickSelections(parsed.items()));
    }

    @Test
    void parsesCombinedFourFixedCommandsWithPositionSumsAndBareSiblingTake() {
        String filters = "千百十个合123456980百十个合123458096千个合123456789两数合2340三数合05678"
                + "除小小大单取值5-29取兄弟各0.2";
        String first = "四定" + filters;
        String second = "四定配376049配023548配567901" + filters;
        String combined = first + "," + second;

        List<LotteryBettingService.ParsedCommand> commands = service.parseCommands(combined, odds);
        assertThat(commands).extracting(LotteryBettingService.ParsedCommand::content).containsExactly(first, second);
        assertThat(commands.get(0).items()).hasSize(4_192);
        assertThat(commands.get(1).items()).hasSize(3_984)
                .containsExactlyElementsOf(service.parse(second.replace("取兄弟", "取两兄弟"), odds));
        List<LotteryBettingService.ParsedBet> bets = service.parse(combined, odds);
        assertThat(bets).hasSize(8_176);
        assertThat(service.previewQuickPickInput(combined).items()).isEqualTo(quickPickSelections(bets));
    }

    @Test
    void acceptsClosingPairMarkerBeforeImplicitFourFixedFilters() {
        String prefix = "123405配567489配";
        String filters = "除值18除两双重除三重除四兄弟两数合0246三数合01789含245680"
                + "除双单双双除小小大小取两兄弟除8千各0.2";
        String command = prefix + filters;

        LotteryBettingService.ParsedCommand parsed = service.parseCommands(command, odds).get(0);
        assertThat(parsed.content()).isEqualTo(command);
        assertThat(parsed.items()).hasSize(4_413)
                .containsExactlyElementsOf(service.parse(prefix + "四定" + filters, odds));
        assertThat(service.previewQuickPickInput(command).items()).isEqualTo(quickPickSelections(parsed.items()));
        assertThatThrownBy(() -> service.parse(prefix + "各0.2", odds)).hasMessageContaining("无法识别");
    }

    @Test
    void supportsFourFixedWithPositionAndPairPoolsWhenModeIsLeadingOrImplied() {
        String pools = "012945678千123450789百配123460配0345679";
        String filters = "千百合123456789千百十合023456789千百十个合013456789"
                + "两数合0246三数合0123456除三重除大大大小除对数468";
        List<LotteryBettingService.ParsedBet> expected = service.parse(
                pools + "四定" + filters + "取两兄弟各0.1", odds);
        for (String mode : List.of("四定", "")) {
            String command = mode + pools + filters + "取兄弟各0.1";

            var result = service.parseRoomCommands(command, odds, bet -> true);
            assertThat(result.rejected()).isEmpty();
            assertThat(result.accepted()).singleElement().satisfies(parsed -> {
                assertThat(parsed.content()).isEqualTo(command);
                assertThat(parsed.items()).hasSize(3_721).containsExactlyElementsOf(expected)
                        .allSatisfy(item -> {
                            assertThat(item.play()).isEqualTo("四定位");
                            assertThat(item.amount()).isEqualByComparingTo("0.1");
                        });
                assertThat(service.previewQuickPickInput(command).items()).isEqualTo(quickPickSelections(parsed.items()));
            });
        }
        assertThatThrownBy(() -> service.parse(
                pools + filters.replace("千百十个合013456789", "") + "取兄弟各0.1", odds))
                .hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("四定" + pools + "四定" + filters + "取两兄弟各0.2", odds))
                .hasMessageContaining("无法识别");
    }

    @Test
    void roomKeepsTheValidHalfOfTheReportedCombinedCommand() {
        String filters = "千百十个合123456980百十个合123458096千个合123456789两数合2340三数合05678"
                + "除小小大单取值5-29";
        String valid = "四定" + filters + "各0.2";
        String invalid = "四定配376049配023548配567901" + filters + "各取兄弟0.2";

        var result = service.parseRoomCommands(valid + "," + invalid, odds, bet -> true);
        assertThat(result.accepted()).extracting(LotteryBettingService.ParsedCommand::content).containsExactly(valid);
        assertThat(result.rejected()).extracting(LotteryBettingService.RejectedCommand::content).containsExactly(invalid);
        assertThat(result.accepted().get(0).items()).hasSize(5_905);
        assertThat(result.accepted().get(0).items().stream().map(LotteryBettingService.ParsedBet::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("1181.0");
    }

    @Test
    void roomAcceptsValidCommandsBeforeAndAfterInvalidCommandsAndPreservesDuplicates() {
        var result = service.parseRoomCommands("错误\n1234各1,坏指令各1,5678各1\n1234各1", odds, bet -> true);

        assertThat(result.accepted()).extracting(LotteryBettingService.ParsedCommand::content)
                .containsExactly("1234各1", "5678各1", "1234各1");
        assertThat(result.rejected()).extracting(LotteryBettingService.RejectedCommand::content)
                .containsExactly("错误", "坏指令各1");
        assertThatThrownBy(() -> service.parseRoomCommands("错误,坏指令各1", odds, bet -> true))
                .hasMessageContaining("无法识别");
    }

    @Test
    void roomPreservesSharedAmountAndRejectsOnlyTheCommandExceedingItsLimit() {
        OddDO fixed = odd("regex4d", "四定位", "9600");
        fixed.setMaxLimit(new BigDecimal("2"));
        var result = service.parseRoomCommands("1234,5678各1,9012各3,错误", List.of(fixed), bet -> true);

        assertThat(result.accepted().stream().flatMap(command -> command.items().stream()))
                .extracting(LotteryBettingService.ParsedBet::selection).containsExactly("1234", "5678");
        assertThat(result.rejected()).extracting(LotteryBettingService.RejectedCommand::content)
                .containsExactly("9012各3", "错误");
        assertThat(result.rejected().get(0).error().getCode()).isEqualTo(BET_AMOUNT_ABOVE_MAX.getCode());
    }

    @Test
    void twoOppositePairsRequireTwoDisjointPositionPairs() {
        assertThat(service.parse("四定取两对数各1", odds)).hasSize(270)
                .extracting(LotteryBettingService.ParsedBet::selection)
                .contains("0505", "0516").doesNotContain("0511", "0005");
        assertThat(service.parse("四定除两对数各1", odds)).hasSize(9_730);
        assertThat(service.parse("四定取二对数各1", odds))
                .containsExactlyElementsOf(service.parse("四定取两对数各1", odds));
    }

    @Test
    void specifiedOppositeGroupsMatchDigitsAtAnyPositionsAndTakeGroupsAreAlternatives() {
        assertThat(service.parse("二定取对数05取对数16各1", odds)).hasSize(24)
                .extracting(LotteryBettingService.ParsedBet::selection)
                .contains("05XX", "X05X", "XX05", "0X5X", "50XX", "61XX")
                .doesNotContain("00XX", "11XX");
        assertThat(service.parse("三定取对数05取对数16各1", odds)).hasSize(432)
                .extracting(LotteryBettingService.ParsedBet::selection)
                .contains("050X", "X051", "160X", "X161", "0X51", "50X1", "61X0");
        assertThat(service.parse("五位二定取对数05取对数16各1", odds)).hasSize(16)
                .extracting(LotteryBettingService.ParsedBet::selection)
                .contains("XXX05", "XXX50", "1XXX6", "6XXX1");
        assertThat(service.parse("二定除对数05除对数16各1", odds)).hasSize(576)
                .extracting(LotteryBettingService.ParsedBet::selection)
                .doesNotContain("05XX", "X05X", "XX05", "16XX", "X16X", "XX16",
                        "0X5X", "50XX", "61XX");
    }

    @Test
    void supportsPostfixOppositePairAliasesAndRejectsUnparsedPairText() {
        assertThat(service.parse("四定16对各1", odds)).hasSize(974)
                .containsExactlyElementsOf(service.parse("四定取对数16各1", odds));
        assertThat(service.parse("四定取16对各1", odds))
                .containsExactlyElementsOf(service.parse("四定取对数16各1", odds));
        assertThat(service.parse("四定除38对各1", odds)).hasSize(9_026)
                .containsExactlyElementsOf(service.parse("四定除对数38各1", odds));

        assertThatThrownBy(() -> service.parse("四定1对各1", odds)).hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("四定对各1", odds)).hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.parse("四定16对错误各1", odds)).hasMessageContaining("无法识别");
    }

    @Test
    void matchesReferenceCombinedCommandWithOppositePairsAndSiblings() {
        String prefix = "除2配2四定除千百十个合1两数合0246三数合56789";
        String command = prefix + "值范围7-29排除39除两对数各0.3\n"
                + prefix + "除三兄弟值范围7-28排除39除两对数各0.5\n"
                + prefix + "取两兄弟除三兄弟值范围7-29排除39除两对数各1";
        List<LotteryBettingService.ParsedCommand> parsed = service.parseCommands(command, odds);
        assertThat(parsed).extracting(item -> item.items().size()).containsExactly(2_988, 2_532, 1_536);
        assertThat(parsed.stream().mapToInt(item -> item.items().size()).sum()).isEqualTo(7_056);
        assertThat(parsed.stream().flatMap(item -> item.items().stream())
                .map(LotteryBettingService.ParsedBet::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("3698.4");
    }

    @Test
    void splitsConsecutiveFilteredCommandsAtEveryAmountMarker() {
        String prefix = "112233445667788990全倒四定含1258两数合4680三数合23456"
                + "千百合123567890千百十个合123456789";
        String first = prefix + "取两兄弟除对数05各0.2";
        String second = prefix + "取两兄弟除三兄弟除对数05各0.2";
        String third = prefix + "除三兄弟除对数05各0.2";
        List<String> expected = List.of(first, second, third);

        for (String separator : List.of(",", "\n", "")) {
            List<LotteryBettingService.ParsedCommand> parsed = service.parseCommands(
                    String.join(separator, expected), odds);
            assertThat(parsed).extracting(LotteryBettingService.ParsedCommand::content)
                    .containsExactlyElementsOf(expected);
            assertThat(parsed).extracting(item -> item.items().size())
                    .containsExactly(3_897, 2_761, 3_984);
            assertThat(parsed.stream().mapToInt(item -> item.items().size()).sum()).isEqualTo(10_642);
            assertThat(parsed.stream().flatMap(item -> item.items().stream())
                    .map(LotteryBettingService.ParsedBet::amount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("2128.4");
        }

        List<String> leadingDecimalAmounts = List.of(
                first,
                prefix + "取两兄弟除三兄弟除对数05各.2",
                prefix + "除三兄弟除对数05各.2");
        List<LotteryBettingService.ParsedCommand> shorthandParsed = service.parseCommands(
                String.join(",", leadingDecimalAmounts), odds);
        assertThat(shorthandParsed).extracting(LotteryBettingService.ParsedCommand::content)
                .containsExactlyElementsOf(leadingDecimalAmounts);
        assertThat(shorthandParsed).extracting(item -> item.items().size())
                .containsExactly(3_897, 2_761, 3_984);
        assertThat(shorthandParsed.stream().flatMap(item -> item.items().stream()))
                .allSatisfy(item -> assertThat(item.amount()).isEqualByComparingTo("0.2"));

        assertThat(service.parseCommands(first + "," + first, odds))
                .extracting(LotteryBettingService.ParsedCommand::content)
                .containsExactly(first, first);
        assertThatThrownBy(() -> service.parseCommands(first + ",错误", odds))
                .hasMessageContaining("无法识别");
    }

    @Test
    void attributeXRequiresAnUnfilledPositionAndMatchesReferenceCommandCount() {
        assertThat(service.parse("三定取大X大大各1", odds)).hasSize(125);
        assertThat(service.parse("三定除大X大大各1", odds)).hasSize(3_875);
        assertThat(service.parse("四定除大X大大各1", odds)).hasSize(10_000);

        String command = "取配124679配013589四定取千百合56789百十合56789十个合01342"
                + "千百十个合123456790两数合180三数合0258除四兄弟双双重"
                + "值范围8-28取含23456除大X大大除单双大小各0.1";
        assertThat(service.parse(command, odds)).hasSize(612)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                });
    }

    @Test
    void positionSumFiltersFillImplicitFourPositionSlots() {
        String filters = "两数合246三数合234567千百合1234567890十个合1234567890"
                + "除两双重除三重除四重除四兄弟各.1";
        String implicit = "千1234567890个1234567890" + filters;
        String explicit = "千1234567890个1234567890四定" + filters;

        assertThat(service.parse(explicit, odds)).hasSize(8_244);
        assertThat(service.parse(implicit, odds))
                .containsExactlyElementsOf(service.parse(explicit, odds))
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                });

        String referenceCommand = "千1234567890个1234567890两数合246三数合234567"
                + "千百合1234567890十个合1234567890除双双重三重四重四兄弟各.1";
        assertThat(service.parse(referenceCommand, odds))
                .hasSize(8_244)
                .containsExactlyElementsOf(service.parse(implicit, odds));

        String customerCommand = "千123456789个234567890两数合246三数合234567"
                + "千百合123456789十个合123456789除双双重三重四重四兄弟各1";
        String explicitCustomerCommand = customerCommand.replace("两数合", "四定两数合");
        assertThat(service.parse(customerCommand, odds))
                .hasSize(5_475)
                .containsExactlyElementsOf(service.parse(explicitCustomerCommand, odds));
    }

    @Test
    void supportsAllAttributeFiltersAfterImplicitFourPositionSumCommand() {
        String prefix = "千1234567890个1234567890两数合246三数合234567"
                + "千百合1234567890十个合1234567890除双双重三重四重四兄弟";

        assertThat(service.parse(prefix + "除全大各1", odds))
                .hasSize(7_836)
                .allSatisfy(item -> assertThat(item.selection()).doesNotMatch("[5-9]{4}"));
        assertThat(service.parse(prefix + "除全小各1", odds))
                .isNotEmpty()
                .allSatisfy(item -> assertThat(item.selection()).doesNotMatch("[0-4]{4}"));
        assertThat(service.parse(prefix + "除全单各1", odds))
                .isNotEmpty()
                .allSatisfy(item -> assertThat(item.selection()).doesNotMatch("[13579]{4}"));
        assertThat(service.parse(prefix + "除全双各1", odds))
                .isNotEmpty()
                .allSatisfy(item -> assertThat(item.selection()).doesNotMatch("[02468]{4}"));
    }

    @Test
    void twoPositionQuickPickSupportsFreeSlotsAndGroupedExclusionWithRotation() {
        assertThat(service.parse("取千45二定各1", odds)).hasSize(60)
                .extracting(LotteryBettingService.ParsedBet::selection)
                .contains("40XX", "4X0X", "4XX0");
        assertThat(service.parse("千45二定各1", odds)).hasSize(20);
        assertThat(service.previewQuickPickInput("除千45个78二定").items()).hasSize(96);
        assertThat(service.previewQuickPickInput("除千45除个78二定").items()).hasSize(484);
        assertThat(service.previewQuickPickInput("除千45个78二定两数合2").items()).hasSize(8);

        String rotated = "除千45个78二定全倒456789";
        List<LotteryBettingService.ParsedBet> bets = service.parse(rotated + "各1", odds);
        assertThat(bets).hasSize(26).extracting(LotteryBettingService.ParsedBet::selection)
                .allMatch(value -> value.matches("[4-9]XX[4-9]"))
                .contains("4XX5", "9XX8").doesNotContain("4XX7", "5XX8", "4XX4");
        assertThat(service.previewQuickPickInput(rotated).items()).isEqualTo(quickPickSelections(bets));
    }

    @Test
    void fourCurrentQuickPickMatchesPositionAttributesBeforeDeduplicating() {
        String takeOdd = "四现取++单+";
        List<LotteryBettingService.ParsedBet> bets = service.parse(takeOdd + "各1", odds);

        assertThat(bets).hasSize(645).extracting(LotteryBettingService.ParsedBet::selection)
                .doesNotHaveDuplicates().contains("0001", "1111").doesNotContain("0000");
        assertThat(service.previewQuickPickInput(takeOdd).items()).isEqualTo(quickPickSelections(bets));
        assertThat(service.parse("四现除++单+各1", odds)).hasSize(645)
                .extracting(LotteryBettingService.ParsedBet::selection)
                .contains("0000", "0001").doesNotContain("1111");
        assertThat(service.parse("四现取+单单+各1", odds)).hasSize(470);
        assertThat(service.parse("四现取++单+取+++双各1", odds)).hasSize(575);
        assertThat(service.previewQuickPickInput("四现取++单+取++双+").items()).isEmpty();
    }

    @Test
    void supportsLegacyQuickPickFifthBallGenerationAndFilters() {
        assertThat(service.parse("五位二定复式12各1", odds)).hasSize(16)
                .allSatisfy(item -> assertThat(item.odds()).isEqualByComparingTo("88"));
        assertThat(service.parse("12倒五位二定各1", odds)).hasSize(8);
        assertThat(service.parse("五位二定除全转12各1", odds)).hasSize(392);
        assertThat(service.parse("配1配2五位二定各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("1XXX2", "2XXX1", "X1XX2", "X2XX1",
                        "XX1X2", "XX2X1", "XXX12", "XXX21");
        assertThat(service.parse("除配1配2五位二定各1", odds)).hasSize(392);
        assertThat(service.parse("五位二定取双重各1", odds)).hasSize(40);
        assertThat(service.parse("五位二定取千五合5各1", odds)).hasSize(10);
    }

    @Test
    void fifthPositionFullRotationUsesTheSameInventoryInBothWordOrders() {
        List<LotteryBettingService.ParsedBet> expected = service.parse("1234全倒五位二定各1", odds);

        assertThat(expected).hasSize(48).allSatisfy(item -> {
            assertThat(item.play()).isEqualTo("五位二定");
            assertThat(item.selection()).matches("[1234X]{4}[1234]");
            assertThat(item.odds()).isEqualByComparingTo("88");
        });
        assertThat(service.parse("五位二定全倒1234各1", odds)).isEqualTo(expected);
        assertThat(service.previewQuickPickInput("五位二定全倒1234各1").items())
                .isEqualTo(quickPickSelections(expected));
        assertThat(service.parse("五位二定全倒0012各1", odds)).hasSize(28);
        assertThat(service.parse("五位二定全倒1234取千五合5各1", odds)).hasSize(4);
        assertThatThrownBy(() -> service.parse("五位二定全倒各1", odds))
                .hasMessage("下注内容无法识别");
    }

    @Test
    void quickPickCombinesGroupedPositionsWithFullRotationInThreeFourAndFifthPositionPlays() {
        assertThat(service.previewQuickPickInput("除千12百34十56三定全倒01234567").items()).hasSize(328);
        assertThat(service.previewQuickPickInput("除千12百34十56个78四定全倒01234567").items()).hasSize(1_672);
        assertThat(service.previewQuickPickInput("取五09五位二定").items()).hasSize(80);
        assertThat(service.previewQuickPickInput("除千12五09五位二定").items()).hasSize(96);
        assertThat(service.previewQuickPickInput("除千12百34五09五位二定").items()).isEmpty();

        String rotated = "除千12五09五位二定全倒01234567";
        List<LotteryBettingService.ParsedBet> bets = service.parse(rotated + "各1", odds);
        assertThat(bets).hasSize(54).extracting(LotteryBettingService.ParsedBet::selection)
                .allMatch(value -> value.matches("[0-7]XXX[0-7]"))
                .contains("1XXX2", "3XXX0").doesNotContain("1XXX1", "1XXX0");
        assertThat(service.previewQuickPickInput(rotated).items()).isEqualTo(quickPickSelections(bets));
    }

    @Test
    void quickPickPreviewDistinguishesNoSelectionsFromInvalidText() {
        String noSelections = "五位二定取千五合5百五合7各1";

        assertThat(service.previewQuickPickInput(noSelections).items()).isEmpty();
        assertThat(service.previewQuickPickInput("千1百2二定排除1各1").items()).isEmpty();
        assertThatThrownBy(() -> service.parse(noSelections, odds)).hasMessage("下注内容无法识别");
        assertThatThrownBy(() -> service.previewQuickPickInput("无法识别各1")).hasMessage("下注内容无法识别");
    }

    @Test
    void quickPickUsesTheSameAmountAndSeparatorRulesAsSubmission() {
        for (String content : List.of("123*\n*123\n7*89\n**78各1；", "123/1;456/1;564/1;",
                "5679各1.1 9765各1", "123/1;456/1")) {
            LotteryBettingService.QuickPickPreview preview = service.previewQuickPickInput(content);
            assertThat(preview.items()).as(content).isNotEmpty().isEqualTo(quickPickSelections(service.parse(content, odds)))
                    .isEqualTo(quickPickSelections(service.parse(preview.content(), odds)));
        }
        LotteryBettingService.QuickPickPreview mixed = service.previewQuickPickInput("5679各1.1 9765各1");
        assertThat(mixed.amountPrefix()).isNull();
        assertThat(mixed.unitAmount()).isNull();
        assertThat(mixed.items()).extracting(LotteryBettingService.QuickPickSelection::amount)
                .containsExactly(new BigDecimal("1.1"), BigDecimal.ONE);
        assertThat(service.previewQuickPickInput("123/1;456/1").amountPrefix()).isNull();
    }

    @Test
    void quickPickChecksEveryUnitAmountForTenths() {
        assertThat(service.previewQuickPickInput("五位二定").amountsInTenths()).isTrue();
        assertThat(service.previewQuickPickInput("047/0.30").amountsInTenths()).isTrue();
        assertThat(service.previewQuickPickInput("047/0.37").amountsInTenths()).isFalse();

        LotteryBettingService.QuickPickPreview mixed = service.previewQuickPickInput("047/0.37\n135/0.33");
        assertThat(mixed.items()).hasSize(2);
        assertThat(mixed.amountPrefix()).isNull();
        assertThat(mixed.amountsInTenths()).isFalse();
    }

    @Test
    void quickPickKeepsEditableAmountsForUnpricedTextAndSinglePrices() {
        LotteryBettingService.QuickPickPreview unpriced = service.previewQuickPickInput("千12百34二定；");
        assertThat(unpriced.amountPrefix()).isEqualTo("千12百34二定各");
        assertThat(unpriced.unitAmount()).isNull();
        assertThat(unpriced.items()).hasSize(4);

        LotteryBettingService.QuickPickPreview single = service.previewQuickPickInput("千12百34二定各0.3；");
        assertThat(single.amountPrefix()).isEqualTo("千12百34二定各");
        assertThat(single.unitAmount()).isEqualByComparingTo("0.3");
        assertThat(single.items()).isEqualTo(quickPickSelections(service.parse(single.content(), odds)));

        LotteryBettingService.QuickPickPreview basic = service.previewQuickPickInput("大1");
        assertThat(basic.amountPrefix()).isEqualTo("大");
        assertThat(basic.unitAmount()).isEqualByComparingTo("1");
        assertThat(basic.items()).isEqualTo(quickPickSelections(service.parse("大1", odds)));
        assertThatThrownBy(() -> service.previewQuickPickInput("1234=1-2；"))
                .hasMessage("下注内容无法识别");
    }

    private List<LotteryBettingService.QuickPickSelection> quickPickSelections(List<LotteryBettingService.ParsedBet> bets) {
        return bets.stream().map(bet -> new LotteryBettingService.QuickPickSelection(bet.selection(), bet.amount()))
                .toList();
    }

    @Test
    void supportsTheDocumentedLegacyRotationAndSingleDigitPositionChoices() {
        assertThat(service.parse("1234四定各1", odds)).hasSize(24)
                .isEqualTo(service.parse("1234全倒四定各1", odds));
        assertThat(service.parse("123全倒二字定各1", odds)).hasSize(36)
                .isEqualTo(service.parse("123全倒二定各1", odds));
        assertThat(service.parse("千1百2十3个4二定各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("12XX", "1X3X", "1XX4", "X23X", "X2X4", "XX34");
        assertThat(service.parse("千1百2十3个4三定各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("123X", "12X4", "1X34", "X234");
        assertThat(service.parse("头1百2十3尾4三字定各1", odds))
                .isEqualTo(service.parse("千1百2十3个4三定各1", odds));
        assertThatThrownBy(() -> service.parse("千1百2十3个4二定含1各1", odds))
                .hasMessage("下注内容无法识别");
        assertThatThrownBy(() -> service.parse("千12百2十3个4三定各1", odds))
                .hasMessage("下注内容无法识别");
    }

    @Test
    void fifthPositionTwoFallsBackToTwoPositionOddsForExistingOwners() {
        List<OddDO> legacyOdds = odds.stream().filter(item -> !"regex5d2".equals(item.getCode())).toList();

        assertThat(service.parse("五位二定千1五2各1", legacyOdds).get(0).odds())
                .isEqualByComparingTo("96");
    }

    @Test
    void distinguishesAmountsAboveTheConfiguredMaximumFromOtherLimitErrors() {
        OddDO limited = odd("regex2d", "二定位", "96");
        limited.setMinLimit(new BigDecimal("2"));
        limited.setMaxLimit(new BigDecimal("50"));
        List<OddDO> limitedOdds = List.of(limited);

        assertThatThrownBy(() -> service.parse("1上奖各100000", limitedOdds))
                .isInstanceOfSatisfying(ServiceException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(BET_AMOUNT_ABOVE_MAX.getCode()));
        assertThatThrownBy(() -> service.parse("1上奖各1", limitedOdds))
                .isInstanceOfSatisfying(ServiceException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(BET_LIMIT_INVALID.getCode()));
        assertThat(service.parse("1上奖各50", limitedOdds)).hasSize(40);
    }

    @Test
    void quickPickPreviewWorksIndependentlyOfPlayAvailabilityAndAmountLimits() {
        OddDO limited = odd("regex2d", "二定位", "96");
        limited.setMinLimit(new BigDecimal("100"));

        assertThatThrownBy(() -> service.parse("千1百2二定各1", List.of(limited)))
                .isInstanceOf(RuntimeException.class);
        assertThat(service.previewQuickPickInput("千1百2二定各1").items())
                .containsExactly(new LotteryBettingService.QuickPickSelection("12XX", BigDecimal.ONE));

        assertThatThrownBy(() -> service.parse("龙虎和各100", odds)).hasMessage("当前配置未开放该玩法");
        assertThatThrownBy(() -> service.parse("龙50", List.of())).hasMessage("当前配置未开放该玩法");
        assertThat(service.previewQuickPickInput("龙虎和各100").items())
                .extracting(LotteryBettingService.QuickPickSelection::selection).containsExactly("龙", "虎", "和");
        assertThat(service.previewQuickPickInput("龙50").items())
                .extracting(LotteryBettingService.QuickPickSelection::selection).containsExactly("龙");
        assertThat(service.previewQuickPickInput("和50").items())
                .extracting(LotteryBettingService.QuickPickSelection::selection).containsExactly("和");
        LotteryBettingService.QuickPickPreview unpriced = service.previewQuickPickInput("龙");
        assertThat(unpriced.items())
                .containsExactly(new LotteryBettingService.QuickPickSelection("龙", BigDecimal.ONE));
        assertThat(unpriced.amountPrefix()).isEqualTo("龙");
        assertThat(unpriced.unitAmount()).isNull();
    }

    @Test
    void singleDigitWithExplicitPositionExpandsOneBet() {
        Map<String, String> cases = Map.of("千1", "1XXX", "百1", "X1XX", "十1", "XX1X", "个1", "XXX1");
        cases.forEach((content, selection) -> {
            assertThat(service.parse(content + "各1", odds))
                    .containsExactly(new LotteryBettingService.ParsedBet("一定位", selection, BigDecimal.ONE, new BigDecimal("9")));
            assertThat(service.previewQuickPickInput(content).items())
                    .containsExactly(new LotteryBettingService.QuickPickSelection(selection, BigDecimal.ONE));
        });
    }

    @Test
    void supportsLegacyQuickPickComplexAndVisualFilters() {
        assertThat(service.parse("四定复式12各1", odds)).hasSize(16);
        assertThat(service.parse("四定复式12除含1各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("2222");
        assertThat(service.parse("四定复式01取X单双X各1", odds)).hasSize(4);
        assertThat(service.parse("千1百2二定取乘号位置十个各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection)
                .containsExactly("12XX");
    }

    @Test
    void quickPickCurrentPlaysUsePaddedAttributePatterns() {
        assertThat(service.parse("配12配34二现取单+++各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection).containsExactly("13", "14");
        assertThat(service.parse("配12配34二现除双+++各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection).containsExactly("13", "14");
        assertThat(service.parse("配12配34二现除单+++除+双++各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection).containsExactly("23");
        assertThat(service.parse("配1配2配34三现取++单+各1", odds))
                .extracting(LotteryBettingService.ParsedBet::selection).containsExactly("123");
        assertThat(service.parse("12配34二现各1", odds))
                .isEqualTo(service.parse("配12配34二现各1", odds));
        assertThatThrownBy(() -> service.parse("配12二现各1", odds)).hasMessage("下注内容无法识别");
    }

    @Test
    void parsesMigratedQuickCommandCorpus() {
        List<String> commands = List.of(
                "11335566778899倒四定各0.5",
                "2456789百0245689个各20",
                "123456780头123467890百234567890十0123456789个。两数合012345除三重除三兄弟各0.5",
                "6789千13579百0123457十各5",
                "头13579百24680十1245789各0.5",
                "百13579十1245798尾02468各0.5",
                "023456789千023456789百012345679十012345679个。含016789千十合01234579千个合23456789百十合01245679除三重除两双重各0.5",
                "1243790头1234567百1234789尾各2",
                "0123456789千百十个。含347两数合024取两兄弟各0.5",
                "百02468十1245789尾13579各0.5");
        commands.forEach(command -> assertThat(service.parse(command, odds)).as(command).isNotEmpty());
    }

    @Test
    void appliesConfiguredDragonTigerAndTieOddsAndLimits() {
        OddDO dragonTiger = odd("regexlh", "龙虎", "2");
        dragonTiger.setMinLimit(new BigDecimal("100"));
        OddDO tie = odd("regexh", "和", "9");
        tie.setMinLimit(new BigDecimal("100"));
        List<OddDO> configuredOdds = List.of(dragonTiger, tie);

        assertThat(service.parse("龙虎和各100", configuredOdds))
                .extracting(LotteryBettingService.ParsedBet::odds)
                .containsExactly(new BigDecimal("2"), new BigDecimal("2"), new BigDecimal("9"));
        assertThatThrownBy(() -> service.parse("龙50", configuredOdds)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.parse("和50", configuredOdds)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void reportsDisabledPlaySeparatelyFromAmountLimit() {
        assertThatThrownBy(() -> service.parse("龙100", odds))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("当前配置未开放该玩法");
    }

    @Test
    void derivesAndSettlesDraws() {
        LotteryBettingService.DrawResult draw = service.deriveDraw("1379");
        assertThat(service.isWinning(new LotteryBettingService.ParsedBet(
                "二定位", "13XX", BigDecimal.ONE, BigDecimal.ONE), draw)).isTrue();
        assertThat(service.isWinning(new LotteryBettingService.ParsedBet(
                "二定位", "14XX", BigDecimal.ONE, BigDecimal.ONE), draw)).isFalse();
        assertThat(service.isWinning(new LotteryBettingService.ParsedBet(
                "三字现", "139", BigDecimal.ONE, BigDecimal.ONE), draw)).isTrue();
    }

    @Test
    void excludesFifthBallFromEverySettlementRule() {
        LotteryBettingService.DrawResult xianDraw = service.deriveDraw("74958");
        assertThat(service.isWinning(new LotteryBettingService.ParsedBet(
                "三字现", "985", BigDecimal.ONE, BigDecimal.ONE), xianDraw)).isFalse();
        assertThat(service.isWinning(new LotteryBettingService.ParsedBet(
                "三字现", "795", BigDecimal.ONE, BigDecimal.ONE), xianDraw)).isTrue();

        LotteryBettingService.DrawResult repeatedDraw = service.deriveDraw("11121");
        assertThat(service.isWinning(new LotteryBettingService.ParsedBet(
                "四条", "1111", BigDecimal.ONE, BigDecimal.ONE), repeatedDraw)).isFalse();

        assertThat(service.deriveDraw("44449"))
                .extracting(LotteryBettingService.DrawResult::bigSmall,
                        LotteryBettingService.DrawResult::oddEven,
                        LotteryBettingService.DrawResult::dragonTiger)
                .containsExactly("小", "双", "和");
        assertThat(service.deriveDraw("10090").dragonTiger()).isEqualTo("虎");
    }

    @Test
    void matchesFourPositionBetsAgainstFirstFourDigitsOfLucky5Draw() {
        LotteryBettingService.ParsedBet regular = service.parse("1***各1", odds).get(0);
        assertThat(regular.selection()).isEqualTo("1XXX");
        assertThat(service.isWinning(regular, service.deriveDraw("10000"))).isTrue();
        assertThat(service.isWinning(regular, service.deriveDraw("01000"))).isFalse();

        List<LotteryBettingService.ParsedBet> hundredAndTen = service.parse(
                "百3456789十3456789除双重各20", odds);
        assertThat(hundredAndTen).hasSize(42);
        assertThat(hundredAndTen.stream()
                .filter(item -> service.isWinning(item, service.deriveDraw("66576")))
                .map(LotteryBettingService.ParsedBet::selection))
                .containsExactly("X65X");

        LotteryBettingService.ParsedBet fifth = service.parse("五位二定千1五2各1", odds).get(0);
        assertThat(fifth.selection()).isEqualTo("1XXX2");
        assertThat(service.isWinning(fifth, service.deriveDraw("10002"))).isTrue();
        assertThat(service.isWinning(fifth, service.deriveDraw("10003"))).isFalse();
    }

    @Test
    void acceptsImplicitFivePositionTwoFixedCommandAndExcludesRepeatedDigits() {
        List<LotteryBettingService.ParsedBet> bets = service.parse("百23568901五63957810除双重各1", odds);
        assertThat(bets).hasSize(57).allSatisfy(bet -> {
            assertThat(bet.play()).isEqualTo("五位二定");
            assertThat(bet.selection()).matches("X[0-9]XX[0-9]");
        });
    }

    @Test
    void supportsMixedPositionAndPairPoolsAcrossCombinedCommands() {
        String content = "756098124千24586307百3712958个配567908配01234四定取千百十个合416958327"
                + "千百合2701369458十个合4857096231取二兄弟两数合2416350三数合0462315"
                + "除两双重四重四兄弟除单大双单值5值29各0.1,"
                + "691570248千24586307十3712598个配569784配012534四定取千百十个合245378916"
                + "千百合7263981405十个合4578069231取二兄弟两数合2416350三数合0462315"
                + "除两双重四重四兄弟除单大双单值5值29各0.1,"
                + "976058142千24586307百3712958十配569784配015234四定取千百十个合345729186"
                + "千百合7296031485十个合4507968231取二兄弟两数合2461350三数合0642315"
                + "除两双重四重四兄弟除单大双单值5值29各0.1,"
                + "750926184千3712598十25846907个配596748配015234四定取千百十个合395472810"
                + "千百合2706391458十个合4865907213取二兄弟两数合2461350三数合0423615"
                + "除两双重四重四兄弟除单大双单值5值29各0.1,"
                + "697154820千3725918百25846307个配569748配150234四定取千百十个合7843926251"
                + "千百合2730196458十个合5849670123取二兄弟两数合2416350三数合0426315"
                + "除两双重四重四兄弟除单大双单值5值29各0.1,"
                + "768910254千3712598百25846317十配569748配012534四定取千百十个合375814926"
                + "千百合2706314895十个合4589670231取二兄弟两数合0126345三数合0642315"
                + "除两双重四重四兄弟除单大双单值5值28各0.1";

        List<LotteryBettingService.ParsedCommand> commands = service.parseCommands(content, odds);

        assertThat(commands).hasSize(6);
        assertThat(commands.stream().mapToInt(item -> item.items().size()).sum()).isEqualTo(16_500);
        assertThat(commands.stream().flatMap(item -> item.items().stream()))
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                });
    }

    @Test
    void matchesReferenceCountForCombinedFourFixedFilterCommands() {
        String content = "四定除千0含124578两数合579三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合012356789千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千0含124578两数合147三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合012356789千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千0含124578两数合579三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合012356789千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千05含124578两数合901三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合123567890千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千0含124578两数合123三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合123567890千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千0含124578两数合123三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合012356789千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千0含124578两数合046三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合012356789千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千0含124578两数合345三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合012356789千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千0含124578两数合046三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合012356789千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千0含124578两数合345三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合0123567890千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千0含124578两数合046三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合012356789千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千0含124578两数合789三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合012356789千百十个合912345678取两兄弟取值5值30各0.1,"
                + "四定除千含124578两数合234三数合56789除三重除四兄弟除两双重除对数05"
                + "千百十合123567890千百十个合912345678取两兄弟取值5值30各0.1";

        List<LotteryBettingService.ParsedCommand> commands = service.parseCommands(content, odds);

        assertThat(commands).hasSize(13);
        assertThat(commands).extracting(item -> item.items().size())
                .containsExactly(4_033, 3_795, 4_033, 3_454, 3_731, 3_731,
                        3_918, 3_720, 3_918, 3_720, 3_918, 3_664, 0);
        assertThat(commands.stream().mapToInt(item -> item.items().size()).sum()).isEqualTo(45_635);
        assertThat(commands.stream().flatMap(item -> item.items().stream()))
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                });
        assertThatThrownBy(() -> service.parse(commands.get(12).content(), odds))
                .hasMessageContaining("无法识别");
    }

    @Test
    void infersFourFixedFromPositionSumFiltersWithoutExplicitPlayToken() {
        String command = "除千0含124578两数合579三数合56789除三重除四兄弟除两双重"
                + "千百合012356789千百十个合912345678取两兄弟取值5值30各0.1";

        assertThat(service.parse(command, odds)).hasSize(4_471)
                .allSatisfy(item -> assertThat(item.play()).isEqualTo("四定位"));
    }

    @Test
    void infersFourFixedFromUnscopedFourNumberSumFilter() {
        String command = "四数合097542两数合1245取两兄弟除双双重除全单除全双"
                + "除四兄弟除全大除全小除四重除三重各0.6";

        assertThat(service.parse(command, odds)).hasSize(3_408)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.6");
                });
    }

    @Test
    void supportsUnscopedFourNumberSumWithOnlyExclusionFilters() {
        String command = "四数合097542两数合1245除双双重除全单除全双除四兄弟"
                + "除全大除全小除三重除四重各1";

        assertThat(service.parse(command, odds)).hasSize(4_200)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("1");
                });
    }

    @Test
    void supportsDigitBeforePositionExclusionAlias() {
        String command = "四定两数合24680三数合5678千百十个合1234567890"
                + "除1头取两兄弟取值7值30除对数27各0.3";

        assertThat(service.parse(command, odds)).hasSize(4_690)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.3");
                    assertThat(item.selection()).doesNotStartWith("1");
                });
    }

    @Test
    void supportsDigitBeforePositionExclusionWithCompoundRepeatAndAttributeFilters() {
        String command = "四定两数合1245三数合5678千百十个合1234567890"
                + "除1头取两兄弟取值7值30除两双重除三重除四兄弟"
                + "除全单除全双除全小除全大各0.1";

        assertThat(service.parse(command, odds)).hasSize(4_587)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                    assertThat(item.selection()).doesNotStartWith("1");
                });
    }

    @Test
    void supportsModeBeforeFullReversePoolWithCompoundFilters() {
        String command = "00112233445566778899四定全倒两数合468含1368"
                + "除对数05除大大大小除四兄弟取值9值27各0.1";

        assertThat(service.parse(command, odds)).hasSize(5_856)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                });
    }

    @Test
    void matchesReferenceFourNumberSumsAndGroupedPositionExclusions() {
        String fourNumberSum = "千123408976百0243567891十0324568971个0245376981两数合132"
                + "百个合127364905三数合1357四数合207358164取值7值28含147852"
                + "除两双重三重各0.3";
        String leadingPositionExclusion = "除千14706百25870十03694三定取千百合123467809"
                + "千百十合1234567908两数合23456含345672取值3值22各0.1";
        String pairedPrefix = "0011122233344455566677788899倒配13456789配2345678四定"
                + "两数合2345670三数合345678取值8-36含024579除单单大单"
                + "除千百十个合0取两兄弟";

        List<LotteryBettingService.ParsedBet> leadingBets = service.parse(leadingPositionExclusion, odds);
        assertThat(service.parse(fourNumberSum, odds)).hasSize(5_094);
        assertThat(leadingBets).hasSize(640);
        assertThat(leadingBets.stream().map(LotteryBettingService.ParsedBet::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("64.0");
        assertThat(service.parse(pairedPrefix + "除百3十7各.1", odds)).hasSize(5_748);
        assertThat(service.parse(pairedPrefix + "除百3各.1", odds)).hasSize(5_249);
    }

    @Test
    void matchesReferenceDuplicateExcludedSumsAndImplicitTailPositionBranch() {
        String duplicateExcludedSum = "除千3四定含02689两数合56789三数合01234"
                + "除千百十个合9除对数27除四兄弟除大小单单值5值32除千百十个合5各0.1";
        String implicitTailPosition = "四定含23470除三兄弟两数合089三数合01234"
                + "取值9值28除大大单大除对数16十9各.5";

        assertThat(service.parse(duplicateExcludedSum, odds)).hasSize(6_248);
        assertThat(service.parse(implicitTailPosition, odds)).hasSize(835);
        assertThat(service.parse(implicitTailPosition.replace("十9各", "除十9各"), odds)).hasSize(5_093);
    }

    @Test
    void supportsGroupedPositionSumsAfterLeadingPositionPools() {
        String command = "含12345千072156398百023156789十017345689"
                + "千百十尾合012345689千百十合012345689百十个合123456780"
                + "二数合5234三数合98765除对数38取值10-28四定各0.1";

        assertThat(service.parse(command, odds)).hasSize(3_452)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                });
    }

    @Test
    void acceptsLeadingBrotherFilterWithGroupedPositionSums() {
        String command = "除兄弟含12345千 369124075百012345789十071245689"
                + "千百十尾合712345689千百十合017345689百十个合1234567890"
                + "二数合0258三数合56789除对数27取值10-28四定各0.1";

        assertThat(service.parse(command, odds)).hasSize(1_141)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                });
        assertThat(service.parse(command, odds))
                .containsExactlyElementsOf(service.parse(command.replace("除兄弟", "除两兄弟"), odds));
        String take = "取兄弟含12345千 870924135百012345789十071245689"
                + "千百十尾合712345689千百十合017345689百十个合1234567890"
                + "二数合2345三数合56789除对数27取值10-28四定各0.1";
        assertThat(service.parseRoomCommands(take, odds, bet -> true).accepted()).singleElement()
                .satisfies(parsed -> {
                    assertThat(parsed.content()).isEqualTo(take);
                    assertThat(parsed.items()).hasSize(2_662);
                });
    }

    @Test
    void infersFourFixedFromValueAndFourPositionAttributeFilters() {
        String command = "除值18两数合0258三数合01789含245680"
                + "除双单双双除对数19除小小大小除三兄弟各0.1";

        assertThat(service.parse(command, odds)).hasSize(5_212)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                });
        assertThat(service.parseRoomCommands(command, odds, bet -> true).accepted()).singleElement()
                .satisfies(parsed -> {
                    assertThat(parsed.content()).isEqualTo(command);
                    assertThat(parsed.items()).hasSize(5_212);
                });
        assertThat(service.parse(command, odds))
                .containsExactlyElementsOf(service.parse("四定" + command, odds));
    }

    @Test
    void infersFourFixedFromNumberSumAndFourPositionAttributeFilters() {
        String command = "两数合0246三数合0123456除三重除大大大小除对数468取兄弟各0.1";
        String explicit = "四定" + command.replace("取兄弟", "取两兄弟");
        var room = service.parseRoomCommands(command, odds, bet -> true);

        assertThat(room.rejected()).isEmpty();
        assertThat(room.accepted()).singleElement().satisfies(parsed -> {
            assertThat(parsed.content()).isEqualTo(command);
            assertThat(parsed.items()).hasSize(6_363)
                    .containsExactlyElementsOf(service.parse(explicit, odds))
                    .allSatisfy(item -> assertThat(item.play()).isEqualTo("四定位"));
            assertThat(parsed.items().stream().map(LotteryBettingService.ParsedBet::amount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("636.3");
            var preview = service.previewQuickPickInput(command);
            assertThat(preview.content()).isEqualTo(command);
            assertThat(preview.unitAmount()).isEqualByComparingTo("0.1");
            assertThat(preview.items()).isEqualTo(quickPickSelections(parsed.items()));
        });
        assertThatThrownBy(() -> service.parse(command.replace("除大大大小", ""), odds))
                .hasMessageContaining("无法识别");
    }

    @Test
    void completesThreeFixedSlotsRequiredByPositionalSumAndAcceptsTerminalAmountPoint() {
        String prefix = "千1473690三定取十个合1479360除三重三兄弟各";
        String command = prefix + "10.";
        List<LotteryBettingService.ParsedBet> expected = service.parse(
                "千1473690十0123456789个0123456789三定取十个合1479360除三重三兄弟各10", odds);

        assertThat(service.parseCommands(command, odds)).singleElement().satisfies(parsed -> {
            assertThat(parsed.content()).isEqualTo(command);
            assertThat(parsed.items()).hasSize(461).containsExactlyElementsOf(expected);
        });
        assertThat(service.parse(prefix + "10", odds)).containsExactlyElementsOf(expected);
        var preview = service.previewQuickPickInput(command);
        assertThat(preview.content()).isEqualTo(command);
        assertThat(preview.unitAmount()).isEqualByComparingTo("10");
        assertThat(preview.items()).isEqualTo(quickPickSelections(expected));
        assertThatThrownBy(() -> service.parse(prefix + "10.2.", odds)).hasMessageContaining("无法识别");
        String duplicated = prefix + "10." + prefix + "11";
        assertThatThrownBy(() -> service.parseRoomCommands(duplicated, odds, bet -> true)).hasMessageContaining("无法识别");
        assertThatThrownBy(() -> service.previewQuickPickInput(prefix + "10" + prefix + "11"))
                .hasMessageContaining("无法识别");
        assertThat(service.parse(prefix + "10.\n" + prefix + "10.", odds)).hasSize(922);
    }

    @Test
    void acceptsScopedSiblingAliasAfterReversePositionAndPairBases() {
        Map<String, Integer> commands = Map.of(
                "122344556789倒四定取兄弟除三重除四重各0.1", 3294,
                "1234567890千百十除三重取兄弟各1", 480,
                "千1473690四定取十个合1473690两数合378取兄弟各0.1", 3234,
                "三定配023945配056718千百合123459678千百十合12345678两数合0246除三重取兄弟值5值22各0.1", 220,
                "配0134配5689四定取千百十个合0123456789两数合0246三数合234567含345678取兄弟取对数各0.1", 3072);

        commands.forEach((command, count) -> {
            var room = service.parseRoomCommands(command, odds, bet -> true);
            assertThat(room.rejected()).isEmpty();
            assertThat(room.accepted()).singleElement().satisfies(parsed -> {
                assertThat(parsed.content()).isEqualTo(command);
                assertThat(parsed.items()).hasSize(count).containsExactlyElementsOf(
                        service.parse(command.replace("取兄弟", "取两兄弟"), odds));
            });
        });
    }

    @Test
    void keepsLegacyPairExclusionsAndOriginalReceiptText() {
        String closingPair = "123405配567489配除值18除两双重除三重除四兄弟两数合0258三数合01789"
                + "含245680除双单双双除对数19除三兄弟2除0千各0.1";
        String fourFixed = "四定012945678千123450789百配123460配0345679千百合123456789"
                + "千百十合023456789千百十个合21345678两数合0246三数合3579除三重除大大大小除对数468取对数各0.1";
        Map<String, List<LotteryBettingService.ParsedBet>> cases = Map.of(
                closingPair, service.parse(closingPair.replace("除三兄弟2除0千", "除三兄弟除0千"), odds),
                fourFixed, service.parse(fourFixed.replace("除对数468取对数", "除对数468"), odds));
        assertThat(cases.get(closingPair)).hasSize(4_658);
        assertThat(cases.get(fourFixed)).hasSize(3_946);

        cases.forEach((command, expected) -> {
            var room = service.parseRoomCommands(command, odds, bet -> true);
            assertThat(room.rejected()).isEmpty();
            assertThat(room.accepted()).singleElement().satisfies(parsed -> {
                assertThat(parsed.content()).isEqualTo(command);
                assertThat(parsed.items()).containsExactlyElementsOf(expected);
            });
            assertThat(service.completeCommandsForReceipt(command)).isEqualTo(command);
            assertThat(service.previewQuickPickInput(command).items()).isEqualTo(quickPickSelections(expected));
        });
    }

    @Test
    void previewsOnlyAcceptedCommandsWhenTrailingReverseIsMissingItsAmount() {
        String valid = "1234560全倒各1";
        String incomplete = "3457689全倒各";
        String command = valid + "\n" + incomplete;
        List<LotteryBettingService.ParsedBet> expected = service.parse(valid, odds);
        assertThat(expected).hasSize(840);

        var room = service.parseRoomCommands(command, odds, bet -> true);
        assertThat(room.accepted()).extracting(LotteryBettingService.ParsedCommand::content).containsExactly(valid);
        assertThat(room.rejected()).extracting(LotteryBettingService.RejectedCommand::content).containsExactly(incomplete);
        var preview = service.previewQuickPickInput(command);
        assertThat(preview.content()).isEqualTo(command);
        assertThat(preview.items()).isEqualTo(quickPickSelections(expected));
        assertThatThrownBy(() -> service.previewQuickPickInput(incomplete)).hasMessageContaining("无法识别");
    }

    @Test
    void rejectsMalformedFixedSyntaxWithoutDroppingOtherRoomCommands() {
        String fourFixedFilters = "配123460配0345679千百合123456789千百十合023456789"
                + "千百十个合013456789二数合0246三数合0123456除三重除大小小小除对数468各0.2";
        List<String> invalid = List.of(
                "千1473690四定定取十个合1473690除三重三兄弟各0.1",
                "千1473690个三定取十个合1473690除三重三兄弟各14.7",
                "三定配023945配056718千百合123459678千百十合12345678两数合0246三数合0123456除三重除双双重除三兄弟值5值22各0.1",
                "三定配023945配056718千百合123459678千百十合12345678两数合0246除三重除双双重除三兄弟值5值22各0.1",
                "三定千百十除三重除三兄弟各1",
                "445522千百十个各1",
                "四定千012345678" + fourFixedFilters,
                "千1470369十个合1470369除三重除三兄弟各3",
                "1470369千十个合1470369除三重除三兄弟各3",
                "千百十尾合712345689千百十合017345689百十个合1234567890二数合0258三数合56789除对数27取值10-28除15值四定各0.1");
        for (String command : invalid) {
            assertThatThrownBy(() -> service.parseRoomCommands(command, odds, bet -> true)).hasMessageContaining("无法识别");
            assertThatThrownBy(() -> service.previewQuickPickInput(command)).hasMessageContaining("无法识别");
        }

        String valid = "1234各0.1";
        var mixed = service.parseRoomCommands(valid + "\n" + String.join("\n", invalid) + "\n" + valid, odds, bet -> true);
        assertThat(mixed.accepted()).extracting(LotteryBettingService.ParsedCommand::content).containsExactly(valid, valid);
        assertThat(mixed.rejected()).extracting(LotteryBettingService.RejectedCommand::content).containsExactlyElementsOf(invalid);
        assertThat(service.parse("四定012345678千" + fourFixedFilters, odds)).hasSize(5_617);
        assertThat(service.parse("千1473690三定取十个合1473690除三重三兄弟各0.1", odds)).hasSize(461);
        assertThat(service.parse("445522倒四定各1", odds)).isNotEmpty();
    }

    @Test
    void acceptsSiblingShorthandForSharedPositionPoolsAndExplicitPositiveSums() {
        String prefix = "千百十个9214567803千百十个合140258369千合472580369两数合";
        String suffix = "三数合3456含1256取兄弟除四重除两双重除三重除对数168除大单单单各0.8";
        String first = prefix + "09" + suffix;
        String second = prefix + "12" + suffix;
        String paired = "配0235配12678四定取两数合0246三数合0147取兄弟各0.5";
        Map<String, Integer> counts = Map.of(first, 3_027, second, 2_976, paired, 5_260);

        counts.forEach((command, count) -> {
            List<LotteryBettingService.ParsedBet> expected = service.parse(command.replace("取兄弟", "取两兄弟"), odds);
            assertThat(expected).hasSize(count);
            var room = service.parseRoomCommands(command, odds, bet -> true);
            assertThat(room.rejected()).isEmpty();
            assertThat(room.accepted()).singleElement().satisfies(parsed -> {
                assertThat(parsed.content()).isEqualTo(command);
                assertThat(parsed.items()).containsExactlyElementsOf(expected);
            });
            assertThat(service.previewQuickPickInput(command).items()).isEqualTo(quickPickSelections(expected));
        });

        String combined = first + "\n" + second;
        var room = service.parseRoomCommands(combined, odds, bet -> true);
        assertThat(room.accepted()).extracting(LotteryBettingService.ParsedCommand::content).containsExactly(first, second);
        assertThat(room.accepted()).flatExtracting(LotteryBettingService.ParsedCommand::items).hasSize(6_003);
        assertThat(service.previewQuickPickInput(combined).items()).hasSize(6_003);
        assertThat(service.completeCommandsForReceipt(combined)).isEqualTo(combined);
    }

    @Test
    void keepsSharedCurrentAndReverseSuffixesInSeparateGroups() {
        String reverseSuffix = "倒三定各0.1";
        List<String> reversePools = List.of("23689", "26789", "36789", "23678", "25689", "35689",
                "23589", "34589", "35789", "23568", "34689");
        String command = "25666\n34689三现各2\n" + String.join("\n", reversePools) + reverseSuffix;
        List<String> expanded = new java.util.ArrayList<>(List.of("25666三现各2", "34689三现各2"));
        reversePools.forEach(pool -> expanded.add(pool + reverseSuffix));
        List<LotteryBettingService.ParsedBet> expected = expanded.stream()
                .flatMap(part -> service.parse(part, odds).stream()).toList();

        var room = service.parseRoomCommands(command, odds, bet -> true);
        assertThat(room.rejected()).isEmpty();
        assertThat(room.accepted()).extracting(LotteryBettingService.ParsedCommand::content).containsExactlyElementsOf(expanded);
        assertThat(room.accepted()).flatExtracting(LotteryBettingService.ParsedCommand::items)
                .hasSize(2_654).containsExactlyElementsOf(expected);
        assertThat(expected.stream().map(LotteryBettingService.ParsedBet::amount).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("292.0");
        assertThat(service.previewQuickPickInput(command).items()).isEqualTo(quickPickSelections(expected));
        assertThat(service.completeCommandsForReceipt(command)).isEqualTo(String.join("\n", expanded));
        assertThat(service.splitCommandsForDisplay("25666\n25666\n34689三现各2"))
                .containsExactly("25666三现各2", "25666三现各2", "34689三现各2");
    }

    @Test
    void acceptsSiblingAliasForFilterOnlyFourFixedWithPositionSums() {
        String command = "千百合123456789千百十合023456789千百十个合013456789两数合0246"
                + "三数合0123456除三重除大大小小除对数468取兄弟各0.1";
        List<LotteryBettingService.ParsedBet> expected = service.parse(
                "四定" + command.replace("取兄弟", "取两兄弟"), odds);

        var room = service.parseRoomCommands(command, odds, bet -> true);
        assertThat(room.rejected()).isEmpty();
        assertThat(room.accepted()).singleElement().satisfies(parsed -> {
            assertThat(parsed.content()).isEqualTo(command);
            assertThat(parsed.items()).hasSize(4694).containsExactlyElementsOf(expected);
        });
        assertThat(service.completeCommandsForReceipt(command)).isEqualTo(command);
        assertThat(service.previewQuickPickInput(command).items()).isEqualTo(quickPickSelections(expected));
    }

    @Test
    void infersFourFixedForLeadingPairPoolsWithFourPositionEvidence() {
        String pair = "配123460配0345679";
        String filters = "千百合123456789千百十合023456789千百十个合013456789两数合0246"
                + "三数合0123456除三重除大大小小除对数468取兄弟各0.1";
        assertThat(service.parse(pair + filters, odds)).hasSize(4566)
                .containsExactlyElementsOf(service.parse(pair + "四定" + filters.replace("取兄弟", "取两兄弟"), odds));

        String excludePair = "除配2配2";
        String excludeFilters = "两数合1470三数合723456取百个合329567840取百十个合817246309取十个合14756807293"
                + "除百9除对数250除大双单小含123456除小双双单各0.1";
        List<LotteryBettingService.ParsedBet> expected = service.parse(excludePair + "四定" + excludeFilters, odds);
        assertThat(service.parse(excludePair + excludeFilters, odds)).hasSize(5150)
                .containsExactlyElementsOf(expected);
        assertThat(service.previewQuickPickInput(excludePair + excludeFilters).items())
                .isEqualTo(quickPickSelections(expected));
    }

    @Test
    void acceptsSpacedPositionCodeReverseCurrentAndExcludedNumberSum() {
        assertThat(service.parse("X58 X各300", odds)).containsExactlyElementsOf(service.parse("X58X各300", odds));
        assertThat(service.parse("969 X各100", odds)).containsExactlyElementsOf(service.parse("969X各100", odds));
        assertThat(service.parse("1257倒三现各100", odds)).hasSize(4)
                .containsExactlyElementsOf(service.parse("1257三现各100", odds));

        String filters = "除值18除两数合0258三数合01789含245680除双单双双除对数19除小小大小取两兄弟各0.1";
        assertThat(service.parse(filters, odds)).hasSize(170)
                .containsExactlyElementsOf(service.parse("四定" + filters, odds));
    }

    @Test
    void expandsGroupedReverseSuffixesAndSharesOnlyFourDigitSlashAmounts() {
        String filteredSuffix = "倒四定除两双重除三重除三兄弟各0.5";
        Map<String, List<String>> cases = Map.of(
                "0078，0778，0788倒四定各1.2",
                List.of("0078倒四定各1.2", "0778倒四定各1.2", "0788倒四定各1.2"),
                "11223344\n0066779988" + filteredSuffix,
                List.of("11223344" + filteredSuffix, "0066779988" + filteredSuffix),
                "1688\n1688/30", List.of("1688各30", "1688/30"),
                "9994\n9449\n4999/30", List.of("9994各30", "9449各30", "4999/30"));

        cases.forEach((command, expanded) -> {
            List<LotteryBettingService.ParsedBet> expected = expanded.stream()
                    .flatMap(item -> service.parse(item, odds).stream()).toList();
            var room = service.parseRoomCommands(command, odds, bet -> true);
            assertThat(room.rejected()).isEmpty();
            assertThat(room.accepted()).extracting(LotteryBettingService.ParsedCommand::content)
                    .containsExactlyElementsOf(expanded);
            assertThat(room.accepted().stream().flatMap(item -> item.items().stream()).toList())
                    .containsExactlyElementsOf(expected);
            assertThat(service.previewQuickPickInput(command).items()).isEqualTo(quickPickSelections(expected));
            assertThat(service.completeCommandsForReceipt(command)).isEqualTo(String.join("\n", expanded));
        });
    }

    @Test
    void rejectsZeroPaddedImplicitFullReverseAmountAndKeepsValidSiblingCommands() {
        String invalid = "1234560全倒各02";
        String valid = "1237890全倒各2\n3456789全倒各2";
        String command = invalid + "\n" + valid;
        var room = service.parseRoomCommands(command, odds, bet -> true);

        assertThat(room.rejected()).extracting(LotteryBettingService.RejectedCommand::content)
                .containsExactly(invalid);
        assertThat(room.accepted().stream().mapToInt(item -> item.items().size()).sum()).isEqualTo(1680);
        assertThat(service.previewQuickPickInput(command).items())
                .isEqualTo(quickPickSelections(service.parse(valid, odds)));
        assertThatThrownBy(() -> service.parse(invalid, odds)).hasMessageContaining("无法识别");
        assertThat(service.parse("01234全倒各0.2", odds)).hasSize(120);
        assertThat(service.parse("四定取两兄弟取对数各01", odds)).hasSize(3480);
    }

    @Test
    void matchesReferenceCountsForCompoundContainsAndBrotherFilters() {
        String content = "四定两数合127三数合3456千百十个合1234567890除含7取两兄弟除三兄弟各0.1"
                + "四定两数合127三数合3456千百十个合1234567890除含3取两兄弟除三兄弟各0.1"
                + "四定两数合127三数合3456千百十个合1234567890除含6取两兄弟除三兄弟各0.1";

        List<LotteryBettingService.ParsedCommand> commands = service.parseCommands(content, odds);

        assertThat(commands).hasSize(3);
        assertThat(commands.stream().mapToInt(command -> command.items().size()).sum()).isEqualTo(7_688);
    }

    @Test
    void infersFourFixedForCompoundSumAndExcludedContainsFilters() {
        String content = "两数合356三数合7890千百十个合1234567890除含7除三兄弟各0.1"
                + "两数合356三数合7890千百十个合1234567890除含3除三兄弟各0.1"
                + "两数合356三数合7890千百十个合1234567890除含6除三兄弟各0.1";

        List<LotteryBettingService.ParsedCommand> commands = service.parseCommands(content, odds);

        assertThat(commands).hasSize(3);
        assertThat(commands.stream().mapToInt(command -> command.items().size()).sum()).isEqualTo(12_498);
        assertThat(commands.stream().flatMap(command -> command.items().stream()))
                .allSatisfy(item -> assertThat(item.play()).isEqualTo("四定位"));
    }

    @Test
    void matchesReferenceCountForHeadBrotherAndAllLargeFilters() {
        String command = "两数合127三数合3456千百十个合1234567890"
                + "除1头取两兄弟除全大各0.3";

        assertThat(service.parse(command, odds)).hasSize(4_667)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.3");
                });
    }

    @Test
    void matchesReferenceCountForLeadingSharedPositionPool() {
        String command = "千百十个1234567890两数合127三数合3456"
                + "千百十个合1234567890除1头取两兄弟各0.3";

        assertThat(service.parse(command, odds)).hasSize(5_474)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.3");
                });
    }

    @Test
    void supportsModeFirstSingleRotatedPoolWithCompoundFilters() {
        String command = "四定配1368两数合0682三数合78901含26480"
                + "除对数27除小大小小取值10值27各0.1";

        assertThat(service.parse(command, odds)).hasSize(5_754)
                .allSatisfy(item -> {
                    assertThat(item.play()).isEqualTo("四定位");
                    assertThat(item.amount()).isEqualByComparingTo("0.1");
                    assertThat(item.selection().chars()
                            .anyMatch(digit -> "1368".indexOf(digit) >= 0)).isTrue();
                });
    }

    @Test
    void rejectsReferenceRoomMalformedStructuralTokens() {
        List<String> malformed = List.of(
                "1680各003",
                "头百合2468各200",
                "129头15各50",
                "459千3456四定各0.5",
                "四定取配53478配03489三重两双重除对数27各0.1",
                "千百十个01385769千百十个除四兄弟各0.1",
                "除千1470百2589十3691个2584四定除三兄弟兄弟各0.1",
                "四定千百合234567860除四重大除两双重各0.3",
                "1111各0.99",
                "0011122233344455566677788899倒配13456789配2345678四定"
                        + "两数合2345671三数合345678取值8-36含234679除单单大单取兄弟除四兄弟各.1",
                "123456789千021456789百01238479十012345679个。含01349千十合012345789"
                        + "千个合123456789百十合012456789除三重除两双重取值5值30除三兄弟取两兄弟各0.1"
                        + "123456789千021456789百01238479十012345679个。含01349千十合012345789"
                        + "千个合123456789百十合012456789除三重除两双重取值5值30除三兄弟各0.1",
                "千百十个1234567890两数合123三数合12345含123除千9千百合120456789"
                        + "十个合123406789千百十个合123456709除四兄弟除三重除两双重取两兄弟各0.1",
                "23456780千1234567890百1234567890十除三重除对数两数合8460"
                        + "三数合2345678907各1",
                "923456780千1234567890百1234567890十三定除三重除对数两数合8460"
                        + "三数合2345678907各1",
                "923456780千1234567890百1234567890十除三重两数合8460三数合2345678907各1",
                "4376各0.57364各0.57364各0.57364各0.53746各0.53746各0.5"
                        + "4376各0.54376各0.57364各0.53647各0.57364各0.56437各0.5",
                "7750倒各.8\n0057倒各.8",
                "四定两数合028三数合12340取值9值28含34697除千5除两双重除三重"
                        + "取两兄弟除对数27除十8各0.5",
                "千123456970十230456789个239567810除三重除全单全双两数合23401"
                        + "三数合123457890各0.1",
                "01256789千百十02468除三重四重除四兄弟两双重各0.1",
                "除配0配0四定千百合123890567千百十个合1472580千合147250863"
                        + "两数合565含135三数合3456除三兄弟除两双重三重四重除对数357各0.5",
                "除配0配0四定千百合123890567千百十个合147580963两数合356除含1"
                        + "三数合3456三兄弟除两双重三重四重除对数357各0.3",
                "51497四定各1");

        malformed.forEach(command -> assertThat(catchThrowable(() -> service.parse(command, odds)))
                .as(command)
                .hasMessageContaining("无法识别"));
    }

    private OddDO odd(String code, String play, String rate) {
        OddDO odd = new OddDO();
        odd.setCode(code);
        odd.setPlay(play);
        odd.setItem("");
        odd.setRate(new BigDecimal(rate));
        odd.setMinLimit(new BigDecimal("0.1"));
        odd.setMaxLimit(new BigDecimal("10000"));
        odd.setStatus("启用");
        return odd;
    }
}
