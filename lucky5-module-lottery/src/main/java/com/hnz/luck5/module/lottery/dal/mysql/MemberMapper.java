package com.hnz.luck5.module.lottery.dal.mysql;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.hnz.luck5.framework.mybatis.core.mapper.BaseMapperX;
import com.hnz.luck5.module.lottery.dal.dataobject.MemberDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Mapper
public interface MemberMapper extends BaseMapperX<MemberDO> {

    /** Settlement must still be able to finish legacy orders whose member was logically deleted. */
    @InterceptorIgnore(tenantLine = "true")
    @Select("<script>SELECT * FROM lucky5_member WHERE tenant_id = #{tenantId} AND user_id = #{userId} " +
            "AND id IN <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "FOR UPDATE</script>")
    List<MemberDO> selectIncludingDeletedForUpdate(@Param("tenantId") Long tenantId,
                                                    @Param("userId") Long userId,
                                                    @Param("ids") Collection<String> ids);

    @InterceptorIgnore(tenantLine = "true")
    @Update("UPDATE lucky5_member SET balance = #{balance}, profit_loss = #{profitLoss}, version = #{nextVersion}, " +
            "update_time = CURRENT_TIMESTAMP(6) WHERE tenant_id = #{tenantId} AND user_id = #{userId} " +
            "AND id = #{id} AND version = #{version}")
    int updateSettlementIncludingDeleted(@Param("tenantId") Long tenantId,
                                         @Param("userId") Long userId,
                                         @Param("id") String id,
                                         @Param("version") Integer version,
                                         @Param("nextVersion") Integer nextVersion,
                                         @Param("balance") BigDecimal balance,
                                         @Param("profitLoss") BigDecimal profitLoss);

    @Select("""
            SELECT m.id AS member_id,
                   COALESCE(SUM(CASE
                       WHEN o.id IS NOT NULL AND o.status <> '已退码' THEN o.amount
                       ELSE 0
                   END), 0) AS total_bet,
                   COALESCE(SUM(CASE
                       WHEN o.status IN ('已中奖', '未中奖')
                           THEN COALESCE(o.win, 0) - o.amount
                       ELSE 0
                   END), 0) AS profit_loss
            FROM lucky5_member m
            LEFT JOIN lucky5_order o
              ON o.tenant_id = m.tenant_id
             AND o.user_id = m.user_id
             AND o.member_id = m.id
             AND o.deleted = 0
             AND o.create_time >= #{start}
             AND o.create_time < #{end}
             AND (m.flow_cleared_at IS NULL OR o.create_time >= m.flow_cleared_at)
            WHERE m.tenant_id = #{tenantId}
              AND m.user_id = #{userId}
              AND m.deleted = 0
            GROUP BY m.id
            """)
    List<Map<String, Object>> selectMemberStatistics(@Param("tenantId") Long tenantId,
                                                     @Param("userId") Long userId,
                                                     @Param("start") LocalDateTime start,
                                                     @Param("end") LocalDateTime end);
}

