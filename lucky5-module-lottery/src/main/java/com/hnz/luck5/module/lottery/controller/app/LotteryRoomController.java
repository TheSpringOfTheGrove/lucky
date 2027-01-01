package com.hnz.luck5.module.lottery.controller.app;

import com.hnz.luck5.framework.common.pojo.CommonResult;
import com.hnz.luck5.framework.tenant.core.aop.TenantIgnore;
import com.hnz.luck5.module.lottery.controller.app.vo.LotteryRoomReqVO;
import com.hnz.luck5.module.lottery.service.LotteryDrawPushService;
import com.hnz.luck5.module.lottery.service.LotteryService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import static com.hnz.luck5.framework.common.pojo.CommonResult.success;

@Tag(name = "用户 APP - Lucky5 会员房间")
@RestController
@RequestMapping("/lottery/room")
@Validated
@TenantIgnore
@PermitAll
public class LotteryRoomController {

    @Resource
    private LotteryService lotteryService;

    @Resource
    private LotteryDrawPushService drawPushService;

    @GetMapping("/health")
    public CommonResult<String> health() {
        return success("ok");
    }

    @GetMapping("/session")
    public CommonResult<Map<String, Object>> getSession(@Valid LotteryRoomReqVO.Credential reqVO) {
        return success(lotteryService.getRoomSession(reqVO));
    }

    @GetMapping("/draw-state")
    public CommonResult<Map<String, Object>> getDrawState(@Valid LotteryRoomReqVO.Credential reqVO) {
        return success(lotteryService.getRoomDrawState(reqVO));
    }

    @GetMapping("/draw-push/key")
    public CommonResult<String> getDrawPushKey() {
        return success(drawPushService.publicKey());
    }

    @PostMapping("/draw-push/status")
    public CommonResult<Boolean> getDrawPushStatus(@Valid @RequestBody LotteryRoomReqVO.DrawPushEndpoint reqVO) {
        return success(lotteryService.getRoomDrawPushStatus(reqVO));
    }

    @PostMapping("/draw-push/subscribe")
    public CommonResult<Boolean> subscribeDrawPush(@Valid @RequestBody LotteryRoomReqVO.DrawPushSubscription reqVO) {
        lotteryService.subscribeRoomDrawPush(reqVO);
        return success(true);
    }

    @PostMapping("/draw-push/unsubscribe")
    public CommonResult<Boolean> unsubscribeDrawPush(@Valid @RequestBody LotteryRoomReqVO.DrawPushEndpoint reqVO) {
        lotteryService.unsubscribeRoomDrawPush(reqVO);
        return success(true);
    }

    @GetMapping("/messages/bet-replies")
    public CommonResult<List<Map<String, Object>>> getBetReplies(@Valid LotteryRoomReqVO.BetReplies reqVO) {
        return success(lotteryService.getRoomBetReplies(reqVO));
    }

    @GetMapping("/messages/history")
    public CommonResult<Map<String, Object>> getMessageHistory(@Valid LotteryRoomReqVO.MessageHistory reqVO) {
        return success(lotteryService.getRoomMessageHistory(reqVO));
    }

    @GetMapping(value = "/messages/{id}/draw-image", produces = "image/svg+xml")
    public ResponseEntity<byte[]> getDrawImage(@PathVariable Long id, @Valid LotteryRoomReqVO.Credential reqVO) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("image/svg+xml"))
                .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; sandbox")
                .body(lotteryService.getRoomDrawImage(reqVO, id).getBytes(StandardCharsets.UTF_8));
    }

    @PostMapping("/bets")
    public CommonResult<Map<String, Object>> placeBet(@Valid @RequestBody LotteryRoomReqVO.Bet reqVO) {
        return success(lotteryService.roomPlaceBet(reqVO));
    }

    @PostMapping("/bets/preview")
    public CommonResult<Map<String, Object>> previewBet(@Valid @RequestBody LotteryRoomReqVO.PreviewBet reqVO) {
        return success(lotteryService.previewRoomBet(reqVO));
    }

    @PostMapping("/messages")
    public CommonResult<Map<String, Object>> processMessage(@Valid @RequestBody LotteryRoomReqVO.Message reqVO) {
        return success(lotteryService.processRoomMessage(reqVO));
    }

    @PostMapping("/martingales/preview")
    public CommonResult<Map<String, Object>> previewMartingale(
            @Valid @RequestBody LotteryRoomReqVO.MartingalePreview reqVO) {
        return success(lotteryService.previewRoomMartingale(reqVO));
    }

    @PostMapping("/martingales")
    public CommonResult<Map<String, Object>> saveMartingale(
            @Valid @RequestBody LotteryRoomReqVO.MartingaleSave reqVO) {
        return success(lotteryService.saveRoomMartingale(reqVO));
    }

    @GetMapping("/martingales")
    public CommonResult<List<Map<String, Object>>> getMartingales(@Valid LotteryRoomReqVO.Credential reqVO) {
        return success(lotteryService.getRoomMartingales(reqVO));
    }

    @PostMapping("/martingales/{id}/control")
    public CommonResult<Map<String, Object>> controlMartingale(@PathVariable String id,
            @Valid @RequestBody LotteryRoomReqVO.MartingaleControl reqVO) {
        return success(lotteryService.controlRoomMartingale(id, reqVO));
    }

    @PostMapping("/martingales/{id}/delete")
    public CommonResult<Boolean> deleteMartingale(@PathVariable String id,
            @Valid @RequestBody LotteryRoomReqVO.Credential reqVO) {
        lotteryService.deleteRoomMartingale(id, reqVO);
        return success(true);
    }

    @PostMapping("/amount-requests")
    public CommonResult<Map<String, Object>> createAmountRequest(@Valid @RequestBody LotteryRoomReqVO.Amount reqVO) {
        return success(lotteryService.createRoomAmountRequest(reqVO));
    }

    @PostMapping("/orders/{id}/cancel")
    public CommonResult<Map<String, Object>> cancelOrder(@PathVariable String id, @Valid @RequestBody LotteryRoomReqVO.Credential reqVO) {
        return success(lotteryService.cancelRoomOrder(id, reqVO));
    }
}
