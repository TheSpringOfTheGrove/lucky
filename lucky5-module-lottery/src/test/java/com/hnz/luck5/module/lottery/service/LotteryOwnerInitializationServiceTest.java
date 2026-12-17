package com.hnz.luck5.module.lottery.service;

import com.hnz.luck5.framework.common.enums.CommonStatusEnum;
import com.hnz.luck5.module.lottery.dal.dataobject.ChimaConfigDO;
import com.hnz.luck5.module.lottery.dal.dataobject.IntegrationDO;
import com.hnz.luck5.module.lottery.dal.dataobject.LinkConfigDO;
import com.hnz.luck5.module.lottery.dal.dataobject.LotteryConfigDO;
import com.hnz.luck5.module.lottery.dal.dataobject.MarketConnectionDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OddDO;
import com.hnz.luck5.module.lottery.dal.dataobject.OwnerInitializationDO;
import com.hnz.luck5.module.lottery.dal.dataobject.QuickCommandDO;
import com.hnz.luck5.module.lottery.dal.dataobject.SwitchSettingDO;
import com.hnz.luck5.module.lottery.dal.dataobject.SystemStateDO;
import com.hnz.luck5.module.lottery.dal.mysql.ChimaConfigMapper;
import com.hnz.luck5.module.lottery.dal.mysql.IntegrationMapper;
import com.hnz.luck5.module.lottery.dal.mysql.LinkConfigMapper;
import com.hnz.luck5.module.lottery.dal.mysql.LotteryConfigMapper;
import com.hnz.luck5.module.lottery.dal.mysql.MarketConnectionMapper;
import com.hnz.luck5.module.lottery.dal.mysql.OddMapper;
import com.hnz.luck5.module.lottery.dal.mysql.OwnerInitializationMapper;
import com.hnz.luck5.module.lottery.dal.mysql.QuickCommandMapper;
import com.hnz.luck5.module.lottery.dal.mysql.SwitchSettingMapper;
import com.hnz.luck5.module.lottery.dal.mysql.SystemStateMapper;
import com.hnz.luck5.module.system.dal.dataobject.permission.RoleDO;
import com.hnz.luck5.module.system.service.permission.PermissionService;
import com.hnz.luck5.module.system.service.permission.RoleService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LotteryOwnerInitializationServiceTest {

    @Mock private LotteryConfigMapper lotteryConfigMapper;
    @Mock private SystemStateMapper systemStateMapper;
    @Mock private MarketConnectionMapper marketConnectionMapper;
    @Mock private LinkConfigMapper linkConfigMapper;
    @Mock private ChimaConfigMapper chimaConfigMapper;
    @Mock private SwitchSettingMapper switchSettingMapper;
    @Mock private IntegrationMapper integrationMapper;
    @Mock private OddMapper oddMapper;
    @Mock private QuickCommandMapper quickCommandMapper;
    @Mock private OwnerInitializationMapper ownerInitializationMapper;
    @Mock private LotteryAutoProxySeedService autoProxySeedService;
    @Mock private RoleService roleService;
    @Mock private PermissionService permissionService;

    @InjectMocks
    private LotteryOwnerInitializationService service;

    @Test
    void newOwnerSeedsBotsAndPresetsExactlyOnFirstAutomaticInitialization() {
        Long ownerId = 207L;
        LotteryOwnerInitializationService isolated = spy(service);
        doNothing().when(isolated).initializeCurrentTenant(1L, ownerId, "new-owner");
        when(ownerInitializationMapper.insertIfAbsent(1L, ownerId, "AUTO", ownerId, 3)).thenReturn(1, 0);

        assertThat(isolated.initializeAutomaticallyCurrentTenant(1L, ownerId, "new-owner")).isTrue();
        assertThat(isolated.initializeAutomaticallyCurrentTenant(1L, ownerId, "new-owner")).isFalse();

        verify(autoProxySeedService).seedCurrentTenant(1L, ownerId);
    }

    @Test
    void initializeCopiesSafeTemplatesAndKeepsPrivateFieldsEmpty() {
        Long tenantId = 1L;
        Long ownerId = 200L;
        RoleDO ownerRole = new RoleDO().setId(3L).setCode("crm_admin")
                .setStatus(CommonStatusEnum.ENABLE.getStatus());
        when(roleService.getRoleList()).thenReturn(List.of(ownerRole));

        LotteryConfigDO configTemplate = new LotteryConfigDO().setRoomName("模板房间")
                .setCloseTime("23:55").setSettleDelay(8)
                .setMinDeposit(new BigDecimal("100")).setMaxDeposit(new BigDecimal("50000"))
                .setAnnouncement("公告").setServiceUrl("https://service.example")
                .setChatUrl("https://chat.example").setUpstreamUrl("https://secret.example")
                .setUpstreamAccount("secret-account").setMarketPasswordEncrypted("secret-password")
                .setAlertValue(new BigDecimal("1000")).setBossMode(false).setPlayType(0).setUseProxy(true);
        when(lotteryConfigMapper.selectOne(any())).thenReturn(null, configTemplate);
        when(systemStateMapper.selectOne(any())).thenReturn(null);
        when(marketConnectionMapper.selectOne(any())).thenReturn(null);
        when(linkConfigMapper.selectOne(any())).thenReturn(null);
        when(chimaConfigMapper.selectOne(any())).thenReturn(null).thenReturn(null);

        SwitchSettingDO switchTemplate = new SwitchSettingDO().setSettingKey("pullEnable")
                .setLabel("网页群").setEnabled(true);
        when(switchSettingMapper.selectList(any())).thenReturn(List.of(), List.of(switchTemplate));
        IntegrationDO integrationTemplate = new IntegrationDO().setIntegrationKey("wechat")
                .setName("微信").setAccount("secret-wechat").setStatus("已登录");
        when(integrationMapper.selectList(any())).thenReturn(List.of(), List.of(integrationTemplate));
        OddDO oddTemplate = new OddDO().setCode("regex1d").setPlay("一定位")
                .setItem("").setRate(new BigDecimal("9.5")).setStatus("启用");
        when(oddMapper.selectList(any())).thenReturn(List.of(), List.of(oddTemplate));
        QuickCommandDO commandTemplate = new QuickCommandDO().setId("QC01")
                .setLabel("快捷下注").setContent("千1各1").setSort(1).setEnabled(true);
        when(quickCommandMapper.selectList(any())).thenReturn(List.of(), List.of(commandTemplate));

        service.initializeCurrentTenant(tenantId, ownerId, "boss200");

        verify(permissionService).assignUserRole(ownerId, Set.of(3L));

        ArgumentCaptor<LotteryConfigDO> configCaptor = ArgumentCaptor.forClass(LotteryConfigDO.class);
        verify(lotteryConfigMapper).insert(configCaptor.capture());
        LotteryConfigDO config = configCaptor.getValue();
        assertThat(config.getUserId()).isEqualTo(ownerId);
        assertThat(config.getRoomName()).isEqualTo("boss200 幸运5房间");
        assertThat(config.getBossMode()).isTrue();
        assertThat(config.getUpstreamUrl()).isEmpty();
        assertThat(config.getUpstreamAccount()).isEmpty();
        assertThat(config.getMarketPasswordEncrypted()).isEmpty();

        ArgumentCaptor<SystemStateDO> stateCaptor = ArgumentCaptor.forClass(SystemStateDO.class);
        verify(systemStateMapper).insert(stateCaptor.capture());
        assertThat(stateCaptor.getValue().getOperatorUsername()).isEqualTo("boss200");
        assertThat(stateCaptor.getValue().getRoomOpen()).isFalse();

        ArgumentCaptor<LinkConfigDO> linkCaptor = ArgumentCaptor.forClass(LinkConfigDO.class);
        verify(linkConfigMapper).insert(linkCaptor.capture());
        assertThat(linkCaptor.getValue().getGroupLinkEnabled()).isTrue();
        assertThat(linkCaptor.getValue().getPrivateLinkEnabled()).isFalse();
        assertThat(linkCaptor.getValue().getDefaultRoomMode()).isEqualTo("GROUP");

        ArgumentCaptor<ChimaConfigDO> chimaCaptor = ArgumentCaptor.forClass(ChimaConfigDO.class);
        verify(chimaConfigMapper).insert(chimaCaptor.capture());
        ChimaConfigDO chimaConfig = chimaCaptor.getValue();
        assertThat(chimaConfig.getUserId()).isEqualTo(ownerId);
        assertThat(List.of(chimaConfig.getSiZiXian(), chimaConfig.getSanZiXian(),
                chimaConfig.getErZiXian(), chimaConfig.getDanZiXian(), chimaConfig.getSiDingWei(),
                chimaConfig.getSanDingWei(), chimaConfig.getErDingWei(), chimaConfig.getYiDingWei()))
                .allSatisfy(value -> assertThat(value).isEqualByComparingTo(BigDecimal.ZERO));

        ArgumentCaptor<IntegrationDO> integrationCaptor = ArgumentCaptor.forClass(IntegrationDO.class);
        verify(integrationMapper).insert(integrationCaptor.capture());
        assertThat(integrationCaptor.getValue().getAccount()).isEmpty();
        assertThat(integrationCaptor.getValue().getStatus()).isEqualTo("未登录");

        ArgumentCaptor<OddDO> oddCaptor = ArgumentCaptor.forClass(OddDO.class);
        verify(oddMapper, atLeastOnce()).insert(oddCaptor.capture());
        OddDO copiedOdd = oddCaptor.getAllValues().stream()
                .filter(item -> "regex1d".equals(item.getCode()))
                .findFirst().orElseThrow();
        assertThat(copiedOdd.getUserId()).isEqualTo(ownerId);
        assertThat(copiedOdd.getRate()).isEqualByComparingTo("9.5");
        OddDO fivePositionTwo = oddCaptor.getAllValues().stream()
                .filter(item -> "regex5d2".equals(item.getCode()))
                .findFirst().orElseThrow();
        assertThat(fivePositionTwo.getPlay()).isEqualTo("五位二定");
        assertThat(fivePositionTwo.getRate()).isEqualByComparingTo("96");

        ArgumentCaptor<QuickCommandDO> commandCaptor = ArgumentCaptor.forClass(QuickCommandDO.class);
        verify(quickCommandMapper).insert(commandCaptor.capture());
        assertThat(commandCaptor.getValue().getUserId()).isEqualTo(ownerId);
        assertThat(commandCaptor.getValue().getId()).isNotEqualTo("QC01").hasSize(36);
    }

    @Test
    void initializeDoesNotOverwriteExistingOwnerDataAndBackfillsMissingOdds() {
        Long ownerId = 201L;
        when(roleService.getRoleList()).thenReturn(List.of());
        when(lotteryConfigMapper.selectOne(any())).thenReturn(new LotteryConfigDO());
        when(systemStateMapper.selectOne(any())).thenReturn(new SystemStateDO());
        when(marketConnectionMapper.selectOne(any())).thenReturn(new MarketConnectionDO());
        when(linkConfigMapper.selectOne(any())).thenReturn(new LinkConfigDO());
        when(chimaConfigMapper.selectOne(any())).thenReturn(new ChimaConfigDO());
        when(switchSettingMapper.selectList(any())).thenReturn(List.of(new SwitchSettingDO()));
        when(integrationMapper.selectList(any())).thenReturn(List.of(new IntegrationDO()));
        OddDO existingTwoPosition = new OddDO().setCode("regex2d").setPlay("二定位")
                .setRate(new BigDecimal("95.5")).setMinLimit(new BigDecimal("2"))
                .setMaxLimit(new BigDecimal("888")).setStatus("启用");
        when(oddMapper.selectList(any())).thenReturn(List.of(existingTwoPosition), List.of(existingTwoPosition));
        when(quickCommandMapper.selectList(any())).thenReturn(List.of(new QuickCommandDO()));

        service.initializeCurrentTenant(1L, ownerId, "existing");

        verify(permissionService, never()).assignUserRole(any(), any());
        verify(lotteryConfigMapper, never()).insert(any(LotteryConfigDO.class));
        verify(autoProxySeedService, never()).seedCurrentTenant(any(), any());
        verify(systemStateMapper, never()).insert(any(SystemStateDO.class));
        verify(marketConnectionMapper, never()).insert(any(MarketConnectionDO.class));
        verify(linkConfigMapper, never()).insert(any(LinkConfigDO.class));
        verify(chimaConfigMapper, never()).insert(any(ChimaConfigDO.class));
        verify(switchSettingMapper, never()).insert(any(SwitchSettingDO.class));
        verify(integrationMapper, never()).insert(any(IntegrationDO.class));
        ArgumentCaptor<OddDO> oddCaptor = ArgumentCaptor.forClass(OddDO.class);
        verify(oddMapper, atLeastOnce()).insert(oddCaptor.capture());
        assertThat(oddCaptor.getAllValues()).noneMatch(item -> "regex2d".equals(item.getCode()));
        OddDO fivePositionTwo = oddCaptor.getAllValues().stream()
                .filter(item -> "regex5d2".equals(item.getCode()))
                .findFirst().orElseThrow();
        assertThat(fivePositionTwo.getRate()).isEqualByComparingTo("95.5");
        assertThat(fivePositionTwo.getMinLimit()).isEqualByComparingTo("2");
        assertThat(fivePositionTwo.getMaxLimit()).isEqualByComparingTo("888");
        verify(quickCommandMapper, never()).insert(any(QuickCommandDO.class));
    }

    @Test
    void automaticInitializationSkipsAccountWhenAnyInitializationMarkerAlreadyExists() {
        when(ownerInitializationMapper.insertIfAbsent(1L, 202L, "AUTO", 202L, 3)).thenReturn(0);

        boolean initialized = service.initializeAutomaticallyCurrentTenant(1L, 202L, "existing-owner");

        assertThat(initialized).isFalse();
        verify(lotteryConfigMapper, never()).selectOne(any());
        verify(lotteryConfigMapper, never()).insert(any(LotteryConfigDO.class));
    }

    @Test
    void automaticInitializationRepairsAnOlderSchemaOnlyOnce() {
        Long ownerId = 205L;
        OwnerInitializationDO marker = new OwnerInitializationDO();
        marker.setUserId(ownerId);
        marker.setSchemaVersion(1);
        marker.setInitializationCount(1);
        when(ownerInitializationMapper.insertIfAbsent(1L, ownerId, "AUTO", ownerId, 3)).thenReturn(0);
        when(ownerInitializationMapper.selectOne(any())).thenReturn(marker);
        when(roleService.getRoleList()).thenReturn(List.of());
        LotteryConfigDO config = new LotteryConfigDO().setRoomName("旧房间").setCloseTime("23:55")
                .setSettleDelay(8).setMinDeposit(new BigDecimal("100")).setMaxDeposit(new BigDecimal("50000"))
                .setBossMode(true).setPlayType(0).setUseProxy(true).setAlertValue(BigDecimal.ZERO);
        when(lotteryConfigMapper.selectOne(any())).thenReturn(config);
        when(systemStateMapper.selectOne(any())).thenReturn(new SystemStateDO());
        when(marketConnectionMapper.selectOne(any())).thenReturn(new MarketConnectionDO());
        when(linkConfigMapper.selectOne(any())).thenReturn(new LinkConfigDO().setGroupLinkEnabled(true)
                .setPrivateLinkEnabled(true).setDefaultRoomMode("GROUP"));
        when(chimaConfigMapper.selectOne(any())).thenReturn(new ChimaConfigDO());
        when(switchSettingMapper.selectList(any())).thenReturn(List.of());
        when(integrationMapper.selectList(any())).thenReturn(List.of());
        when(oddMapper.selectList(any())).thenReturn(List.of());
        when(quickCommandMapper.selectList(any())).thenReturn(List.of());

        boolean repaired = service.initializeAutomaticallyCurrentTenant(1L, ownerId, "old-owner");

        assertThat(repaired).isTrue();
        assertThat(marker.getSchemaVersion()).isEqualTo(3);
        assertThat(marker.getLastSource()).isEqualTo("REPAIR");
        verify(ownerInitializationMapper).updateById(marker);
        verify(autoProxySeedService, never()).seedCurrentTenant(any(), any());
    }

    @Test
    void manualInitializationCreatesMarkerAndPreventsLaterAutomaticInitialization() {
        Long ownerId = 203L;
        OwnerInitializationDO marker = new OwnerInitializationDO();
        marker.setUserId(ownerId);
        marker.setInitializationCount(1);
        marker.setSchemaVersion(3);
        when(ownerInitializationMapper.insertIfAbsent(1L, ownerId, "MANUAL", 1L, 3)).thenReturn(1);
        when(ownerInitializationMapper.selectOne(any())).thenReturn(marker);
        when(ownerInitializationMapper.insertIfAbsent(1L, ownerId, "AUTO", ownerId, 3)).thenReturn(0);
        when(roleService.getRoleList()).thenReturn(List.of());
        when(lotteryConfigMapper.selectOne(any())).thenReturn(new LotteryConfigDO());
        when(systemStateMapper.selectOne(any())).thenReturn(new SystemStateDO());
        when(marketConnectionMapper.selectOne(any())).thenReturn(new MarketConnectionDO());
        when(linkConfigMapper.selectOne(any())).thenReturn(new LinkConfigDO());
        when(chimaConfigMapper.selectOne(any())).thenReturn(new ChimaConfigDO());
        when(switchSettingMapper.selectList(any())).thenReturn(List.of());
        when(integrationMapper.selectList(any())).thenReturn(List.of());
        when(oddMapper.selectList(any())).thenReturn(List.of());
        when(quickCommandMapper.selectList(any())).thenReturn(List.of());

        LotteryOwnerInitializationService.InitializationResult result = service.initializeManuallyCurrentTenant(
                1L, ownerId, "manual-owner", 1L);
        boolean automatic = service.initializeAutomaticallyCurrentTenant(1L, ownerId, "manual-owner");

        assertThat(result.initializationCount()).isEqualTo(1);
        assertThat(result.source()).isEqualTo("MANUAL");
        assertThat(automatic).isFalse();
    }

    @Test
    void initializationBackfillsOnlyMissingSwitchKeys() {
        Long ownerId = 204L;
        when(roleService.getRoleList()).thenReturn(List.of());
        when(lotteryConfigMapper.selectOne(any())).thenReturn(new LotteryConfigDO());
        when(systemStateMapper.selectOne(any())).thenReturn(new SystemStateDO());
        when(marketConnectionMapper.selectOne(any())).thenReturn(new MarketConnectionDO());
        when(linkConfigMapper.selectOne(any())).thenReturn(new LinkConfigDO());
        when(chimaConfigMapper.selectOne(any())).thenReturn(new ChimaConfigDO());
        SwitchSettingDO existing = new SwitchSettingDO().setSettingKey("pullEnable").setLabel("网页群").setEnabled(true);
        SwitchSettingDO missing = new SwitchSettingDO().setSettingKey("openCancel").setLabel("开启退码").setEnabled(true);
        when(switchSettingMapper.selectList(any())).thenReturn(List.of(existing), List.of(existing, missing));
        when(integrationMapper.selectList(any())).thenReturn(List.of(), List.of());
        when(oddMapper.selectList(any())).thenReturn(List.of(), List.of());
        when(quickCommandMapper.selectList(any())).thenReturn(List.of(), List.of());

        service.initializeCurrentTenant(1L, ownerId, "partial-owner");

        ArgumentCaptor<SwitchSettingDO> captor = ArgumentCaptor.forClass(SwitchSettingDO.class);
        verify(switchSettingMapper).insert(captor.capture());
        assertThat(captor.getValue().getSettingKey()).isEqualTo("openCancel");
        assertThat(captor.getValue().getUserId()).isEqualTo(ownerId);
    }

    @Test
    void initializationPreservesEditedQuickCommandWithStableId() {
        Long tenantId = 1L;
        Long ownerId = 206L;
        String sourceId = "QC01";
        String stableId = UUID.nameUUIDFromBytes((tenantId + ":" + ownerId + ":" + sourceId)
                .getBytes(StandardCharsets.UTF_8)).toString();
        QuickCommandDO edited = new QuickCommandDO().setId(stableId)
                .setLabel("老板自定义名称").setContent("老板自定义内容").setSort(1).setEnabled(true);
        QuickCommandDO template = new QuickCommandDO().setId(sourceId)
                .setLabel("默认名称").setContent("默认内容").setSort(1).setEnabled(true);
        when(roleService.getRoleList()).thenReturn(List.of());
        when(lotteryConfigMapper.selectOne(any())).thenReturn(new LotteryConfigDO());
        when(systemStateMapper.selectOne(any())).thenReturn(new SystemStateDO());
        when(marketConnectionMapper.selectOne(any())).thenReturn(new MarketConnectionDO());
        when(linkConfigMapper.selectOne(any())).thenReturn(new LinkConfigDO());
        when(chimaConfigMapper.selectOne(any())).thenReturn(new ChimaConfigDO());
        when(switchSettingMapper.selectList(any())).thenReturn(List.of());
        when(integrationMapper.selectList(any())).thenReturn(List.of());
        when(oddMapper.selectList(any())).thenReturn(List.of());
        when(quickCommandMapper.selectList(any())).thenReturn(List.of(edited), List.of(template));

        service.initializeCurrentTenant(tenantId, ownerId, "edited-command-owner");

        verify(quickCommandMapper, never()).insert(any(QuickCommandDO.class));
    }

}
