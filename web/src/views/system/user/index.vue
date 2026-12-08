<template>
  <div class="page">
    <section class="panel">
      <div class="panel-toolbar">
        <el-input
          v-model="query.keyword"
          :placeholder="t('user.keywordPh')"
          clearable
          style="width: 220px"
          :prefix-icon="Search"
          @keyup.enter="load"
        />
        <el-select v-model="query.status" :placeholder="t('common.status')" clearable style="width: 120px">
          <el-option :label="t('common.enabled')" :value="1" />
          <el-option :label="t('common.disabled')" :value="0" />
        </el-select>
        <span class="spacer" />
        <el-button type="primary" plain :icon="Search" @click="load">{{ t('common.search') }}</el-button>
        <el-button v-perm="'user:create'" type="primary" :icon="Plus" @click="openCreate">
          {{ t('user.create') }}
        </el-button>
      </div>

      <el-table :data="rows" v-loading="loading" class="iam-table">
        <el-table-column prop="username" :label="t('common.username')" min-width="110" />
        <el-table-column prop="nickname" :label="t('common.nickname')" min-width="110" />
        <el-table-column prop="phone" :label="t('common.phone')" width="130" class-name="mono" />
        <el-table-column prop="email" :label="t('common.email')" min-width="170" />
        <el-table-column :label="t('common.status')" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'danger'" class="dot">
              {{ row.status === 1 ? t('common.enabled') : t('common.disabled') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" :label="t('common.createdAt')" width="170" class-name="mono" />
        <el-table-column :label="t('common.action')" width="300" fixed="right">
          <template #default="{ row }">
            <el-button v-perm="'user:update'" link type="primary" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
            <el-button v-if="canListRoles && row.id !== '1'" v-perm="'user:update'" link type="primary" @click="openRoles(row)">{{ t('user.assignRoles') }}</el-button>
            <el-button v-perm="'user:resetpwd'" link type="warning" @click="openResetPwd(row)">{{ t('user.resetPwd') }}</el-button>
            <el-button v-perm="'user:unlock'" link type="info" @click="unlock(row)">{{ t('user.unlock') }}</el-button>
            <el-button v-perm="'user:delete'" link type="danger" @click="remove(row)">{{ t('common.remove') }}</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="panel-foot">
        <AppPagination :total="total" v-model:page="query.page" v-model:size="query.size" @change="load" />
      </div>
    </section>

    <!-- 新增/编辑 -->
    <el-dialog v-model="dialog.visible" :title="dialog.isCreate ? t('user.create') : t('user.editTitle')" width="500px">
      <el-form ref="dialogFormRef" :model="dialog.form" :rules="formRules" label-width="80px">
        <el-form-item :label="t('common.username')" prop="username" required>
          <el-input v-model="dialog.form.username" :disabled="!dialog.isCreate" />
        </el-form-item>
        <el-form-item v-if="dialog.isCreate" :label="t('common.password')" prop="password" required>
          <el-input v-model="dialog.form.password" type="password" show-password :placeholder="t('user.pwdPh')" />
        </el-form-item>
        <el-form-item :label="t('common.nickname')"><el-input v-model="dialog.form.nickname" maxlength="64" /></el-form-item>
        <el-form-item :label="t('common.phone')" prop="phone">
          <el-input v-model="dialog.form.phone" maxlength="32" :placeholder="t('common.phonePh')" />
        </el-form-item>
        <el-form-item :label="t('common.email')" prop="email">
          <el-input v-model="dialog.form.email" maxlength="128" />
        </el-form-item>
        <el-form-item v-if="dialog.isCreate && canListRoles" :label="t('common.role')">
          <el-select v-model="dialog.form.roleIds" multiple style="width: 100%" :placeholder="t('user.selectRoles')">
            <el-option v-for="r in assignableRoles" :key="r.id" :label="r.name" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!dialog.isCreate" :label="t('common.status')">
          <el-switch v-model="dialog.form.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" @click="save">{{ t('common.save') }}</el-button>
      </template>
    </el-dialog>

    <!-- 分配角色 -->
    <el-dialog v-model="rolesDialog.visible" :title="t('user.assignRoles')" width="440px">
      <el-select v-model="rolesDialog.roleIds" multiple style="width: 100%" :placeholder="t('user.selectRoles')">
        <el-option v-for="r in assignableRoles" :key="r.id" :label="r.name" :value="r.id" />
      </el-select>
      <template #footer>
        <el-button @click="rolesDialog.visible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" @click="saveRoles">{{ t('common.save') }}</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码 -->
    <el-dialog v-model="pwdDialog.visible" :title="t('user.resetPwd')" width="400px">
      <el-input v-model="pwdDialog.password" type="password" show-password :placeholder="t('user.newPwdPh')" />
      <template #footer>
        <el-button @click="pwdDialog.visible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" @click="savePwd">{{ t('common.confirm') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search } from '@element-plus/icons-vue'
import { userApi, roleApi } from '@/api/system'
import { useAuthStore } from '@/stores/auth'
import AppPagination from '@/components/AppPagination.vue'

const { t } = useI18n()
const store = useAuthStore()
const loading = ref(false)
const rows = ref<any[]>([])
const total = ref(0)
const allRoles = ref<any[]>([])

/** super_admin 跳过一切权限检查，只属于内置 admin：角色下拉里不提供（后端同样拒绝） */
const assignableRoles = computed(() => allRoles.value.filter(r => r.code !== 'super_admin'))
const query = reactive({ page: 1, size: 10, keyword: '', status: undefined as number | undefined })

/** 角色下拉的数据来自 /roles/all（需 role:list）：无权限就不发请求，角色相关 UI 一并隐藏 */
const canListRoles = computed(() => store.hasPerm('role:list'))

const dialogFormRef = ref()

/* 手机号 / 邮箱选填，填了才校验格式；手机号与后端 Formats.PHONE 同构（大陆 11 位，或 + 国家码国际格式） */
const formRules = computed(() => ({
  phone: [{ pattern: /^(1[3-9]\d{9}|\+[1-9]\d{6,14})$/, message: t('common.phoneInvalid'), trigger: 'blur' }],
  email: [{ type: 'email', message: t('common.emailInvalid'), trigger: ['blur', 'change'] }],
}))

const dialog = reactive({
  visible: false,
  isCreate: true,
  form: {} as Record<string, any>,
})
const rolesDialog = reactive({ visible: false, userId: '', roleIds: [] as string[] })
const pwdDialog = reactive({ visible: false, userId: '', password: '' })

async function load() {
  loading.value = true
  try {
    const data: any = await userApi.page({ ...query })
    rows.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}

async function loadRoles() {
  allRoles.value = (await roleApi.listAll()) as any
}

function openCreate() {
  dialog.isCreate = true
  dialog.form = { username: '', password: '', nickname: '', phone: '', email: '', roleIds: [] }
  dialog.visible = true
}

function openEdit(row: any) {
  dialog.isCreate = false
  dialog.form = { ...row }
  dialog.visible = true
}

async function save() {
  try {
    await dialogFormRef.value?.validate()
  } catch {
    return
  }
  if (dialog.isCreate) {
    await userApi.create(dialog.form)
  } else {
    await userApi.update({
      id: dialog.form.id,
      nickname: dialog.form.nickname,
      phone: dialog.form.phone,
      email: dialog.form.email,
      status: dialog.form.status,
    })
  }
  ElMessage.success(t('common.saved'))
  dialog.visible = false
  load()
}

async function openRoles(row: any) {
  rolesDialog.userId = row.id
  rolesDialog.roleIds = (await userApi.roleIds(row.id)) as string[]
  rolesDialog.visible = true
}

async function saveRoles() {
  await userApi.assignRoles(rolesDialog.userId, rolesDialog.roleIds)
  ElMessage.success(t('common.stored'))
  rolesDialog.visible = false
}

function openResetPwd(row: any) {
  pwdDialog.userId = row.id
  pwdDialog.password = ''
  pwdDialog.visible = true
}

async function savePwd() {
  if (pwdDialog.password.length < 8) {
    ElMessage.warning(t('user.pwdMin'))
    return
  }
  await userApi.resetPassword(pwdDialog.userId, pwdDialog.password)
  ElMessage.success(t('user.resetDone'))
  pwdDialog.visible = false
}

/** 解除密码连续错误导致的登录锁定（未锁定时无副作用） */
async function unlock(row: any) {
  await ElMessageBox.confirm(
    t('user.unlockConfirm', { name: row.username }),
    t('common.unlockTitle'),
    { type: 'info' },
  )
  await userApi.unlock(row.id)
  ElMessage.success(t('common.unlocked'))
}

async function remove(row: any) {
  await ElMessageBox.confirm(t('user.deleteConfirm', { name: row.username }), t('common.deleteTitle'), { type: 'warning' })
  await userApi.remove(row.id)
  ElMessage.success(t('common.deleted'))
  load()
}

onMounted(() => {
  load()
  if (canListRoles.value) loadRoles()
})
</script>
