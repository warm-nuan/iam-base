<template>
  <div class="page">
    <section class="panel">
      <div class="panel-toolbar">
        <el-input
          v-model="query.keyword"
          :placeholder="t('member.keywordPh')"
          clearable
          style="width: 180px"
          :prefix-icon="Search"
          @keyup.enter="load"
        />
        <el-input
          v-model="query.phone"
          :placeholder="t('member.phonePh')"
          clearable
          style="width: 160px"
          :prefix-icon="Iphone"
          @keyup.enter="load"
        />
        <el-select v-model="query.status" :placeholder="t('common.status')" clearable style="width: 120px">
          <el-option :label="t('common.normal')" :value="1" />
          <el-option :label="t('common.disabled')" :value="0" />
        </el-select>
        <span class="spacer" />
        <el-button type="primary" plain :icon="Search" @click="load">{{ t('common.search') }}</el-button>
      </div>

      <el-table :data="rows" v-loading="loading" class="iam-table">
        <el-table-column prop="id" label="ID" width="190" class-name="mono" />
        <el-table-column prop="nickname" :label="t('common.nickname')" min-width="110" />
        <el-table-column :label="t('common.status')" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'danger'" class="dot">
              {{ row.status === 1 ? t('common.normal') : t('common.disabled') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="registeredIp" :label="t('member.registeredIp')" width="130" class-name="mono" />
        <el-table-column prop="lastLoginAt" :label="t('member.lastLogin')" width="170" class-name="mono" />
        <el-table-column prop="createdAt" :label="t('member.registeredAt')" width="170" class-name="mono" />
        <el-table-column :label="t('common.action')" width="320" fixed="right">
          <template #default="{ row }">
            <el-button v-perm="'member:update'" link :type="row.status === 1 ? 'danger' : 'success'" @click="toggleStatus(row)">
              {{ row.status === 1 ? t('member.disable') : t('member.enable') }}
            </el-button>
            <el-button v-perm="'member:resetpwd'" link type="warning" @click="openResetPwd(row)">{{ t('user.resetPwd') }}</el-button>
            <el-button v-perm="'member:unlock'" link type="info" @click="unlock(row)">{{ t('user.unlock') }}</el-button>
            <el-button v-perm="'member:list'" link type="primary" @click="openAuths(row)">{{ t('member.auths') }}</el-button>
            <el-button v-perm="'member:log'" link type="info" @click="openLogs(row)">{{ t('member.logs') }}</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="panel-foot">
        <AppPagination :total="total" v-model:page="query.page" v-model:size="query.size" @change="load" />
      </div>
    </section>

    <el-dialog v-model="pwdDialog.visible" :title="t('member.resetPwdTitle')" width="400px">
      <el-input v-model="pwdDialog.password" type="password" show-password :placeholder="t('member.newPwdPh')" />
      <template #footer>
        <el-button @click="pwdDialog.visible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" @click="savePwd">{{ t('common.confirm') }}</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="authsDrawer.visible" :title="t('member.authsTitle')" size="480px">
      <el-table :data="authsDrawer.rows" class="iam-table">
        <el-table-column :label="t('member.identityType')" width="90">
          <template #default="{ row }">
            <el-tag size="small">{{ identityLabel(row.identityType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="identifier" :label="t('member.identifier')" min-width="150" class-name="mono" />
        <el-table-column :label="t('common.action')" width="80">
          <template #default="{ row }">
            <el-button v-perm="'member:unbind'" link type="danger" @click="unbind(row)">{{ t('member.unbind') }}</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <el-drawer v-model="logsDrawer.visible" :title="t('member.logsTitle')" size="640px">
      <el-table :data="logsDrawer.rows" size="small" class="iam-table">
        <el-table-column prop="identityType" :label="t('member.method')" width="80" />
        <el-table-column prop="identifier" :label="t('member.account')" min-width="130" class-name="mono" />
        <el-table-column prop="ip" :label="t('common.ip')" width="120" class-name="mono" />
        <el-table-column :label="t('common.result')" width="80">
          <template #default="{ row }">
            <el-tag :type="row.success === 1 ? 'success' : 'danger'" size="small" class="dot">
              {{ row.success === 1 ? t('common.success') : t('common.fail') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="failReason" :label="t('member.failReason')" width="110" />
        <el-table-column prop="createdAt" :label="t('common.time')" width="165" class-name="mono" />
      </el-table>
      <AppPagination
        class="drawer-pager"
        :total="logsDrawer.total"
        v-model:page="logsDrawer.page"
        v-model:size="logsDrawer.size"
        @change="loadLogs"
      />
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Iphone, Search } from '@element-plus/icons-vue'
import { memberApi } from '@/api/system'
import AppPagination from '@/components/AppPagination.vue'

const { t } = useI18n()
const loading = ref(false)
const rows = ref<any[]>([])
const total = ref(0)
const query = reactive({
  page: 1,
  size: 10,
  keyword: '',
  phone: '',
  status: undefined as number | undefined,
})

const pwdDialog = reactive({ visible: false, memberId: '', password: '' })
const authsDrawer = reactive({ visible: false, memberId: '', rows: [] as any[] })
const logsDrawer = reactive({
  visible: false,
  memberId: '',
  rows: [] as any[],
  total: 0,
  page: 1,
  size: 10,
})

async function load() {
  loading.value = true
  try {
    const data: any = await memberApi.page({ ...query })
    rows.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}

async function toggleStatus(row: any) {
  const next = row.status === 1 ? 0 : 1
  await ElMessageBox.confirm(
    next === 0 ? t('member.disableConfirm', { name: row.nickname }) : t('member.enableConfirm', { name: row.nickname }),
    t('member.confirmTitle'),
    { type: 'warning' },
  )
  await memberApi.updateStatus(row.id, next)
  ElMessage.success(t('member.updated'))
  load()
}

function openResetPwd(row: any) {
  pwdDialog.memberId = row.id
  pwdDialog.password = ''
  pwdDialog.visible = true
}

async function savePwd() {
  if (pwdDialog.password.length < 6) {
    ElMessage.warning(t('member.pwdMin'))
    return
  }
  await memberApi.resetPassword(pwdDialog.memberId, pwdDialog.password)
  ElMessage.success(t('member.resetDone'))
  pwdDialog.visible = false
}

/** 解除密码连续错误导致的登录锁定（未锁定时无副作用） */
async function unlock(row: any) {
  await ElMessageBox.confirm(
    t('member.unlockConfirm', { name: row.nickname }),
    t('common.unlockTitle'),
    { type: 'info' },
  )
  await memberApi.unlock(row.id)
  ElMessage.success(t('common.unlocked'))
}

async function openAuths(row: any) {
  authsDrawer.memberId = row.id
  authsDrawer.rows = (await memberApi.auths(row.id)) as any
  authsDrawer.visible = true
}

/** 身份类型文案：phone / email / wechat */
function identityLabel(type: string): string {
  const key = ({ phone: 'member.identityPhone', email: 'member.identityEmail', wechat: 'member.identityWechat' } as Record<string, string>)[type]
  return key ? t(key) : type
}

async function unbind(auth: any) {
  await ElMessageBox.confirm(t('member.unbindConfirm'), t('member.unbindTitle'), { type: 'warning' })
  await memberApi.unbind(authsDrawer.memberId, auth.id)
  ElMessage.success(t('member.unbound'))
  authsDrawer.rows = (await memberApi.auths(authsDrawer.memberId)) as any
}

async function openLogs(row: any) {
  logsDrawer.memberId = row.id
  logsDrawer.page = 1
  logsDrawer.visible = true
  loadLogs()
}

async function loadLogs() {
  const data: any = await memberApi.loginLogs(logsDrawer.memberId, {
    page: logsDrawer.page,
    size: logsDrawer.size,
  })
  logsDrawer.rows = data.records
  logsDrawer.total = data.total
}

onMounted(load)
</script>

<style scoped>
.drawer-pager {
  margin-top: 14px;
  justify-content: flex-end;
}
</style>
