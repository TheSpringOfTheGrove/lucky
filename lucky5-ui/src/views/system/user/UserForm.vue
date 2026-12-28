<template>
  <Dialog v-model="dialogVisible" :title="dialogTitle">
    <el-form
      ref="formRef"
      v-loading="formLoading"
      :model="formData"
      :rules="formRules"
      label-width="80px"
    >
      <el-row>
        <el-col :span="12">
          <el-form-item label="用户昵称" prop="nickname">
            <el-input v-model="formData.nickname" placeholder="请输入用户昵称" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="手机号码" prop="mobile">
            <el-input v-model="formData.mobile" maxlength="11" placeholder="请输入手机号码" />
          </el-form-item>
        </el-col>
      </el-row>
      <el-row>
        <el-col :span="12">
          <el-form-item label="邮箱" prop="email">
            <el-input v-model="formData.email" maxlength="50" placeholder="请输入邮箱" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="用户性别">
            <el-select v-model="formData.sex" placeholder="请选择">
              <el-option
                v-for="dict in getIntDictOptions(DICT_TYPE.SYSTEM_USER_SEX)"
                :key="dict.value"
                :label="dict.label"
                :value="dict.value"
              />
            </el-select>
          </el-form-item>
        </el-col>
      </el-row>
      <el-row v-if="formType === 'create'">
        <el-col :span="12">
          <el-form-item label="用户账号" prop="username">
            <el-input v-model="formData.username" placeholder="请输入用户账号" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="用户密码" prop="password">
            <el-input
              v-model="formData.password"
              placeholder="请输入用户密码"
              show-password
              type="password"
            />
          </el-form-item>
        </el-col>
      </el-row>
      <el-row>
        <el-col :span="24">
          <el-form-item label="角色" prop="accountType" v-if="formType === 'create'">
            <el-select v-model="formData.accountType" class="!w-full" :disabled="forcedOwner">
              <el-option label="老板账号" value="OWNER" />
              <el-option v-if="isAdminAccount && !forcedOwner" label="代理账号" value="AGENT" />
            </el-select>
          </el-form-item>
          <el-form-item
            v-if="isAdminAccount && formData.accountType === 'AGENT'"
            label="域名编号"
            prop="agentDomainCode"
          >
            <el-input
              v-model.trim="formData.agentDomainCode"
              inputmode="numeric"
              maxlength="6"
              placeholder="六位数字"
              :disabled="agentDomainBound"
            >
              <template #append>.80908.cn</template>
            </el-input>
          </el-form-item>
          <el-form-item
            label="到期时间"
            prop="expireTime"
            v-if="formType === 'update' && !['OWNER', 'AGENT'].includes(formData.accountType || '')"
          >
            <el-date-picker
              v-model="formData.expireTime"
              type="datetime"
              value-format="x"
              format="YYYY-MM-DD HH:mm:ss"
              placeholder="请选择账号到期时间"
              :clearable="false"
              class="!w-full"
            />
          </el-form-item>
        </el-col>
      </el-row>
      <el-row>
        <el-col :span="24">
          <el-form-item label="备注">
            <el-input v-model="formData.remark" placeholder="请输入内容" type="textarea" />
          </el-form-item>
        </el-col>
      </el-row>
    </el-form>
    <template #footer>
      <el-button :disabled="formLoading" type="primary" @click="submitForm">确 定</el-button>
      <el-button @click="dialogVisible = false">取 消</el-button>
    </template>
  </Dialog>
</template>
<script lang="ts" setup>
import { DICT_TYPE, getIntDictOptions } from '@/utils/dict'
import { CommonStatusEnum } from '@/utils/constants'
import * as UserApi from '@/api/system/user'
import { useUserStore } from '@/store/modules/user'
import { FormRules } from 'element-plus'

defineOptions({ name: 'SystemUserForm' })

const { t } = useI18n() // 国际化
const message = useMessage() // 消息弹窗
const userStore = useUserStore()
const isAdminAccount = computed(() => userStore.getRoles.includes('super_admin'))

