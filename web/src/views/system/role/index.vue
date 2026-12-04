<template>
  <el-card>
    <div class="toolbar">
      <el-input
        v-model="query.keyword"
        placeholder="角色名称 / 编码"
        clearable
        style="width: 200px"
        @keyup.enter="load"
      />
      <el-button type="primary" @click="load">查询</el-button>
      <el-button v-perm="'role:create'" type="primary" plain @click="openCreate">新增角色</el-button>
    </div>

    <el-table :data="rows" v-loading="loading" stripe>
      <el-table-column prop="code" label="编码" width="160" />
      <el-table-column prop="name" label="名称" width="160" />
      <el-table-column prop="sort" label="排序" width="80" />
      <el-table-column label="状态" width="80">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'danger'">
            {{ row.status === 1 ? '启用' : '禁用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="remark" label="备注" min-width="160" />
      <el-table-column prop="createdAt" label="创建时间" width="170" />
      <el-table-column label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <el-button v-perm="'role:update'" link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button v-perm="'role:assign'" link type="primary" @click="openAssign(row)">分配权限</el-button>
          <el-button v-perm="'role:delete'" link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      class="pager"
      layout="total, prev, pager, next"
      :total="total"
      v-model:current-page="query.page"
      v-model:page-size="query.size"
      @change="load"
    />

    <el-dialog v-model="dialog.visible" :title="dialog.isCreate ? '新增角色' : '编辑角色'" width="480px">
      <el-form :model="dialog.form" label-width="80px">
        <el-form-item label="编码" required>
          <el-input v-model="dialog.form.code" :disabled="!dialog.isCreate" placeholder="如 ops" />
        </el-form-item>
        <el-form-item label="名称" required><el-input v-model="dialog.form.name" /></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="dialog.form.sort" :min="0" /></el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="dialog.form.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="dialog.form.remark" type="textarea" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="assign.visible" title="分配权限（菜单 + 按钮权限点）" width="520px">
      <el-tree
        ref="treeRef"
        :data="menuTree"
        node-key="id"
        show-checkbox
        default-expand-all
        :props="{ label: 'name', children: 'children' }"
      />
      <template #footer>
        <el-button @click="assign.visible = false">取消</el-button>
        <el-button type="primary" @click="saveAssign">保存</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { roleApi, menuApi } from '@/api/system'

const loading = ref(false)
const rows = ref<any[]>([])
const total = ref(0)
const menuTree = ref<any[]>([])
const treeRef = ref()
const query = reactive({ page: 1, size: 10, keyword: '' })

const dialog = reactive({
  visible: false,
  isCreate: true,
  form: {} as Record<string, any>,
})
const assign = reactive({ visible: false, roleId: 0 })

async function load() {
  loading.value = true
  try {
    const data: any = await roleApi.page({ ...query })
    rows.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}

async function loadMenus() {
  menuTree.value = (await menuApi.tree()) as any
}

function openCreate() {
  dialog.isCreate = true
  dialog.form = { code: '', name: '', sort: 0, status: 1, remark: '' }
  dialog.visible = true
}

function openEdit(row: any) {
  dialog.isCreate = false
  dialog.form = { ...row }
  dialog.visible = true
}

async function save() {
  if (dialog.isCreate) {
    await roleApi.create(dialog.form)
  } else {
    await roleApi.update(dialog.form)
  }
  ElMessage.success('保存成功')
  dialog.visible = false
  load()
}

async function openAssign(row: any) {
  assign.roleId = row.id
  assign.visible = true
  const ids = (await roleApi.menuIds(row.id)) as number[]
  // 勾选叶子节点即可（父级半选状态由组件计算，保存时会带上半选 key）
  const leafIds = collectLeafIds(menuTree.value, new Set(ids))
  setTimeout(() => treeRef.value?.setCheckedKeys(leafIds))
}

function collectLeafIds(nodes: any[], owned: Set<number>): number[] {
  const result: number[] = []
  for (const n of nodes) {
    if (n.children?.length) {
      result.push(...collectLeafIds(n.children, owned))
    } else if (owned.has(n.id)) {
      result.push(n.id)
    }
  }
  return result
}

async function saveAssign() {
  const checked = treeRef.value.getCheckedKeys()
  const half = treeRef.value.getHalfCheckedKeys()
  await roleApi.assignMenus(assign.roleId, [...checked, ...half])
  ElMessage.success('已保存')
  assign.visible = false
}

async function remove(row: any) {
  await ElMessageBox.confirm(`确定删除角色「${row.name}」？`, '删除确认', { type: 'warning' })
  await roleApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(() => {
  load()
  loadMenus()
})
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
.pager {
  margin-top: 12px;
  justify-content: flex-end;
}
</style>
