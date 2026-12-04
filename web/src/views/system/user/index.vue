<template>
  <div class="page">
    <section class="panel">
      <div class="panel-toolbar">
        <el-input
          v-model="query.keyword"
          placeholder="用户名 / 昵称"
          clearable
          style="width: 220px"
          :prefix-icon="Search"
          @keyup.enter="load"
        />
        <el-select v-model="query.status" placeholder="状态" clearable style="width: 120px">
          <el-option label="启用" :value="1" />
          <el-option label="禁用" :value="0" />
        </el-select>
        <span class="spacer" />
        <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
        <el-button v-perm="'user:create'" type="primary" :icon="Plus" @click="openCreate">
          新增用户
        </el-button>
      </div>

      <el-table :data="rows" v-loading="loading" class="iam-table">
        <el-table-column prop="username" label="用户名" min-width="110" />
        <el-table-column prop="nickname" label="昵称" min-width="110" />
        <el-table-column prop="phone" label="手机号" width="130" class-name="mono" />
        <el-table-column prop="email" label="邮箱" min-width="170" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'danger'" class="dot">
              {{ row.status === 1 ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建时间" width="170" class-name="mono" />
        <el-table-column label="操作" width="300" fixed="right">
          <template #default="{ row }">
            <el-button v-perm="'user:update'" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-perm="'user:update'" link type="primary" @click="openRoles(row)">分配角色</el-button>
            <el-button v-perm="'user:resetpwd'" link type="warning" @click="openResetPwd(row)">重置密码</el-button>
            <el-button v-perm="'user:unlock'" link type="info" @click="unlock(row)">解锁</el-button>
            <el-button v-perm="'user:delete'" link type="danger" @click="remove(row)">删除</el-button>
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

    <!-- 新增/编辑 -->
    <el-dialog v-model="dialog.visible" :title="dialog.isCreate ? '新增用户' : '编辑用户'" width="500px">
      <el-form :model="dialog.form" label-width="80px">
        <el-form-item label="用户名" required>
          <el-input v-model="dialog.form.username" :disabled="!dialog.isCreate" />
        </el-form-item>
        <el-form-item v-if="dialog.isCreate" label="密码" required>
          <el-input v-model="dialog.form.password" type="password" show-password placeholder="6-32位" />
        </el-form-item>
        <el-form-item label="昵称"><el-input v-model="dialog.form.nickname" /></el-form-item>
        <el-form-item label="手机号"><el-input v-model="dialog.form.phone" /></el-form-item>
        <el-form-item label="邮箱"><el-input v-model="dialog.form.email" /></el-form-item>
        <el-form-item v-if="dialog.isCreate" label="角色">
          <el-select v-model="dialog.form.roleIds" multiple style="width: 100%" placeholder="选择角色">
            <el-option v-for="r in allRoles" :key="r.id" :label="r.name" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!dialog.isCreate" label="状态">
          <el-switch v-model="dialog.form.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- 分配角色 -->
    <el-dialog v-model="rolesDialog.visible" title="分配角色" width="440px">
      <el-select v-model="rolesDialog.roleIds" multiple style="width: 100%" placeholder="选择角色">
        <el-option v-for="r in allRoles" :key="r.id" :label="r.name" :value="r.id" />
      </el-select>
      <template #footer>
        <el-button @click="rolesDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="saveRoles">保存</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码 -->
    <el-dialog v-model="pwdDialog.visible" title="重置密码" width="400px">
      <el-input v-model="pwdDialog.password" type="password" show-password placeholder="6-32位新密码" />
      <template #footer>
        <el-button @click="pwdDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="savePwd">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search } from '@element-plus/icons-vue'
import { userApi, roleApi } from '@/api/system'

const loading = ref(false)
const rows = ref<any[]>([])
const total = ref(0)
const allRoles = ref<any[]>([])
const query = reactive({ page: 1, size: 10, keyword: '', status: undefined as number | undefined })

const dialog = reactive({
  visible: false,
  isCreate: true,
  form: {} as Record<string, any>,
})
const rolesDialog = reactive({ visible: false, userId: 0, roleIds: [] as number[] })
const pwdDialog = reactive({ visible: false, userId: 0, password: '' })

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
  ElMessage.success('保存成功')
  dialog.visible = false
  load()
}

async function openRoles(row: any) {
  rolesDialog.userId = row.id
  rolesDialog.roleIds = (await userApi.roleIds(row.id)) as any
  rolesDialog.visible = true
}

async function saveRoles() {
  await userApi.assignRoles(rolesDialog.userId, rolesDialog.roleIds)
  ElMessage.success('已保存')
  rolesDialog.visible = false
}

function openResetPwd(row: any) {
  pwdDialog.userId = row.id
  pwdDialog.password = ''
  pwdDialog.visible = true
}

async function savePwd() {
  if (pwdDialog.password.length < 6) {
    ElMessage.warning('密码至少 6 位')
    return
  }
  await userApi.resetPassword(pwdDialog.userId, pwdDialog.password)
  ElMessage.success('已重置，该用户旧会话全部失效')
  pwdDialog.visible = false
}

/** 解除密码连续错误导致的登录锁定（未锁定时无副作用） */
async function unlock(row: any) {
  await ElMessageBox.confirm(
    `解除用户「${row.username}」的登录锁定并清空失败次数？`,
    '解锁确认',
    { type: 'info' },
  )
  await userApi.unlock(row.id)
  ElMessage.success('已解锁')
}

async function remove(row: any) {
  await ElMessageBox.confirm(`确定删除用户「${row.username}」？`, '删除确认', { type: 'warning' })
  await userApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(() => {
  load()
  loadRoles()
})
</script>
