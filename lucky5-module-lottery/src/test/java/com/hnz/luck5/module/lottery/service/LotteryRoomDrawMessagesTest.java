package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hnz.luck5.module.lottery.controller.admin.vo.LotteryReqVO;
import com.hnz.luck5.module.lottery.dal.dataobject.DrawDO;
import com.hnz.luck5.module.lottery.dal.dataobject.LotteryConfigDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MessageDO;
import com.hnz.luck5.module.lottery.dal.mysql.DrawMapper;
import com.hnz.luck5.module.lottery.dal.mysql.IssueMapper;
import com.hnz.luck5.module.lottery.dal.mysql.LotteryConfigMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MemberMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MessageMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LotteryRoomDrawMessagesTest {
    private LotteryServiceImpl service;
    private MessageMapper mapper;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), MessageDO.class);
        service = new LotteryServiceImpl();
        mapper = mock(MessageMapper.class);
        ReflectionTestUtils.setField(service, "messageMapper", mapper);
        ReflectionTestUtils.setField(service, "robotReplyTemplate", new LotteryRobotReplyTemplate());
    }

    @Test
    void preservesSavedDrawWhenOneHundredBetMessagesFillTheChatWindow() {
        List<MessageDO> chat = IntStream.range(1, 101).mapToObj(index -> message((long) index, "BET")).toList();
        MessageDO saved = message(0L, "DRAW_RESULT");
        saved.setDrawImage("<svg>immutable historical image</svg>");
        when(mapper.selectList(any())).thenReturn(List.of(saved));

        List<MessageDO> result = ReflectionTestUtils.invokeMethod(service, "withRecentRoomDrawMessages",
                7L, chat, List.of(draw("20260928238", true)));

        assertThat(result).hasSize(101).contains(saved).containsAll(chat);
        assertThat(saved.getDrawImage()).isEqualTo("<svg>immutable historical image</svg>");
        verify(mapper, never()).insert(any(MessageDO.class));
    }

    @Test
    void keepsAnExistingDrawOnceWithoutAnotherReadOrSyntheticMessage() {
        MessageDO saved = message(1L, "DRAW_RESULT");
        List<MessageDO> original = List.of(saved);
        List<MessageDO> result = ReflectionTestUtils.invokeMethod(service, "withRecentRoomDrawMessages",
                7L, original, List.of(draw("20260928238", true)));
        assertThat(result).isSameAs(original);
        verifyNoInteractions(mapper);
    }

    @Test
    void doesNotPublishCandidatesOrUnsettledDraws() {
        List<MessageDO> original = List.of();
        List<MessageDO> result = ReflectionTestUtils.invokeMethod(service, "withRecentRoomDrawMessages",
                7L, original, List.of(draw("20260928238", false)));
        assertThat(result).isSameAs(original);
        verifyNoInteractions(mapper);
    }

    @ParameterizedTest
    @CsvSource({"0, false", "1, true", "2, true"})
    void publishesAndResendsDrawImagesUsingTheOwnersPlayMode(int playType, boolean showDragonTiger) {
        LotteryConfigDO config = new LotteryConfigDO();
        config.setUserId(7L);
        config.setPlayType(playType);
        LotteryConfigMapper configs = mock(LotteryConfigMapper.class);
        when(configs.selectOne(any())).thenReturn(config);

        DrawDO draw = draw("20260928238", true);
        draw.setResult("0,1,2,8,0");
        DrawMapper draws = mock(DrawMapper.class);
        when(draws.selectList(any())).thenReturn(List.of(draw));
        ReflectionTestUtils.setField(service, "lotteryConfigMapper", configs);
        ReflectionTestUtils.setField(service, "drawMapper", draws);
        ReflectionTestUtils.setField(service, "issueMapper", mock(IssueMapper.class));
        ReflectionTestUtils.setField(service, "drawVerificationService", new LotteryDrawVerificationService());
        ReflectionTestUtils.setField(service, "drawHistoryImageRenderer", new LotteryDrawHistoryImageRenderer());
        ReflectionTestUtils.setField(service, "bettingService", new LotteryBettingService());

        ReflectionTestUtils.invokeMethod(service, "publishDrawResultMessage", 7L, draw);
        ArgumentCaptor<MessageDO> published = ArgumentCaptor.forClass(MessageDO.class);
        verify(mapper).insert(published.capture());
        MessageDO savedDraw = published.getValue();
        String originalImage = savedDraw.getDrawImage();
        assertThat(savedDraw.getUserId()).isEqualTo(7L);
        assertThat(originalImage.contains(">琥</text>")).isEqualTo(showDragonTiger);

        config.setPlayType(showDragonTiger ? 0 : 2);
        when(mapper.selectOne(any())).thenReturn(savedDraw);
        MemberDO member = new MemberDO();
        member.setId("M-1");
        member.setName("玩家");
        member.setUserId(7L);
        MemberMapper members = mock(MemberMapper.class);
        when(members.selectById("M-1")).thenReturn(member);
        ReflectionTestUtils.setField(service, "memberMapper", members);
        ReflectionTestUtils.setField(service, "roomMessagePolicy", new LotteryRoomMessagePolicy());
        LotteryReqVO.IncomingMessage request = new LotteryReqVO.IncomingMessage();
        request.setMemberId("M-1");
        request.setContent("奖");
        request.setChannel("网页群");

        Map<String, Object> response = ReflectionTestUtils.invokeMethod(service, "processIncomingMessageInternal",
                request, "玩家");
        String encoded = response.get("drawImage").toString();
        String resentImage = new String(Base64.getDecoder().decode(encoded.substring(encoded.indexOf(',') + 1)),
                StandardCharsets.UTF_8);
        assertThat(resentImage.contains(">琥</text>")).isEqualTo(!showDragonTiger);
        assertThat(resentImage).contains(">238</text>", ">19:50</text>");
        assertThat(savedDraw.getDrawImage()).isEqualTo(originalImage);
    }

    @Test
    void missingDrawQueryIsOwnerScopedCanonicalAndBounded() {
        LambdaQueryWrapper<MessageDO> query = ReflectionTestUtils.invokeMethod(service,
                "recentRoomDrawMessageQuery", 7L, List.of("20260928238", "20260928237"));
        assertThat(query.getSqlSegment()).contains("user_id =", "command_type =", "external_id IN", "LIMIT 20");
        assertThat(query.getParamNameValuePairs().values())
                .contains(7L, "DRAW_RESULT", "draw-result:20260928238", "draw-result:20260928237");
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(service, "recentRoomDrawMessageQuery",
                7L, List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(service, "recentRoomDrawMessageQuery",
                7L, IntStream.range(0, 21).mapToObj(String::valueOf).toList()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void groupHistoryIncludesAllOwnerMessagesIncludingAutomaticProxyFunding() {
        LambdaQueryWrapper<MessageDO> query = ReflectionTestUtils.invokeMethod(service,
                "sharedRoomMessageQuery", 7L, 123L);

        assertThat(query.getSqlSegment()).contains("user_id =", "channel =", "id <", "LIMIT 100")
                .doesNotContain("command_type", "message_type", "external_id");
        assertThat(query.getParamNameValuePairs().values())
                .containsExactlyInAnyOrder(7L, "网页群", 123L);
    }

    @Test
    void anotherGroupMemberCanSeeAllPlayerRepliesIncludingTransfersAndRejections() {
        MemberDO viewer = new MemberDO();
        viewer.setId("viewer");
        viewer.setName("viewer");
        for (String command : List.of("BALANCE", "FLOW", "PROFIT_LOSS", "FLOW_REBATE", "AMOUNT_HISTORY",
                "DEPOSIT_REQUEST", "WITHDRAW_REQUEST", "AMOUNT_REJECTED", "FOLLOW", "FOLLOW_STOP",
                "CANCEL_CURRENT", "DRAW_REQUEST")) {
            MessageDO query = message(42L, command);
            query.setMemberId("sender");
            query.setMember("sender");
            query.setContent("查余额");
            query.setReply("@sender\n查询结果");

            Map<String, Object> result = ReflectionTestUtils.invokeMethod(service, "roomMessageMap",
                    query, viewer, Map.of(), Map.of());

            assertThat(result.get("own")).isEqualTo(false);
            assertThat(result.get("reply")).isEqualTo("@sender\n查询结果");
        }
        MessageDO proxyFunding = message(43L, "DEPOSIT_REQUEST");
        proxyFunding.setMemberId("proxy");
        proxyFunding.setMessageType("AUTO_PROXY");
        proxyFunding.setReply("@proxy\n上分：100\n目前：500");
        Map<String, Object> publicFunding = ReflectionTestUtils.invokeMethod(service, "roomMessageMap",
                proxyFunding, viewer, Map.of(), Map.of());
        assertThat(publicFunding).containsEntry("own", false)
                .containsEntry("reply", "@proxy\n上分：100\n目前：500");
    }

    @Test
    void publishesOneGreetingAfterTheLastDailyDraw() {
        MessageDO existing = message(60L, "DAILY_CLOSING_GREETING");
        existing.setExternalId("daily-closing-greeting:20261110060");
        when(mapper.selectOne(any())).thenReturn(null, existing);
        LocalDateTime drawTime = LocalDateTime.of(2026, 11, 10, 5, 0, 12);

        ReflectionTestUtils.invokeMethod(service, "publishDailyClosingGreetingIfMissing",
                7L, "20261110060", drawTime);
        ReflectionTestUtils.invokeMethod(service, "publishDailyClosingGreetingIfMissing",
                7L, "20261110060", drawTime);
        ReflectionTestUtils.invokeMethod(service, "publishDailyClosingGreetingIfMissing",
                7L, "20261110059", drawTime);

        ArgumentCaptor<MessageDO> capture = ArgumentCaptor.forClass(MessageDO.class);
        verify(mapper, times(1)).insert(capture.capture());
        MessageDO greeting = capture.getValue();
        assertThat(greeting.getUserId()).isEqualTo(7L);
        assertThat(greeting.getPeriod()).isEqualTo("20261110060");
        assertThat(greeting.getCommandType()).isEqualTo("DAILY_CLOSING_GREETING");
        assertThat(greeting.getExternalId()).isEqualTo("daily-closing-greeting:20261110060");
        assertThat(greeting.getReply()).isEqualTo("^^睡觉了！晚安");
        assertThat(greeting.getCreateTime()).isEqualTo(drawTime.plusSeconds(1));
    }

    private MessageDO message(Long id, String command) {
        MessageDO message = new MessageDO();
        message.setId(id);
        message.setCommandType(command);
        message.setPeriod("20260928238");
        message.setCreateTime(LocalDateTime.of(2026, 9, 28, 19, 50).plusSeconds(id));
        return message;
    }

    private DrawDO draw(String period, boolean settled) {
        DrawDO draw = new DrawDO();
        draw.setPeriod(period);
        if (settled) draw.setSettledAt(LocalDateTime.of(2026, 9, 28, 19, 50));
        return draw;
    }
}
