<template>
  <div class="page">
    <section class="panel">
      <div class="panel-toolbar">
        <el-input
          v-model="query.keyword"
          placeholder="昵称"
          clearable
          style="width: 180px"
          :prefix-icon="Search"
          @keyup.enter="load"
        />
        <el-input
          v-model="query.phone"
          placeholder="手机号"
          clearable
          style="width: 160px"
          :prefix-icon="Iphone"
          @keyup.enter="load"
        />
        <el-select v-model="query.status" placeholder="状态" clearable style="width: 120px">
          <el-option label="正常" :value="1" />
          <el-option label="禁用" :value="0" />
        </el-select>
        <span class="spacer" />
        <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
      </div>

      <el-table :data="rows" v-loading="loading" class="iam-table">
        <el-table-column prop="id" label="ID" width="190" class-name="mono" />
        <el-table-column prop="nickname" label="昵称" min-width="110" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'danger'" class="dot">
              {{ row.status === 1 ? '正常' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="registeredIp" label="注册IP" width="130" class-name="mono" />
        <el-table-column prop="lastLoginAt" label="最后登录" width="170" class-name="mono" />
        <el-table-column prop="createdAt" label="注册时间" width="170" class-name="mono" />
        <el-table-column label="操作" width="320" fixed="right">
          <template #default="{ row }">
            <el-button v-perm="'member:update'" link :type="row.status === 1 ? 'danger' : 'success'" @click="toggleStatus(row)">
              {{ row.status === 1 ? '禁用' : '启用' }}
            </el-button>
            <el-button v-perm="'member:resetpwd'" link type="warning" @click="openResetPwd(row)">重置密码</el-button>
            <el-button v-perm="'member:unlock'" link type="info" @click="unlock(row)">解锁</el-button>
            <el-button v-perm="'member:list'" link type="primary" @click="openAuths(row)">身份</el-button>
            <el-button v-perm="'member:log'" link type="info" @click="openLogs(row)">日志</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="panel-foot">
        <el-pagination
          layout="total, prev, pager, next, sizes"
          :total="total"
          v-model:current-page="query.page"
          v-model:page-size="query.size"
          @change="load"
        />
      </div>
    </section>

    <el-dialog v-model="pwdDialog.visible" title="重置会员密码" width="400px">
      <el-input v-model="pwdDialog.password" type="password" show-password placeholder="6-32位新密码" />
      <template #footer>
        <el-button @click="pwdDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="savePwd">确定</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="authsDrawer.visible" title="登录身份" size="480px">
      <el-table :data="authsDrawer.rows" class="iam-table">
        <el-table-column label="类型" width="90">
          <template #default="{ row }">
            <el-tag size="small">{{ { phone: '手机号', email: '邮箱', wechat: '微信' }[row.identityType] || row.identityType }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="identifier" label="标识" min-width="150" class-name="mono" />
        <el-table-column label="操作" width="80">
          <template #default="{ row }">
            <el-button v-perm="'member:unbind'" link type="danger" @click="unbind(row)">解绑</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <el-drawer v-model="logsDrawer.visible" title="登录日志" size="640px">
      <el-table :data="logsDrawer.rows" size="small" class="iam-table">
        <el-table-column prop="identityType" label="方式" width="80" />
        <el-table-column prop="identifier" label="账号" min-width="130" class-name="mono" />
        <el-table-column prop="ip" label="IP" width="120" class-name="mono" />
        <el-table-column label="结果" width="80">
          <template #default="{ row }">
            <el-tag :type="row.success === 1 ? 'success' : 'danger'" size="small" class="dot">
              {{ row.success === 1 ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="failReason" label="失败原因" width="110" />
        <el-table-column prop="createdAt" label="时间" width="165" class-name="mono" />
      </el-table>
      <el-pagination
        class="drawer-pager"
        layout="total, prev, pager, next"
        :total="logsDrawer.total"
        v-model:current-page="logsDrawer.page"
        :page-size="10"
        @change="loadLogs"
      />
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Iphone, Search } from '@element-plus/icons-vue'
import { memberApi } from '@/api/system'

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

const pwdDialog = reactive({ visible: false, memberId: 0, password: '' })
const authsDrawer = reactive({ visible: false, memberId: 0, rows: [] as any[] })
const logsDrawer = reactive({
  visible: false,
  memberId: 0,
  rows: [] as any[],
  total: 0,
  page: 1,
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
    next === 0 ? `禁用后「${row.nickname}」将立即无法刷新登录` : `启用「${row.nickname}」？`,
    '确认',
    { type: 'warning' },
  )
  await memberApi.updateStatus(row.id, next)
  ElMessage.success('已更新')
  load()
}

function openResetPwd(row: any) {
  pwdDialog.memberId = row.id
  pwdDialog.password = ''
  pwdDialog.visible = true
}

async function savePwd() {
  if (pwdDialog.password.length < 6) {
    ElMessage.warning('密码至少 6 位')
    return
  }
  await memberApi.resetPassword(pwdDialog.memberId, pwdDialog.password)
  ElMessage.success('已重置')
  pwdDialog.visible = false
}

/** 解除密码连续错误导致的登录锁定（未锁定时无副作用） */
async function unlock(row: any) {
  await ElMessageBox.confirm(
    `解除会员「${row.nickname}」的登录锁定并清空失败次数？`,
    '解锁确认',
    { type: 'info' },
  )
  await memberApi.unlock(row.id)
  ElMessage.success('已解锁')
}

async function openAuths(row: any) {
  authsDrawer.memberId = row.id
  authsDrawer.rows = (await memberApi.auths(row.id)) as any
  authsDrawer.visible = true
}

async function unbind(auth: any) {
  await ElMessageBox.confirm('解绑后该身份无法再登录此账号，确定？', '解绑确认', { type: 'warning' })
  await memberApi.unbind(authsDrawer.memberId, auth.id)
  ElMessage.success('已解绑')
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
    size: 10,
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
