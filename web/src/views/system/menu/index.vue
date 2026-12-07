<template>
  <div class="page">
    <section class="panel">
      <div class="panel-toolbar">
        <el-button v-perm="'menu:create'" type="primary" :icon="Plus" @click="openCreate(0)">
          新增根节点
        </el-button>
        <el-button :icon="Refresh" @click="load">刷新</el-button>
        <span class="spacer" />
        <span class="toolbar-hint">页面组件路径对应 web/src/views/ 下的文件</span>
      </div>

      <el-table :data="tree" v-loading="loading" row-key="id" :expand-row-keys="expandedKeys" class="iam-table">
        <el-table-column prop="name" label="名称" width="200" />
        <el-table-column label="类型" width="90">
          <template #default="{ row }">
            <el-tag :type="['info', 'primary', 'warning'][row.menuType - 1] || 'info'">
              {{ { 1: '目录', 2: '菜单', 3: '按钮' }[row.menuType] || row.menuType }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="path" label="路由地址" min-width="140" class-name="mono" />
        <el-table-column prop="component" label="组件路径" min-width="160" class-name="mono" />
        <el-table-column prop="perms" label="权限标识" min-width="130">
          <template #default="{ row }">
            <el-tag v-if="row.perms" size="small" class="mono">{{ row.perms }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="sort" label="排序" width="70" />
        <el-table-column label="可见" width="70">
          <template #default="{ row }">
            <el-icon v-if="row.visible === 1" color="#34d399"><CircleCheckFilled /></el-icon>
            <el-icon v-else color="#5d6b84"><Hide /></el-icon>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.menuType !== 3" v-perm="'menu:create'" link type="primary" @click="openCreate(row.id)">
              加子项
            </el-button>
            <el-button v-perm="'menu:update'" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-perm="'menu:delete'" link type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="dialog.visible" :title="dialog.form.id ? '编辑菜单' : '新增菜单'" width="560px">
      <el-form :model="dialog.form" label-width="90px">
        <el-form-item label="上级">
          <el-tree-select
            v-model="dialog.form.parentId"
            :data="parentOptions"
            node-key="id"
            check-strictly
            :props="{ label: 'name', children: 'children' }"
            default-expand-all
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="类型" required>
          <el-radio-group v-model="dialog.form.menuType">
            <el-radio-button :value="1">目录</el-radio-button>
            <el-radio-button :value="2">菜单</el-radio-button>
            <el-radio-button :value="3">按钮</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="名称" required><el-input v-model="dialog.form.name" /></el-form-item>
        <template v-if="dialog.form.menuType !== 3">
          <el-form-item label="路由地址" required>
            <el-input v-model="dialog.form.path" placeholder="如 /system/user" />
          </el-form-item>
        </template>
        <template v-if="dialog.form.menuType === 2">
          <el-form-item label="组件路径" required>
            <el-input v-model="dialog.form.component" placeholder="如 system/user/index（对应 web/src/views/）" />
          </el-form-item>
        </template>
        <el-form-item v-if="dialog.form.menuType !== 1" label="权限标识">
          <el-input v-model="dialog.form.perms" placeholder="如 user:list（按钮必填，菜单可留空）" />
        </el-form-item>
        <el-form-item v-if="dialog.form.menuType !== 3" label="图标">
          <el-input v-model="dialog.form.icon" placeholder="Element Plus 图标名，如 Setting" />
        </el-form-item>
        <el-form-item label="排序"><el-input-number v-model="dialog.form.sort" :min="0" /></el-form-item>
        <el-form-item label="可见">
          <el-switch v-model="dialog.form.visible" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { menuApi } from '@/api/system'

const loading = ref(false)
const tree = ref<any[]>([])
const dialog = reactive({ visible: false, form: {} as Record<string, any> })

/** 默认只展开一级菜单（根节点），二级及以下保持折叠 */
const expandedKeys = computed(() => tree.value.map(node => node.id))

const parentOptions = computed(() => withRoot(tree.value))

function withRoot(nodes: any[]): any[] {
  return [{ id: 0, name: '根节点', children: nodes }]
}

async function load() {
  loading.value = true
  try {
    tree.value = (await menuApi.tree()) as any
  } finally {
    loading.value = false
  }
}

function openCreate(parentId: number) {
  dialog.form = {
    parentId,
    name: '',
    menuType: parentId === 0 ? 1 : 3,
    path: '',
    component: '',
    perms: '',
    icon: '',
    sort: 0,
    visible: 1,
    status: 1,
  }
  dialog.visible = true
}

function openEdit(row: any) {
  dialog.form = { ...row, children: undefined }
  dialog.visible = true
}

async function save() {
  const form = { ...dialog.form }
  delete form.children
  if (form.menuType === 3) {
    form.path = ''
    form.component = ''
    form.icon = ''
  }
  if (form.id) {
    await menuApi.update(form)
  } else {
    await menuApi.create(form)
  }
  ElMessage.success('保存成功。新菜单需要分配给角色后对用户生效')
  dialog.visible = false
  load()
}

async function remove(row: any) {
  await ElMessageBox.confirm(`确定删除「${row.name}」？`, '删除确认', { type: 'warning' })
  await menuApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>

<style scoped>
.toolbar-hint {
  font-size: 12px;
  color: var(--iam-text-3);
}
</style>
