<template>
  <div class="page">
    <section class="panel">
      <div class="panel-toolbar">
        <el-input
          v-model="query.keyword"
          :placeholder="t('role.keywordPh')"
          clearable
          style="width: 220px"
          :prefix-icon="Search"
          @keyup.enter="load"
        />
        <span class="spacer" />
        <el-button type="primary" plain :icon="Search" @click="load">{{ t('common.search') }}</el-button>
        <el-button v-perm="'role:create'" type="primary" :icon="Plus" @click="openCreate">
          {{ t('role.create') }}
        </el-button>
      </div>

      <el-table :data="rows" v-loading="loading" class="iam-table">
        <el-table-column prop="code" :label="t('role.code')" width="160" class-name="mono" />
        <el-table-column prop="name" :label="t('role.name')" min-width="130" />
        <el-table-column prop="sort" :label="t('common.sort')" width="80" />
        <el-table-column :label="t('common.status')" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'danger'" class="dot">
              {{ row.status === 1 ? t('common.enabled') : t('common.disabled') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remark" :label="t('common.remark')" min-width="150" />
        <el-table-column prop="createdAt" :label="t('common.createdAt')" width="170" class-name="mono" />
        <el-table-column :label="t('common.action')" width="200" fixed="right">
          <template #default="{ row }">
            <el-button v-perm="'role:update'" link type="primary" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
            <el-button v-if="canListMenus" v-perm="'role:assign'" link type="primary" @click="openAssign(row)">{{ t('role.assignPerms') }}</el-button>
            <el-button v-perm="'role:delete'" link type="danger" @click="remove(row)">{{ t('common.remove') }}</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="panel-foot">
        <AppPagination :total="total" v-model:page="query.page" v-model:size="query.size" @change="load" />
      </div>
    </section>

    <el-dialog v-model="dialog.visible" :title="dialog.isCreate ? t('role.create') : t('role.editTitle')" width="500px">
      <el-form :model="dialog.form" label-width="80px">
        <el-form-item :label="t('role.code')" required>
          <el-input v-model="dialog.form.code" :disabled="!dialog.isCreate" :placeholder="t('role.codePh')" />
        </el-form-item>
        <el-form-item :label="t('role.name')" required><el-input v-model="dialog.form.name" /></el-form-item>
        <el-form-item :label="t('common.sort')"><el-input-number v-model="dialog.form.sort" :min="0" /></el-form-item>
        <el-form-item :label="t('common.status')">
          <el-switch v-model="dialog.form.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
        <el-form-item :label="t('common.remark')"><el-input v-model="dialog.form.remark" type="textarea" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" @click="save">{{ t('common.save') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="assign.visible" :title="t('role.assignTitle')" width="540px">
      <el-tree
        ref="treeRef"
        :data="menuTree"
        node-key="id"
        show-checkbox
        default-expand-all
        :props="{ label: menuLabel, children: 'children' }"
      />
      <template #footer>
        <el-button @click="assign.visible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" @click="saveAssign">{{ t('common.save') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search } from '@element-plus/icons-vue'
import { roleApi, menuApi } from '@/api/system'
import { useAuthStore } from '@/stores/auth'
import { menuLabel } from '@/i18n'
import AppPagination from '@/components/AppPagination.vue'

const { t } = useI18n()
const store = useAuthStore()
const loading = ref(false)
const rows = ref<any[]>([])
const total = ref(0)
const menuTree = ref<any[]>([])
const treeRef = ref()
const query = reactive({ page: 1, size: 10, keyword: '' })

/** 权限树数据来自 /menus（需 menu:list）：无权限就不发请求，「分配权限」入口一并隐藏——
 *  树为空时保存会把角色绑定清空，绝不能在缺数据的状态下打开该弹窗 */
const canListMenus = computed(() => store.hasPerm('menu:list'))

const dialog = reactive({
  visible: false,
  isCreate: true,
  form: {} as Record<string, any>,
})
const assign = reactive({ visible: false, roleId: '' })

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
  ElMessage.success(t('common.saved'))
  dialog.visible = false
  load()
}

async function openAssign(row: any) {
  assign.roleId = row.id
  assign.visible = true
  const ids = (await roleApi.menuIds(row.id)) as string[]
  // 勾选叶子节点即可（父级半选状态由组件计算，保存时会带上半选 key）
  const leafIds = collectLeafIds(menuTree.value, new Set(ids))
  setTimeout(() => treeRef.value?.setCheckedKeys(leafIds))
}

function collectLeafIds(nodes: any[], owned: Set<string>): string[] {
  const result: string[] = []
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
  ElMessage.success(t('common.stored'))
  assign.visible = false
}

async function remove(row: any) {
  await ElMessageBox.confirm(t('role.deleteConfirm', { name: row.name }), t('common.deleteTitle'), { type: 'warning' })
  await roleApi.remove(row.id)
  ElMessage.success(t('common.deleted'))
  load()
}

onMounted(() => {
  load()
  if (canListMenus.value) loadMenus()
})
</script>
