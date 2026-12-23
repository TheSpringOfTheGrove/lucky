package com.hnz.luck5.module.lottery.dal.dataobject;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("lucky5_martingale_plan")
@Data
@EqualsAndHashCode(callSuper = true)
public class MartingalePlanDO extends LotteryUserBaseDO {

    @TableId(type = IdType.INPUT)
    private String id;
    private String memberId;
    private String channel;
    private String content;
    private String selectionHash;
    private String selectionSnapshot;
    private BigDecimal baseAmount;
    private Integer itemCount;
    private String winPolicy;
    private Integer multiplier;
    private Integer maxExecutions;
    private String endPolicy;
    private Boolean simulationEnabled;
    private Integer simulationCount;
    private Integer simulationCompleted;
    private String amountsJson;
    private String status;
    private Integer currentStep;
    private Integer cycleExecuted;
    private Integer totalExecuted;
    private String reason;
    private Integer version;
    private LocalDateTime startedAt;
    private LocalDateTime stoppedAt;

}
