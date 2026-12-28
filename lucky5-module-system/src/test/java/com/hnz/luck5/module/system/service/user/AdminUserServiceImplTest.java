package com.hnz.luck5.module.system.service.user;

import cn.hutool.core.util.RandomUtil;
import com.hnz.luck5.framework.common.enums.CommonStatusEnum;
import com.hnz.luck5.framework.common.enums.UserTypeEnum;
import com.hnz.luck5.framework.common.exception.ServiceException;
import com.hnz.luck5.framework.common.pojo.PageResult;
import com.hnz.luck5.framework.common.util.collection.ArrayUtils;
import com.hnz.luck5.framework.common.util.collection.CollectionUtils;
import com.hnz.luck5.framework.tenant.core.context.TenantContextHolder;
import com.hnz.luck5.framework.security.core.LoginUser;
import com.hnz.luck5.framework.test.core.ut.BaseDbUnitTest;
import com.hnz.luck5.module.infra.api.config.ConfigApi;
import com.hnz.luck5.module.infra.api.file.FileApi;
import com.hnz.luck5.module.system.controller.admin.user.vo.profile.UserProfileUpdatePasswordReqVO;
import com.hnz.luck5.module.system.controller.admin.user.vo.profile.UserProfileUpdateReqVO;
import com.hnz.luck5.module.system.controller.admin.user.vo.user.UserImportExcelVO;
import com.hnz.luck5.module.system.controller.admin.user.vo.user.UserImportRespVO;
import com.hnz.luck5.module.system.controller.admin.user.vo.user.UserPageReqVO;
import com.hnz.luck5.module.system.controller.admin.user.vo.user.UserSaveReqVO;
import com.hnz.luck5.module.system.dal.dataobject.dept.DeptDO;
import com.hnz.luck5.module.system.dal.dataobject.dept.PostDO;
import com.hnz.luck5.module.system.dal.dataobject.dept.UserPostDO;
import com.hnz.luck5.module.system.dal.dataobject.tenant.TenantDO;
import com.hnz.luck5.module.system.dal.dataobject.user.AdminUserDO;
import com.hnz.luck5.module.system.dal.dataobject.permission.RoleDO;
import com.hnz.luck5.module.system.dal.dataobject.permission.UserRoleDO;
import com.hnz.luck5.module.system.dal.mysql.permission.RoleMapper;
import com.hnz.luck5.module.system.dal.mysql.permission.UserRoleMapper;
import com.hnz.luck5.module.system.dal.mysql.dept.UserPostMapper;
import com.hnz.luck5.module.system.dal.mysql.user.AdminUserMapper;
import com.hnz.luck5.module.system.enums.common.SexEnum;
import com.hnz.luck5.module.system.mq.producer.user.AdminUserProducer;
import com.hnz.luck5.module.system.service.deletion.BusinessDeletionGuard;
import com.hnz.luck5.module.system.service.dept.DeptService;
import com.hnz.luck5.module.system.service.dept.PostService;
import com.hnz.luck5.module.system.service.oauth2.OAuth2TokenService;
import com.hnz.luck5.module.system.service.permission.PermissionService;
import com.hnz.luck5.module.system.service.permission.RoleService;
import com.hnz.luck5.module.system.service.tenant.TenantService;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Collection;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static cn.hutool.core.util.RandomUtil.randomEle;
import static com.hnz.luck5.framework.common.exception.util.ServiceExceptionUtil.exception;
import static com.hnz.luck5.framework.common.util.collection.SetUtils.asSet;
import static com.hnz.luck5.framework.common.util.date.LocalDateTimeUtils.buildBetweenTime;
import static com.hnz.luck5.framework.common.util.date.LocalDateTimeUtils.buildTime;
import static com.hnz.luck5.framework.common.util.object.ObjectUtils.cloneIgnoreId;
import static com.hnz.luck5.framework.test.core.util.AssertUtils.assertPojoEquals;
import static com.hnz.luck5.framework.test.core.util.AssertUtils.assertServiceException;
import static com.hnz.luck5.framework.test.core.util.RandomUtils.*;
import static com.hnz.luck5.module.system.enums.ErrorCodeConstants.*;
import static com.hnz.luck5.module.system.service.user.AdminUserServiceImpl.USER_INIT_PASSWORD_KEY;
import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;
import static org.assertj.core.util.Lists.newArrayList;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Import({AdminUserServiceImpl.class, AgentDomainService.class})
public class AdminUserServiceImplTest extends BaseDbUnitTest {

    @Resource
    private AdminUserServiceImpl userService;

    @Resource
    private AdminUserMapper userMapper;
    @Resource
    private UserPostMapper userPostMapper;
    @Resource
    private RoleMapper roleMapper;
    @Resource
    private UserRoleMapper userRoleMapper;

    @MockitoBean
    private DeptService deptService;
    @MockitoBean
    private PostService postService;
    @MockitoBean
    private PermissionService permissionService;
    @MockitoBean
    private RoleService roleService;
    @MockitoBean
    private PasswordEncoder passwordEncoder;
    @MockitoBean
    private TenantService tenantService;
    @MockitoBean
    private FileApi fileApi;
    @MockitoBean
    private ConfigApi configApi;
    @MockitoBean
    private OAuth2TokenService oauth2TokenService;
    @MockitoBean
    private AdminUserProducer adminUserProducer;
    @MockitoBean
    private BusinessDeletionGuard businessDeletionGuard;

    @BeforeEach
    public void before() {
        // mock 初始化密码
        when(configApi.getConfigValueByKey(USER_INIT_PASSWORD_KEY)).thenReturn("lucky5yuanma");
    }

