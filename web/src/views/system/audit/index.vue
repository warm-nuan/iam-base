<template>
  <div class="page">
    <section class="panel">
      <div class="panel-toolbar">
        <el-input
          v-model="query.username"
          placeholder="用户名"
          clearable
          style="width: 150px"
          :prefix-icon="Search"
          @keyup.enter="load"
        />
        <el-input
          v-model="query.module"
          placeholder="模块（如 用户管理）"
          clearable
          style="width: 180px"
          @keyup.enter="load"
        />
        <el-select v-model="query.status" placeholder="结果" clearable style="width: 110px">
          <el-option label="成功" :value="1" />
          <el-option label="失败" :value="0" />
        </el-select>
        <span class="spacer" />
        <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
      </div>

      <el-table :data="rows" v-loading="loading" class="iam-table"
                :tooltip-options="{ popperClass: 'iam-json-tip', appendTo: 'body' }">
        <el-table-column prop="createdAt" label="时间" width="170" class-name="mono" />
        <el-table-column prop="username" label="用户" width="120">
          <template #default="{ row }">
            {{ row.username || '—' }}
          </template>
        </el-table-column>
        <el-table-column prop="module" label="模块" width="110" />
        <el-table-column prop="action" label="操作" width="120" />
        <el-table-column label="结果" width="80">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'danger'" class="dot">
              {{ row.status === 1 ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="ip" label="IP" width="130" class-name="mono" />
        <el-table-column prop="method" label="方法" width="76" class-name="mono" />
        <el-table-column prop="uri" label="接口" min-width="190" class-name="mono" />
        <el-table-column prop="detail" label="详情" min-width="260" class-name="mono" show-overflow-tooltip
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
import { Search } from '@element-plus/icons-vue'
import { logApi } from '@/api/system'
import AppPagination from '@/components/AppPagination.vue'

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
