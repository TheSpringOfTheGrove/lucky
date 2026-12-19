package com.hnz.luck5.module.lottery.service;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hnz.luck5.module.lottery.dal.dataobject.OddDO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LotteryOddsPersistenceTest {

    @BeforeAll
    static void initializeTableMetadata() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, "lottery-odds-persistence-test"),
                OddDO.class);
    }

    @Test
    void secondaryRateCanBeCleared() {
        TableInfo tableInfo = TableInfoHelper.getTableInfo(OddDO.class);

        assertThat(tableInfo.getFieldList()).filteredOn(field -> "secondaryRate".equals(field.getProperty()))
                .singleElement().extracting("updateStrategy").isEqualTo(FieldStrategy.ALWAYS);
    }
}