    @AfterEach
    public void after() {
        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    public void testCreateAgentAndAgentOwner() {
        TenantContextHolder.setTenantId(1L);
        when(passwordEncoder.encode(anyString())).thenReturn("hash");
        when(permissionService.hasAnyRoles(1L, "super_admin")).thenReturn(true);
        when(permissionService.hasAnyRoles(2L, "lottery_agent")).thenReturn(true);
        when(roleService.getRoleList()).thenReturn(List.of(
                new RoleDO().setId(88L).setCode("lottery_agent").setStatus(CommonStatusEnum.ENABLE.getStatus())));

        loginAs(1L);
        UserSaveReqVO adminReq = randomPojo(UserSaveReqVO.class, o -> {
            o.setId(null);
            o.setAccountType("ADMIN");
            o.setSex(RandomUtil.randomEle(SexEnum.values()).getSex());
            o.setDeptId(null);
            o.setPostIds(null);
        });
        assertServiceException(() -> userService.createUser(adminReq), USER_SUPER_ADMIN_ASSIGN_FORBIDDEN);
        assertEquals(0, userMapper.selectCount());

        UserSaveReqVO agentReq = randomPojo(UserSaveReqVO.class, o -> {
            o.setId(null);
            o.setAccountType("AGENT");
            o.setAgentDomainCode("456789");
            o.setParentAgentUserId(null);
            o.setSex(RandomUtil.randomEle(SexEnum.values()).getSex());
            o.setDeptId(null);
            o.setPostIds(null);
        });
        Long agentId = userService.createUser(agentReq);
        AdminUserDO agent = userMapper.selectById(agentId);
        assertEquals("AGENT", agent.getAccountType());
        assertEquals("456789", agent.getAgentDomainCode());
        assertEquals(1L, agent.getParentAgentUserId());
        assertEquals(0L, agent.getGoldBalance());
        assertEquals(LocalDateTime.of(2099, 12, 31, 23, 59, 59), agent.getExpireTime());
        verify(permissionService).assignUserRole(agentId, asSet(88L));
        verify(adminUserProducer, never()).sendUserCreatedMessage(eq(1L), eq(agentId), anyString());

        loginAs(2L);
        UserSaveReqVO ownerReq = randomPojo(UserSaveReqVO.class, o -> {
            o.setId(null);
            o.setAccountType("OWNER");
            o.setAgentDomainCode(null);
            o.setParentAgentUserId(null);
            o.setSex(RandomUtil.randomEle(SexEnum.values()).getSex());
            o.setDeptId(null);
            o.setPostIds(null);
        });
        Long ownerId = userService.createUser(ownerReq);
        AdminUserDO owner = userMapper.selectById(ownerId);
        assertEquals("OWNER", owner.getAccountType());
        assertEquals(2L, owner.getParentAgentUserId());
        assertEquals(0L, owner.getGoldBalance());
        assertFalse(owner.getExpireTime().isAfter(LocalDateTime.now()));
        verify(adminUserProducer).sendUserCreatedMessage(1L, ownerId, ownerReq.getUsername());

        UserSaveReqVO forbiddenAgent = randomPojo(UserSaveReqVO.class, o -> {
            o.setId(null);
            o.setAccountType("AGENT");
            o.setSex(RandomUtil.randomEle(SexEnum.values()).getSex());
            o.setDeptId(null);
            o.setPostIds(null);
        });
        assertServiceException(() -> userService.createUser(forbiddenAgent), USER_GOLD_ACCESS_DENIED);
        forbiddenAgent.setAccountType("ADMIN");
        assertServiceException(() -> userService.createUser(forbiddenAgent), USER_SUPER_ADMIN_ASSIGN_FORBIDDEN);
    }

    private void loginAs(Long userId) {
        LoginUser loginUser = new LoginUser().setId(userId).setTenantId(1L)
                .setUserType(UserTypeEnum.ADMIN.getValue());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(loginUser, null, List.of()));
    }

    @Test
    public void testCreatUser_success() {
        // 准备参数
        UserSaveReqVO reqVO = randomPojo(UserSaveReqVO.class, o -> {
            o.setSex(RandomUtil.randomEle(SexEnum.values()).getSex());
            o.setAgentDomainCode(null);
            o.setMobile(randomString());
            o.setPostIds(asSet(1L, 2L));
        }).setId(null); // 避免 id 被赋值
        // mock 账户额度充足
        TenantDO tenant = randomPojo(TenantDO.class, o -> o.setAccountCount(1));
        doNothing().when(tenantService).handleTenantInfo(argThat(handler -> {
            handler.handle(tenant);
            return true;
        }));
        // mock deptService 的方法
        DeptDO dept = randomPojo(DeptDO.class, o -> {
            o.setId(reqVO.getDeptId());
            o.setStatus(CommonStatusEnum.ENABLE.getStatus());
        });
        when(deptService.getDept(eq(dept.getId()))).thenReturn(dept);
        // mock postService 的方法
        List<PostDO> posts = CollectionUtils.convertList(reqVO.getPostIds(), postId ->
                randomPojo(PostDO.class, o -> {
                    o.setId(postId);
                    o.setStatus(CommonStatusEnum.ENABLE.getStatus());
                }));
        when(postService.getPostList(eq(reqVO.getPostIds()), isNull())).thenReturn(posts);
        // mock passwordEncoder 的方法
        when(passwordEncoder.encode(eq(reqVO.getPassword()))).thenReturn("lucky5yuanma");

        // 调用
        TenantContextHolder.setTenantId(1L);
        Long userId = userService.createUser(reqVO);
        // 断言
        AdminUserDO user = userMapper.selectById(userId);
        assertPojoEquals(reqVO, user, "password", "id", "accountType", "parentAgentUserId");
        assertNull(user.getAccountType());
        assertEquals("lucky5yuanma", user.getPassword());
        assertEquals(CommonStatusEnum.ENABLE.getStatus(), user.getStatus());
        // 断言关联岗位
        List<UserPostDO> userPosts = userPostMapper.selectListByUserId(user.getId());
        assertEquals(1L, userPosts.get(0).getPostId());
        assertEquals(2L, userPosts.get(1).getPostId());
        verify(adminUserProducer).sendUserCreatedMessage(1L, userId, reqVO.getUsername());
    }

