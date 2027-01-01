package com.hnz.luck5.module.lottery.controller.app.vo;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

public final class LotteryRoomReqVO {

    private LotteryRoomReqVO() {
    }

    @Data
    public static class Credential {
        @NotNull
        private Long tenantId;
        @NotBlank
        @Size(max = 100)
        private String openId;
        @Pattern(regexp = "GROUP|PRIVATE")
        private String roomMode;
        private String fp;
    }

    @Data
    public static class Bet extends Credential {
        @NotBlank
        @Size(max = 40)
        private String period;
        @NotBlank
        @Size(max = 2000)
        private String content;
        @Size(max = 100)
        private String externalId;
        /** Milliseconds since epoch when the member pressed send. */
        private Long sentAt;
    }

    @Data
    public static class PreviewBet extends Credential {
        @NotBlank
        @Size(max = 2000)
        private String content;
    }

    @Data
    public static class DrawPushEndpoint extends Credential {
        @NotBlank
        @Size(max = 1600)
        private String endpoint;
    }

    @Data
    public static class DrawPushSubscription extends DrawPushEndpoint {
        @NotBlank
        @Size(max = 100)
        private String p256dh;
        @NotBlank
        @Size(max = 32)
        private String auth;
    }

    @Data
    public static class Message extends Credential {
        @Size(max = 40)
        private String period;
        @NotBlank
        @Size(max = 2000)
        private String content;
        @Size(max = 100)
        private String externalId;
        /** Milliseconds since epoch when the member pressed send. */
        private Long sentAt;
    }

    @Data
    public static class MessageHistory extends Credential {
        @NotNull
        @Positive
        private Long beforeId;
    }

    @Data
    public static class BetReplies extends Credential {
        @NotNull
        @Size(min = 1, max = 5)
        private List<@NotNull @Positive Long> messageIds;
    }

    @Data
    public static class Amount extends Credential {
        @NotBlank
        private String type;
        @NotNull
        @DecimalMin("0.01")
        private BigDecimal amount;
        @Size(max = 200)
        private String remark;
    }

    @Data
    public static class MartingalePreview extends Credential {
        @NotBlank
        @Size(max = 3000)
        private String content;
    }

    @Data
    public static class MartingaleSave extends Credential {
        @Size(max = 64)
        private String id;
        @NotBlank
        @Size(max = 3000)
        private String content;
        @NotBlank
        @Pattern(regexp = "STOP|NEXT|RESET")
        private String winPolicy;
        @NotNull
        @Min(1)
        @Max(5)
        private Integer multiplier;
        /** 0 means unlimited; otherwise the first execution is included in this count. */
        @NotNull
        @Min(0)
        @Max(10)
        private Integer maxExecutions;
        @NotBlank
        @Pattern(regexp = "STOP|RESET")
        private String endPolicy;
        @NotNull
        private Boolean simulationEnabled;
        @NotNull
        @Min(1)
        @Max(10)
        private Integer simulationCount;
        @Size(max = 10)
        private List<@NotNull @DecimalMin("0.01") BigDecimal> amounts;
    }

    @Data
    public static class MartingaleControl extends Credential {
        @NotBlank
        @Pattern(regexp = "START|PAUSE|RESUME|STOP")
        private String action;
    }
}
