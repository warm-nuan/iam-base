<template>
  <div class="page">
    <section class="panel">
      <div class="panel-toolbar">
        <el-input
          v-model="query.username"
          :placeholder="t('audit.userPh')"
          clearable
          style="width: 150px"
          :prefix-icon="Search"
          @keyup.enter="load"
        />
        <el-input
          v-model="query.module"
          :placeholder="t('audit.modulePh')"
          clearable
          style="width: 180px"
          @keyup.enter="load"
        />
        <el-select v-model="query.status" :placeholder="t('common.result')" clearable style="width: 110px">
          <el-option :label="t('common.success')" :value="1" />
          <el-option :label="t('common.fail')" :value="0" />
        </el-select>
        <span class="spacer" />
        <el-button type="primary" plain :icon="Search" @click="load">{{ t('common.search') }}</el-button>
      </div>

      <el-table :data="rows" v-loading="loading" class="iam-table"
                :tooltip-options="{ popperClass: 'iam-json-tip', appendTo: 'body' }">
        <el-table-column prop="createdAt" :label="t('common.time')" width="170" class-name="mono" />
        <el-table-column prop="username" :label="t('audit.user')" width="120">
          <template #default="{ row }">
            {{ row.username || '—' }}
          </template>
        </el-table-column>
        <el-table-column prop="module" :label="t('audit.module')" width="110" />
        <el-table-column prop="action" :label="t('common.action')" width="120" />
        <el-table-column :label="t('common.result')" width="80">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'danger'" class="dot">
              {{ row.status === 1 ? t('common.success') : t('common.fail') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="ip" :label="t('common.ip')" width="130" class-name="mono" />
        <el-table-column prop="method" :label="t('audit.method')" width="76" class-name="mono" />
        <el-table-column prop="uri" :label="t('audit.uri')" min-width="190" class-name="mono" />
        <el-table-column prop="detail" :label="t('audit.detail')" min-width="260" class-name="mono" show-overflow-tooltip
                         :tooltip-formatter="prettyDetail" />
      </el-table>

      <div class="panel-foot">
        <AppPagination :total="total" v-model:page="query.page" v-model:size="query.size" @change="load" />
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Search } from '@element-plus/icons-vue'
import { logApi } from '@/api/system'
import AppPagination from '@/components/AppPagination.vue'

const { t } = useI18n()
const loading = ref(false)
const rows = ref<any[]>([])
const total = ref(0)
const query = reactive({
  page: 1,
  size: 10,
  username: '',
  module: '',
  status: undefined as number | undefined,
})

async function load() {
  loading.value = true
  try {
    const data: any = await logApi.auditPage({ ...query })
    rows.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}

/** 详情列 hover 提示:能解析成 JSON 就缩进美化,否则原样展示(注意 EP 传单个对象参数) */
function prettyDetail({ cellValue }: { row: any; column: any; cellValue: any }) {
  const raw = String(cellValue ?? '')
  try {
    const parsed = JSON.parse(raw)
    return typeof parsed === 'object' && parsed !== null
      ? JSON.stringify(parsed, null, 2)
      : raw
  } catch {
    return raw
  }
}

onMounted(load)
</script>