    @Test
    public void testCreatUser_max() {
        // 准备参数
        UserSaveReqVO reqVO = randomPojo(UserSaveReqVO.class);
        // mock 账户额度不足
        TenantDO tenant = randomPojo(TenantDO.class, o -> o.setAccountCount(-1));
        doNothing().when(tenantService).handleTenantInfo(argThat(handler -> {
            handler.handle(tenant);
            return true;
        }));

        // 调用，并断言异常
        assertServiceException(() -> userService.createUser(reqVO), USER_COUNT_MAX, -1);
    }

    @Test
    public void testUpdateUser_success() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO(o -> o.setPostIds(asSet(1L, 2L)));
        userMapper.insert(dbUser);
        userPostMapper.insert(new UserPostDO().setUserId(dbUser.getId()).setPostId(1L));
        userPostMapper.insert(new UserPostDO().setUserId(dbUser.getId()).setPostId(2L));
        // 准备参数
        UserSaveReqVO reqVO = randomPojo(UserSaveReqVO.class, o -> {
            o.setId(dbUser.getId());
            o.setSex(RandomUtil.randomEle(SexEnum.values()).getSex());
            o.setAgentDomainCode(null);
            o.setMobile(randomString());
            o.setPostIds(asSet(2L, 3L));
            o.setAccountType(dbUser.getAccountType());
        });
        // mock deptService 的方法
        DeptDO dept = randomPojo(DeptDO.class, o -> {
            o.setId(reqVO.getDeptId());
            o.setStatus(CommonStatusEnum.ENABLE.getStatus());
        });
        when(deptService.getDept(eq(dept.getId()))).thenReturn(dept);
        // mock postService 的方法
        List<PostDO> posts = CollectionUtils.convertList(reqVO.getPostIds(), postId ->
                randomPojo(PostDO.class, o -> {
                    o.setId(postId);
                    o.setStatus(CommonStatusEnum.ENABLE.getStatus());
                }));
        when(postService.getPostList(eq(reqVO.getPostIds()), isNull())).thenReturn(posts);

