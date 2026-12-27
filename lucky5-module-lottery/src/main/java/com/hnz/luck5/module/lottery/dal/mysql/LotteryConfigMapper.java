package com.hnz.luck5.module.lottery.dal.mysql;

import com.hnz.luck5.framework.mybatis.core.mapper.BaseMapperX;
import com.hnz.luck5.module.lottery.dal.dataobject.LotteryConfigDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface LotteryConfigMapper extends BaseMapperX<LotteryConfigDO> {

    @Select("SELECT id FROM lucky5_config WHERE tenant_id = #{tenantId} AND user_id = #{userId}"
            + " AND deleted = FALSE LIMIT 1 FOR UPDATE")
    Long lockActiveOwner(@Param("tenantId") Long tenantId, @Param("userId") Long userId);
}
