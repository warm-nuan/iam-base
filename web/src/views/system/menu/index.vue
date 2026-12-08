<template>
  <div class="page">
    <section class="panel">
      <div class="panel-toolbar">
        <el-button v-perm="'menu:create'" type="primary" :icon="Plus" @click="openCreate(0)">
          {{ t('menu.createRoot') }}
        </el-button>
        <el-button :icon="Refresh" @click="load">{{ t('common.refresh') }}</el-button>
        <span class="spacer" />
        <span class="toolbar-hint">{{ t('menu.hint') }}</span>
      </div>

      <el-table :data="tree" v-loading="loading" row-key="id" :expand-row-keys="expandedKeys" class="iam-table">
        <el-table-column prop="name" :label="t('menu.name')" width="200" />
        <el-table-column :label="t('menu.type')" width="90">
          <template #default="{ row }">
            <el-tag :type="['info', 'primary', 'warning'][row.menuType - 1] || 'info'">
              {{ typeLabel(row.menuType) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="path" :label="t('menu.path')" min-width="140" class-name="mono" />
        <el-table-column prop="component" :label="t('menu.component')" min-width="160" class-name="mono" />
        <el-table-column prop="perms" :label="t('menu.perms')" min-width="130">
          <template #default="{ row }">
            <el-tag v-if="row.perms" size="small" class="mono">{{ row.perms }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="sort" :label="t('common.sort')" width="70" />
        <el-table-column :label="t('menu.visible')" width="70">
          <template #default="{ row }">
            <el-icon v-if="row.visible === 1" color="#34d399"><CircleCheckFilled /></el-icon>
            <el-icon v-else color="#5d6b84"><Hide /></el-icon>
          </template>
        </el-table-column>
        <el-table-column :label="t('common.action')" width="240" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.menuType !== 3" v-perm="'menu:create'" link type="primary" @click="openCreate(row.id)">
              {{ t('menu.addChild') }}
            </el-button>
            <el-button v-perm="'menu:update'" link type="primary" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
            <el-button v-perm="'menu:delete'" link type="danger" @click="remove(row)">{{ t('common.remove') }}</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="dialog.visible" :title="dialog.form.id ? t('menu.editTitle') : t('menu.createTitle')" width="560px">
      <el-form :model="dialog.form" label-width="90px">
        <el-form-item :label="t('menu.parent')">
          <el-tree-select
            v-model="dialog.form.parentId"
            :data="parentOptions"
            node-key="id"
            check-strictly
            :props="{ label: 'name', children: 'children', disabled: 'disabled' }"
            default-expand-all
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item :label="t('menu.type')" required>
          <el-radio-group v-model="dialog.form.menuType">
            <el-radio-button :value="1">{{ t('menu.typeDir') }}</el-radio-button>
            <el-radio-button :value="2">{{ t('menu.typeMenu') }}</el-radio-button>
            <el-radio-button :value="3">{{ t('menu.typeButton') }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item :label="t('menu.name')" required><el-input v-model="dialog.form.name" /></el-form-item>
        <template v-if="dialog.form.menuType !== 3">
          <el-form-item :label="t('menu.path')" required>
            <el-input v-model="dialog.form.path" :placeholder="t('menu.pathPh')" />
          </el-form-item>
        </template>
        <template v-if="dialog.form.menuType === 2">
          <el-form-item :label="t('menu.component')" required>
            <el-input v-model="dialog.form.component" :placeholder="t('menu.compPh')" />
          </el-form-item>
        </template>
        <el-form-item v-if="dialog.form.menuType !== 1" :label="t('menu.perms')">
          <el-input v-model="dialog.form.perms" :placeholder="t('menu.permsPh')" />
        </el-form-item>
        <el-form-item v-if="dialog.form.menuType !== 3" :label="t('menu.icon')">
          <el-input v-model="dialog.form.icon" :placeholder="t('menu.iconPh')" />
        </el-form-item>
        <el-form-item :label="t('common.sort')"><el-input-number v-model="dialog.form.sort" :min="0" /></el-form-item>
        <el-form-item :label="t('menu.visible')">
          <el-switch v-model="dialog.form.visible" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" @click="save">{{ t('common.save') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { menuApi } from '@/api/system'

const { t } = useI18n()
const loading = ref(false)
const tree = ref<any[]>([])
const dialog = reactive({ visible: false, form: {} as Record<string, any> })

/** 菜单类型文案：1 目录 / 2 菜单 / 3 按钮 */
function typeLabel(menuType: number): string {
  const key = ({ 1: 'menu.typeDir', 2: 'menu.typeMenu', 3: 'menu.typeButton' } as Record<number, string>)[menuType]
  return key ? t(key) : String(menuType)
}

/** 默认只展开一级菜单（根节点），二级及以下保持折叠 */
const expandedKeys = computed(() => tree.value.map(node => node.id))

const parentOptions = computed(() => withRoot(tree.value))

/**
 * 根节点 + 整棵树。编辑时把「自己及自己的子孙」标成不可选：
 * 上级选成自己的后代会成环，成环的菜单从所有树里消失，连本页都看不到，只能改库恢复。
 */
function withRoot(nodes: any[]): any[] {
  const editingId = dialog.form.id
  const mark = (list: any[], underSelf: boolean): any[] =>
    list.map(n => {
      const disabled = underSelf || n.id === editingId
      return { ...n, disabled, children: n.children?.length ? mark(n.children, disabled) : n.children }
    })
  return [{ id: 0, name: t('menu.root'), disabled: editingId === 0, children: mark(nodes, false) }]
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
  ElMessage.success(t('menu.savedHint'))
  dialog.visible = false
  load()
}

async function remove(row: any) {
  await ElMessageBox.confirm(t('common.confirmDeleteName', { name: row.name }), t('common.deleteTitle'), { type: 'warning' })
  await menuApi.remove(row.id)
  ElMessage.success(t('common.deleted'))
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
