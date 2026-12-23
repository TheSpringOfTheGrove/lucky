package com.hnz.luck5.module.lottery.dal.dataobject;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("lucky5_martingale_execution")
@Data
@EqualsAndHashCode(callSuper = true)
public class MartingaleExecutionDO extends LotteryUserBaseDO {

    @TableId(type = IdType.INPUT)
    private String id;
    private String planId;
    private String memberId;
    private String period;
    private Boolean simulation;
    private Integer stepNo;
    private BigDecimal perBetAmount;
    private BigDecimal totalAmount;
    private String content;
    private String status;
    private String orderId;
    private String outcome;
    private String error;
    private LocalDateTime nextAttemptAt;
    private LocalDateTime completedAt;

}