const dialogVisible = ref(false) // 弹窗的是否展示
const dialogTitle = ref('') // 弹窗的标题
const formLoading = ref(false) // 表单的加载中：1）修改时的数据加载；2）提交的按钮禁用
const formType = ref('') // 表单的类型：create - 新增；update - 修改
const forcedOwner = ref(false)
const agentDomainBound = ref(false)
const formData = ref({
  nickname: '',
  deptId: '',
  mobile: '',
  email: '',
  id: undefined,
  username: '',
  password: '',
  sex: undefined,
  postIds: [],
  remark: '',
  status: CommonStatusEnum.ENABLE,
  expireTime: new Date('2099-12-31T23:59:59+08:00').getTime(),
  accountType: 'OWNER',
  agentDomainCode: undefined as string | undefined,
  parentAgentUserId: undefined as number | undefined
})
const formRules = reactive<FormRules>({
  username: [{ required: true, message: '用户账号不能为空', trigger: 'blur' }],
  nickname: [{ required: true, message: '用户昵称不能为空', trigger: 'blur' }],
  password: [{ required: true, message: '用户密码不能为空', trigger: 'blur' }],
  accountType: [{ required: true, message: '请选择角色', trigger: 'change' }],
  agentDomainCode: [{ pattern: /^[0-9]{6}$/, message: '请输入六位数字', trigger: 'blur' }],
  email: [
    {
      type: 'email',
      message: '请输入正确的邮箱地址',
      trigger: ['blur', 'change']
    }
  ],
  mobile: [
    {
      pattern: /^1[3-9]\d{9}$/,
      message: '请输入正确的手机号码',
      trigger: 'blur'
    }
  ]
})
const formRef = ref() // 表单 Ref

/** 打开弹窗 */
const open = async (
  type: string,
  id?: number,
  options?: { accountType: 'OWNER' | 'AGENT'; parentAgentUserId?: number; parentName?: string }
) => {
  dialogVisible.value = true
  dialogTitle.value = options?.parentName
    ? `新增老板账号（归属：${options.parentName}）`
    : t('action.' + type)
  formType.value = type
  resetForm()
  if (type === 'create' && options) {
    formData.value.accountType = options.accountType
    formData.value.parentAgentUserId = options.parentAgentUserId
    forcedOwner.value = options.parentAgentUserId !== undefined
  }
  // 修改时，设置数据
  if (id) {
    formLoading.value = true
    try {
      formData.value = await UserApi.getUser(id)
      agentDomainBound.value = Boolean(formData.value.agentDomainCode)
    } finally {
      formLoading.value = false
    }
  }
}
defineExpose({ open }) // 提供 open 方法，用于打开弹窗

/** 提交表单 */
const emit = defineEmits(['success']) // 定义 success 事件，用于操作成功后的回调
const submitForm = async () => {
  // 校验表单
  if (!formRef) return
  const valid = await formRef.value.validate()
  if (!valid) return
  // 提交请求
  formLoading.value = true
  try {
    const data = {
      ...formData.value,
      agentDomainCode: isAdminAccount.value && formData.value.accountType === 'AGENT'
        ? formData.value.agentDomainCode || undefined
        : undefined
    } as unknown as UserApi.UserVO
    if (formType.value === 'create') {
      await UserApi.createUser(data)
      message.success(t('common.createSuccess'))
    } else {
      await UserApi.updateUser(data)
      message.success(t('common.updateSuccess'))
    }
    dialogVisible.value = false
    // 发送操作成功的事件
    emit('success')
  } finally {
    formLoading.value = false
  }
}

/** 重置表单 */
const resetForm = () => {
  forcedOwner.value = false
  agentDomainBound.value = false
  formData.value = {
    nickname: '',
    deptId: '',
    mobile: '',
    email: '',
    id: undefined,
    username: '',
    password: '',
    sex: undefined,
    postIds: [],
    remark: '',
    status: CommonStatusEnum.ENABLE,
    expireTime: new Date('2099-12-31T23:59:59+08:00').getTime(),
    accountType: 'OWNER',
    agentDomainCode: undefined,
    parentAgentUserId: undefined
  }
  formRef.value?.resetFields()
}
</script>
