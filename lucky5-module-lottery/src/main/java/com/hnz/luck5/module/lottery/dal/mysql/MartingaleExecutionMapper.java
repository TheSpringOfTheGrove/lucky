package com.hnz.luck5.module.lottery.dal.mysql;

import com.hnz.luck5.framework.mybatis.core.mapper.BaseMapperX;
import com.hnz.luck5.module.lottery.dal.dataobject.MartingaleExecutionDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface MartingaleExecutionMapper extends BaseMapperX<MartingaleExecutionDO> {

    @Select("""
            SELECT DISTINCT p.tenant_id AS tenantId, p.user_id AS userId, i.period AS period
            FROM lucky5_martingale_plan p
            JOIN lucky5_issue i ON i.tenant_id = p.tenant_id AND i.user_id = p.user_id
                AND i.status = 'OPEN' AND i.opened_at IS NOT NULL AND i.deleted = b'0'
            WHERE p.status = 'RUNNING' AND p.deleted = b'0'
                AND NOT EXISTS (SELECT 1 FROM lucky5_martingale_execution e
                    WHERE e.tenant_id = p.tenant_id AND e.user_id = p.user_id
                        AND e.plan_id = p.id AND e.period = i.period AND e.deleted = b'0')
            ORDER BY i.period DESC LIMIT 100
            """)
    List<Map<String, Object>> selectMissingOpenScopes();
}