        // 调用
        userService.updateUser(reqVO);
        // 断言
        AdminUserDO user = userMapper.selectById(reqVO.getId());
        assertPojoEquals(reqVO, user, "password", "parentAgentUserId");
        // 断言关联岗位
        List<UserPostDO> userPosts = userPostMapper.selectListByUserId(user.getId());
        assertEquals(2L, userPosts.get(0).getPostId());
        assertEquals(3L, userPosts.get(1).getPostId());
    }

    @Test
    public void testUpdateUserLogin() {
        // mock 数据
        AdminUserDO user = randomAdminUserDO(o -> o.setLoginDate(null));
        userMapper.insert(user);
        // 准备参数
        Long id = user.getId();
        String loginIp = randomString();

        // 调用
        userService.updateUserLogin(id, loginIp);
        // 断言
        AdminUserDO dbUser = userMapper.selectById(id);
        assertEquals(loginIp, dbUser.getLoginIp());
        assertNotNull(dbUser.getLoginDate());
    }

    @Test
    public void testUserExpirationSaveAndOmittedFieldPreservation() {
        AdminUserDO user = randomAdminUserDO(o -> o.setDeptId(null).setPostIds(null)
                .setExpireTime(LocalDateTime.of(2026, 10, 1, 18, 0)));
        userMapper.insert(user);
        UserSaveReqVO request = new UserSaveReqVO().setId(user.getId()).setUsername(user.getUsername())
                .setNickname(user.getNickname()).setExpireTime(LocalDateTime.of(2027, 1, 1, 12, 0));
        userService.updateUser(request);
        assertEquals(request.getExpireTime(), userMapper.selectById(user.getId()).getExpireTime());
        request.setExpireTime(null);
        userService.updateUser(request);
        assertEquals(LocalDateTime.of(2027, 1, 1, 12, 0), userMapper.selectById(user.getId()).getExpireTime());
    }

    @Test
    public void testLegacyNewUserGetsDefaultExpiration() {
        AdminUserDO user = randomAdminUserDO(o -> o.setExpireTime(null));
        userMapper.insert(user);
        assertEquals(LocalDateTime.of(2099, 12, 31, 23, 59, 59), userMapper.selectById(user.getId()).getExpireTime());
    }

    @Test
    public void testUpdateUserProfile_success() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO();
        userMapper.insert(dbUser);
        // 准备参数
        Long userId = dbUser.getId();
        UserProfileUpdateReqVO reqVO = randomPojo(UserProfileUpdateReqVO.class, o -> {
            o.setMobile(randomString());
            o.setSex(RandomUtil.randomEle(SexEnum.values()).getSex());
            o.setAvatar(randomURL());
        });

        // 调用
        userService.updateUserProfile(userId, reqVO);
        // 断言
        AdminUserDO user = userMapper.selectById(userId);
        assertPojoEquals(reqVO, user);
    }

    @Test
    public void testUpdateUserPassword_success() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO(o -> o.setPassword("encode:tudou"));
        userMapper.insert(dbUser);
        // 准备参数
        Long userId = dbUser.getId();
        UserProfileUpdatePasswordReqVO reqVO = randomPojo(UserProfileUpdatePasswordReqVO.class, o -> {
            o.setOldPassword("tudou");
            o.setNewPassword("yuanma");
        });
        // mock 方法
        when(passwordEncoder.encode(anyString())).then(
                (Answer<String>) invocationOnMock -> "encode:" + invocationOnMock.getArgument(0));
        when(passwordEncoder.matches(eq(reqVO.getOldPassword()), eq(dbUser.getPassword()))).thenReturn(true);

        // 调用
        userService.updateUserPassword(userId, reqVO);
        // 断言
        AdminUserDO user = userMapper.selectById(userId);
        assertEquals("encode:yuanma", user.getPassword());
    }

    @Test
    public void testUpdateUserPassword02_success() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO();
        userMapper.insert(dbUser);
        // 准备参数
        Long userId = dbUser.getId();
        String password = "lucky5";
        // mock 方法
        when(passwordEncoder.encode(anyString())).then(
                (Answer<String>) invocationOnMock -> "encode:" + invocationOnMock.getArgument(0));

        // 调用
        userService.updateUserPassword(userId, password);
        // 断言
        AdminUserDO user = userMapper.selectById(userId);
        assertEquals("encode:" + password, user.getPassword());
    }

    @Test
    public void testUpdateUserStatus() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO();
        userMapper.insert(dbUser);
        // 准备参数
        Long userId = dbUser.getId();
        Integer status = randomCommonStatus();

        // 调用
        userService.updateUserStatus(userId, status);
        // 断言
        AdminUserDO user = userMapper.selectById(userId);
        assertEquals(status, user.getStatus());
    }

    @Test
    public void testDeleteUser_success(){
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO();
        userMapper.insert(dbUser);
        // 准备参数
        Long userId = dbUser.getId();

        // 调用数据
        userService.deleteUser(userId);
        // 校验结果
        assertNull(userMapper.selectById(userId));
        // 校验调用次数
        verify(permissionService, times(1)).processUserDeleted(eq(userId));
        verify(businessDeletionGuard).beforeDeleteUser(dbUser.getTenantId(), userId);
    }

    @Test
    public void testDeleteUser_rejectsAccountWithDirectOwners() {
        AdminUserDO agent = randomAdminUserDO(o -> o.setAccountType("AGENT").setParentAgentUserId(null));
        userMapper.insert(agent);
        AdminUserDO owner = randomAdminUserDO(o -> o.setAccountType("OWNER")
                .setParentAgentUserId(agent.getId()));
        userMapper.insert(owner);

        assertServiceException(() -> userService.deleteUser(agent.getId()), USER_DELETE_HAS_DIRECT_OWNERS);

        assertNotNull(userMapper.selectById(agent.getId()));
        assertNotNull(userMapper.selectById(owner.getId()));
        verifyNoInteractions(businessDeletionGuard);
    }

    @Test
    public void testDeleteOwnerUsesCascadeAndRevokesSession() {
        AdminUserDO owner = randomAdminUserDO(o -> o.setAccountType("OWNER"));
        userMapper.insert(owner);

        userService.deleteUser(owner.getId());

        assertNull(userMapper.selectById(owner.getId()));
        verify(businessDeletionGuard).beforeDeleteOwner(owner.getTenantId(), owner.getId());
        verify(oauth2TokenService).removeAccessToken(owner.getId(), UserTypeEnum.ADMIN.getValue());
    }

    @Test
    public void testBatchDeleteOwnerRollsBackWhenCascadeIsBlocked() {
        AdminUserDO first = randomAdminUserDO(o -> o.setAccountType("OWNER"));
        AdminUserDO second = randomAdminUserDO(o -> o.setAccountType("OWNER"));
        userMapper.insert(first);
        userMapper.insert(second);
        doThrow(exception(USER_DELETE_HAS_DIRECT_OWNERS))
                .when(businessDeletionGuard).beforeDeleteOwner(second.getTenantId(), second.getId());

        assertServiceException(() -> userService.deleteUserList(List.of(first.getId(), second.getId())),
                USER_DELETE_HAS_DIRECT_OWNERS);

        assertNotNull(userMapper.selectById(first.getId()));
        assertNotNull(userMapper.selectById(second.getId()));
        verifyNoInteractions(oauth2TokenService);
    }

    @Test
    public void testGetUserByUsername() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO();
        userMapper.insert(dbUser);
        // 准备参数
        String username = dbUser.getUsername();

        // 调用
        AdminUserDO user = userService.getUserByUsername(username);
        // 断言
        assertPojoEquals(dbUser, user);
    }

    @Test
    public void testGetUserByMobile() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO();
        userMapper.insert(dbUser);
        // 准备参数
        String mobile = dbUser.getMobile();

        // 调用
        AdminUserDO user = userService.getUserByMobile(mobile);
        // 断言
        assertPojoEquals(dbUser, user);
    }

    @Test
    public void testGetUserPage() {
        // mock 数据
        AdminUserDO dbUser = initGetUserPageData();
        // 准备参数
        UserPageReqVO reqVO = new UserPageReqVO();
        reqVO.setUsername("tu");
        reqVO.setMobile("1560");
        reqVO.setStatus(CommonStatusEnum.ENABLE.getStatus());
        reqVO.setCreateTime(buildBetweenTime(2020, 12, 1, 2020, 12, 24));
        reqVO.setDeptId(1L); // 其中，1L 是 2L 的父部门
        // mock 方法
        List<DeptDO> deptList = newArrayList(randomPojo(DeptDO.class, o -> o.setId(2L)));
        when(deptService.getChildDeptList(eq(reqVO.getDeptId()))).thenReturn(deptList);

        // 调用
        PageResult<AdminUserDO> pageResult = userService.getUserPage(reqVO);
        // 断言
        assertEquals(1, pageResult.getTotal());
        assertEquals(1, pageResult.getList().size());
        assertPojoEquals(dbUser, pageResult.getList().get(0));
    }

    @Test
    public void testGetUserPage_byRole() {
        AdminUserDO matchingUser = randomAdminUserDO();
        AdminUserDO otherUser = randomAdminUserDO();
        userMapper.insert(matchingUser);
        userMapper.insert(otherUser);
        UserPageReqVO reqVO = new UserPageReqVO();
        reqVO.setRoleId(88L);
        when(permissionService.getUserRoleIdListByRoleId(singleton(88L)))
                .thenReturn(asSet(matchingUser.getId()));

        PageResult<AdminUserDO> pageResult = userService.getUserPage(reqVO);
        assertEquals(1, pageResult.getTotal());
        assertEquals(matchingUser.getId(), pageResult.getList().get(0).getId());
    }

    @Test
    public void testManagementPageAndDirectOwnersUseRoleAndParent() {
        TenantContextHolder.setTenantId(1L);
        insertUserForManagementTest(91001L, "ADMIN", null);
        insertUserForManagementTest(91002L, "AGENT", 91001L);
        insertUserForManagementTest(91003L, "OWNER", 91002L);
        insertUserForManagementTest(91004L, "OWNER", 91001L);
        insertUserForManagementTest(91005L, "OWNER", 91002L);
        insertRoleForManagementTest(91011L, 91001L, "super_admin");
        insertRoleForManagementTest(91012L, 91002L, "lottery_agent");
        loginAs(91001L);
        when(permissionService.hasAnyRoles(91001L, "super_admin")).thenReturn(true);
        when(permissionService.hasAnyRoles(91002L, "lottery_agent")).thenReturn(true);

        UserPageReqVO management = new UserPageReqVO();
        management.setView("MANAGEMENT");
        PageResult<AdminUserDO> managementPage = userService.getUserPage(management);
        assertEquals(2, managementPage.getTotal());
        assertEquals(asSet(91001L, 91002L),
                CollectionUtils.convertSet(managementPage.getList(), AdminUserDO::getId));
        assertEquals(2L, userService.getOwnerCounts(asSet(91001L, 91002L)).get(91002L));
        assertEquals(1L, userService.getOwnerCounts(asSet(91001L, 91002L)).get(91001L));

        UserPageReqVO owners = new UserPageReqVO();
        owners.setView("DIRECT_OWNERS");
        owners.setParentUserId(91002L);
        PageResult<AdminUserDO> ownerPage = userService.getUserPage(owners);
        assertEquals(2, ownerPage.getTotal());
        assertEquals(asSet(91003L, 91005L), CollectionUtils.convertSet(ownerPage.getList(), AdminUserDO::getId));

        owners.setParentUserId(91003L);
        assertServiceException(() -> userService.getUserPage(owners), USER_GOLD_ACCESS_DENIED);
        loginAs(91002L);
        assertServiceException(() -> userService.getUserPage(management), USER_GOLD_ACCESS_DENIED);
    }

    @Test
    public void testAdminCreatesOwnerForSelectedAgentWithoutAllowingReassignment() {
        TenantContextHolder.setTenantId(1L);
        insertUserForManagementTest(92001L, "ADMIN", null);
        insertUserForManagementTest(92002L, "AGENT", 92001L);
        loginAs(92001L);
        when(permissionService.hasAnyRoles(92001L, "super_admin")).thenReturn(true);
        when(permissionService.hasAnyRoles(92002L, "lottery_agent")).thenReturn(true);
        when(passwordEncoder.encode(anyString())).thenReturn("hash");

        UserSaveReqVO ownerReq = new UserSaveReqVO().setUsername("selectedowner")
                .setNickname("selected owner").setPassword("password")
                .setAccountType("OWNER").setParentAgentUserId(92002L);
        Long ownerId = userService.createUser(ownerReq);
        assertEquals(92002L, userMapper.selectById(ownerId).getParentAgentUserId());
        verify(adminUserProducer).sendUserCreatedMessage(1L, ownerId, "selectedowner");

        UserSaveReqVO update = new UserSaveReqVO().setId(ownerId).setUsername("selectedowner")
                .setNickname("changed").setParentAgentUserId(92001L);
        userService.updateUser(update);
        assertEquals(92002L, userMapper.selectById(ownerId).getParentAgentUserId());

        loginAs(92002L);
        UserSaveReqVO forged = new UserSaveReqVO().setUsername("forgedowner")
                .setNickname("forged owner").setPassword("password")
                .setAccountType("OWNER").setParentAgentUserId(92001L);
        assertServiceException(() -> userService.createUser(forged), USER_GOLD_ACCESS_DENIED);
    }

    private void insertUserForManagementTest(Long id, String accountType, Long parentId) {
        AdminUserDO user = new AdminUserDO().setId(id).setUsername("mgmt" + id)
                .setNickname("mgmt" + id).setPassword("hash").setStatus(0)
                .setAccountType(accountType).setParentAgentUserId(parentId);
        user.setTenantId(1L);
        userMapper.insert(user);
    }

    private void insertRoleForManagementTest(Long roleId, Long userId, String code) {
        RoleDO role = new RoleDO().setId(roleId).setName(code + roleId).setCode(code)
                .setSort(1).setDataScope(1).setStatus(0).setType(1);
        role.setTenantId(1L);
        roleMapper.insert(role);
        userRoleMapper.insert(new UserRoleDO().setUserId(userId).setRoleId(roleId));
    }

    @Test
    public void testGetUserPage_agentOnlySeesDirectOwners() {
        TenantContextHolder.setTenantId(1L);
        AdminUserDO agent = randomAdminUserDO(o -> o.setAccountType("AGENT"));
        userMapper.insert(agent);
        loginAs(agent.getId());
        when(permissionService.hasAnyRoles(agent.getId(), "lottery_agent")).thenReturn(true);
        AdminUserDO directOwner = randomAdminUserDO(o -> o.setParentAgentUserId(agent.getId()).setAccountType("OWNER"));
        AdminUserDO otherOwner = randomAdminUserDO(o -> o.setParentAgentUserId(agent.getId() + 1).setAccountType("OWNER"));
        userMapper.insert(directOwner);
        userMapper.insert(otherOwner);

        PageResult<AdminUserDO> pageResult = userService.getUserPage(new UserPageReqVO());
        assertEquals(1, pageResult.getTotal());
        assertEquals(directOwner.getId(), pageResult.getList().get(0).getId());
    }

    /**
     * 初始化 getUserPage 方法的测试数据
     */
    private AdminUserDO initGetUserPageData() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO(o -> { // 等会查询到
            o.setUsername("tudou");
            o.setMobile("15601691300");
            o.setStatus(CommonStatusEnum.ENABLE.getStatus());
            o.setCreateTime(buildTime(2020, 12, 12));
            o.setDeptId(2L);
        });
        userMapper.insert(dbUser);
        // 测试 username 不匹配
        userMapper.insert(cloneIgnoreId(dbUser, o -> o.setUsername("dou")));
        // 测试 mobile 不匹配
        userMapper.insert(cloneIgnoreId(dbUser, o -> o.setMobile("18818260888")));
        // 测试 status 不匹配
        userMapper.insert(cloneIgnoreId(dbUser, o -> o.setStatus(CommonStatusEnum.DISABLE.getStatus())));
        // 测试 createTime 不匹配
        userMapper.insert(cloneIgnoreId(dbUser, o -> o.setCreateTime(buildTime(2020, 11, 11))));
        // 测试 dept 不匹配
        userMapper.insert(cloneIgnoreId(dbUser, o -> o.setDeptId(0L)));
        return dbUser;
    }

    @Test
    public void testGetUser() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO();
        userMapper.insert(dbUser);
        // 准备参数
        Long userId = dbUser.getId();

        // 调用
        AdminUserDO user = userService.getUser(userId);
        // 断言
        assertPojoEquals(dbUser, user);
    }

    @Test
    public void testGetUserListByDeptIds() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO(o -> o.setDeptId(1L));
        userMapper.insert(dbUser);
        // 测试 deptId 不匹配
        userMapper.insert(cloneIgnoreId(dbUser, o -> o.setDeptId(2L)));
        // 准备参数
        Collection<Long> deptIds = singleton(1L);

        // 调用
        List<AdminUserDO> list = userService.getUserListByDeptIds(deptIds);
        // 断言
        assertEquals(1, list.size());
        assertEquals(dbUser, list.get(0));
    }

    /**
     * 情况一，校验不通过，导致插入失败
     */
    @Test
    public void testImportUserList_01() {
        // 准备参数
        UserImportExcelVO importUser = randomPojo(UserImportExcelVO.class, o -> {
            o.setEmail(randomEmail());
            o.setMobile(randomMobile());
        });
        // mock 方法，模拟失败
        doThrow(new ServiceException(DEPT_NOT_FOUND)).when(deptService).validateDeptList(any());

        // 调用
        UserImportRespVO respVO = userService.importUserList(newArrayList(importUser), true);
        // 断言
        assertEquals(0, respVO.getCreateUsernames().size());
        assertEquals(0, respVO.getUpdateUsernames().size());
        assertEquals(1, respVO.getFailureUsernames().size());
        assertEquals(DEPT_NOT_FOUND.getMsg(), respVO.getFailureUsernames().get(importUser.getUsername()));
    }

    /**
     * 情况二，不存在，进行插入
     */
    @Test
    public void testImportUserList_02() {
        // 准备参数
        UserImportExcelVO importUser = randomPojo(UserImportExcelVO.class, o -> {
            o.setStatus(randomEle(CommonStatusEnum.values()).getStatus()); // 保证 status 的范围
            o.setSex(randomEle(SexEnum.values()).getSex()); // 保证 sex 的范围
            o.setEmail(randomEmail());
            o.setMobile(randomMobile());
        });
        // mock deptService 的方法
        DeptDO dept = randomPojo(DeptDO.class, o -> {
            o.setId(importUser.getDeptId());
            o.setStatus(CommonStatusEnum.ENABLE.getStatus());
        });
        when(deptService.getDept(eq(dept.getId()))).thenReturn(dept);
        // mock passwordEncoder 的方法
        when(passwordEncoder.encode(eq("lucky5yuanma"))).thenReturn("java");

        // 调用
        UserImportRespVO respVO = userService.importUserList(newArrayList(importUser), true);
        // 断言
        assertEquals(1, respVO.getCreateUsernames().size());
        AdminUserDO user = userMapper.selectByUsername(respVO.getCreateUsernames().get(0));
        assertPojoEquals(importUser, user);
        assertEquals("java", user.getPassword());
        assertEquals(0, respVO.getUpdateUsernames().size());
        assertEquals(0, respVO.getFailureUsernames().size());
    }

    /**
     * 情况三，存在，但是不强制更新
     */
    @Test
    public void testImportUserList_03() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO();
        userMapper.insert(dbUser);
        // 准备参数
        UserImportExcelVO importUser = randomPojo(UserImportExcelVO.class, o -> {
            o.setStatus(randomEle(CommonStatusEnum.values()).getStatus()); // 保证 status 的范围
            o.setSex(randomEle(SexEnum.values()).getSex()); // 保证 sex 的范围
            o.setUsername(dbUser.getUsername());
            o.setEmail(randomEmail());
            o.setMobile(randomMobile());
        });
        // mock deptService 的方法
        DeptDO dept = randomPojo(DeptDO.class, o -> {
            o.setId(importUser.getDeptId());
            o.setStatus(CommonStatusEnum.ENABLE.getStatus());
        });
        when(deptService.getDept(eq(dept.getId()))).thenReturn(dept);

        // 调用
        UserImportRespVO respVO = userService.importUserList(newArrayList(importUser), false);
        // 断言
        assertEquals(0, respVO.getCreateUsernames().size());
        assertEquals(0, respVO.getUpdateUsernames().size());
        assertEquals(1, respVO.getFailureUsernames().size());
        assertEquals(USER_USERNAME_EXISTS.getMsg(), respVO.getFailureUsernames().get(importUser.getUsername()));
    }

    /**
     * 情况四，存在，强制更新
     */
    @Test
    public void testImportUserList_04() {
        // mock 数据
        AdminUserDO dbUser = randomAdminUserDO();
        userMapper.insert(dbUser);
        // 准备参数
        UserImportExcelVO importUser = randomPojo(UserImportExcelVO.class, o -> {
            o.setStatus(randomEle(CommonStatusEnum.values()).getStatus()); // 保证 status 的范围
            o.setSex(randomEle(SexEnum.values()).getSex()); // 保证 sex 的范围
            o.setUsername(dbUser.getUsername());
            o.setEmail(randomEmail());
            o.setMobile(randomMobile());
        });
        // mock deptService 的方法
        DeptDO dept = randomPojo(DeptDO.class, o -> {
            o.setId(importUser.getDeptId());
            o.setStatus(CommonStatusEnum.ENABLE.getStatus());
        });
        when(deptService.getDept(eq(dept.getId()))).thenReturn(dept);

        // 调用
        UserImportRespVO respVO = userService.importUserList(newArrayList(importUser), true);
        // 断言
        assertEquals(0, respVO.getCreateUsernames().size());
        assertEquals(1, respVO.getUpdateUsernames().size());
        AdminUserDO user = userMapper.selectByUsername(respVO.getUpdateUsernames().get(0));
        assertPojoEquals(importUser, user);
        assertEquals(0, respVO.getFailureUsernames().size());
    }

    @Test
    public void testValidateUserExists_notExists() {
        assertServiceException(() -> userService.validateUserExists(randomLongId()), USER_NOT_EXISTS);
    }

    @Test
    public void testValidateUsernameUnique_usernameExistsForCreate() {
        // 准备参数
        String username = randomString();
        // mock 数据
        userMapper.insert(randomAdminUserDO(o -> o.setUsername(username)));

        // 调用，校验异常
        assertServiceException(() -> userService.validateUsernameUnique(null, username),
                USER_USERNAME_EXISTS);
    }

    @Test
    public void testValidateUsernameUnique_usernameExistsForUpdate() {
        // 准备参数
        Long id = randomLongId();
        String username = randomString();
        // mock 数据
        userMapper.insert(randomAdminUserDO(o -> o.setUsername(username)));

        // 调用，校验异常
        assertServiceException(() -> userService.validateUsernameUnique(id, username),
                USER_USERNAME_EXISTS);
    }

    @Test
    public void testValidateEmailUnique_emailExistsForCreate() {
        // 准备参数
        String email = randomString();
        // mock 数据
        userMapper.insert(randomAdminUserDO(o -> o.setEmail(email)));

        // 调用，校验异常
        assertServiceException(() -> userService.validateEmailUnique(null, email),
                USER_EMAIL_EXISTS);
    }

    @Test
    public void testValidateEmailUnique_emailExistsForUpdate() {
        // 准备参数
        Long id = randomLongId();
        String email = randomString();
        // mock 数据
        userMapper.insert(randomAdminUserDO(o -> o.setEmail(email)));

        // 调用，校验异常
        assertServiceException(() -> userService.validateEmailUnique(id, email),
                USER_EMAIL_EXISTS);
    }

    @Test
    public void testValidateMobileUnique_mobileExistsForCreate() {
        // 准备参数
        String mobile = randomString();
        // mock 数据
        userMapper.insert(randomAdminUserDO(o -> o.setMobile(mobile)));

        // 调用，校验异常
        assertServiceException(() -> userService.validateMobileUnique(null, mobile),
                USER_MOBILE_EXISTS);
    }

    @Test
    public void testValidateMobileUnique_mobileExistsForUpdate() {
        // 准备参数
        Long id = randomLongId();
        String mobile = randomString();
        // mock 数据
        userMapper.insert(randomAdminUserDO(o -> o.setMobile(mobile)));

        // 调用，校验异常
        assertServiceException(() -> userService.validateMobileUnique(id, mobile),
                USER_MOBILE_EXISTS);
    }

    @Test
    public void testValidateOldPassword_notExists() {
        assertServiceException(() -> userService.validateOldPassword(randomLongId(), randomString()),
                USER_NOT_EXISTS);
    }

    @Test
    public void testValidateOldPassword_passwordFailed() {
        // mock 数据
        AdminUserDO user = randomAdminUserDO();
        userMapper.insert(user);
        // 准备参数
        Long id = user.getId();
        String oldPassword = user.getPassword();

        // 调用，校验异常
        assertServiceException(() -> userService.validateOldPassword(id, oldPassword),
                USER_PASSWORD_FAILED);
        // 校验调用
        verify(passwordEncoder, times(1)).matches(eq(oldPassword), eq(user.getPassword()));
    }

    @Test
    public void testUserListByPostIds() {
        // 准备参数
        Collection<Long> postIds = asSet(10L, 20L);
        // mock user1 数据
        AdminUserDO user1 = randomAdminUserDO(o -> o.setPostIds(asSet(10L, 30L)));
        userMapper.insert(user1);
        userPostMapper.insert(new UserPostDO().setUserId(user1.getId()).setPostId(10L));
        userPostMapper.insert(new UserPostDO().setUserId(user1.getId()).setPostId(30L));
        // mock user2 数据
        AdminUserDO user2 = randomAdminUserDO(o -> o.setPostIds(singleton(100L)));
        userMapper.insert(user2);
        userPostMapper.insert(new UserPostDO().setUserId(user2.getId()).setPostId(100L));

        // 调用
        List<AdminUserDO> result = userService.getUserListByPostIds(postIds);
        // 断言
        assertEquals(1, result.size());
        assertEquals(user1, result.get(0));
    }

    @Test
    public void testGetUserList() {
        // mock 数据
        AdminUserDO user = randomAdminUserDO();
        userMapper.insert(user);
        // 测试 id 不匹配
        userMapper.insert(randomAdminUserDO());
        // 准备参数
        Collection<Long> ids = singleton(user.getId());

        // 调用
        List<AdminUserDO> result = userService.getUserList(ids);
        // 断言
        assertEquals(1, result.size());
        assertEquals(user, result.get(0));
    }

    @Test
    public void testGetUserMap() {
        // mock 数据
        AdminUserDO user = randomAdminUserDO();
        userMapper.insert(user);
        // 测试 id 不匹配
        userMapper.insert(randomAdminUserDO());
        // 准备参数
        Collection<Long> ids = singleton(user.getId());

        // 调用
        Map<Long, AdminUserDO> result = userService.getUserMap(ids);
        // 断言
        assertEquals(1, result.size());
        assertEquals(user, result.get(user.getId()));
    }

    @Test
    public void testGetUserListByNickname() {
        // mock 数据
        AdminUserDO user = randomAdminUserDO(o -> o.setNickname("芋头"));
        userMapper.insert(user);
        // 测试 nickname 不匹配
        userMapper.insert(randomAdminUserDO(o -> o.setNickname("源码")));
        // 准备参数
        String nickname = "芋";

        // 调用
        List<AdminUserDO> result = userService.getUserListByNickname(nickname);
        // 断言
        assertEquals(1, result.size());
        assertEquals(user, result.get(0));
    }

    @Test
    public void testGetUserListByStatus() {
        // mock 数据
        AdminUserDO user = randomAdminUserDO(o -> o.setStatus(CommonStatusEnum.DISABLE.getStatus()));
        userMapper.insert(user);
        // 测试 status 不匹配
        userMapper.insert(randomAdminUserDO(o -> o.setStatus(CommonStatusEnum.ENABLE.getStatus())));
        // 准备参数
        Integer status = CommonStatusEnum.DISABLE.getStatus();

        // 调用
        List<AdminUserDO> result = userService.getUserListByStatus(status);
        // 断言
        assertEquals(1, result.size());
        assertEquals(user, result.get(0));
    }

    @Test
    public void testValidateUserList_success() {
        // mock 数据
        AdminUserDO userDO = randomAdminUserDO().setStatus(CommonStatusEnum.ENABLE.getStatus());
        userMapper.insert(userDO);
        // 准备参数
        List<Long> ids = singletonList(userDO.getId());

        // 调用，无需断言
        userService.validateUserList(ids);
    }

    @Test
    public void testValidateUserList_notFound() {
        // 准备参数
        List<Long> ids = singletonList(randomLongId());

        // 调用, 并断言异常
        assertServiceException(() -> userService.validateUserList(ids), USER_NOT_EXISTS);
    }

    @Test
    public void testValidateUserList_notEnable() {
        // mock 数据
        AdminUserDO userDO = randomAdminUserDO().setStatus(CommonStatusEnum.DISABLE.getStatus());
        userMapper.insert(userDO);
        // 准备参数
        List<Long> ids = singletonList(userDO.getId());

        // 调用, 并断言异常
        assertServiceException(() -> userService.validateUserList(ids), USER_IS_DISABLE,
                userDO.getNickname());
    }

    // ========== 随机对象 ==========

    @SafeVarargs
    private static AdminUserDO randomAdminUserDO(Consumer<AdminUserDO>... consumers) {
        Consumer<AdminUserDO> consumer = (o) -> {
            o.setStatus(randomEle(CommonStatusEnum.values()).getStatus()); // 保证 status 的范围
            o.setSex(randomEle(SexEnum.values()).getSex()); // 保证 sex 的范围
            o.setAgentDomainCode(null);
        };
        return randomPojo(AdminUserDO.class, ArrayUtils.append(consumer, consumers));
    }

}
