<template>
  <div class="page">
    <section class="panel">
      <div class="panel-toolbar">
        <el-input
          v-model="query.username"
          placeholder="用户名"
          clearable
          style="width: 160px"
          :prefix-icon="Search"
          @keyup.enter="load"
        />
        <el-select v-model="query.success" placeholder="结果" clearable style="width: 110px">
          <el-option label="成功" :value="1" />
          <el-option label="失败" :value="0" />
        </el-select>
        <span class="spacer" />
        <el-button type="primary" plain :icon="Search" @click="load">查询</el-button>
      </div>

      <el-table :data="rows" v-loading="loading" class="iam-table"
                :tooltip-options="{ appendTo: 'body' }">
        <el-table-column prop="createdAt" label="时间" width="170" class-name="mono" />
        <el-table-column prop="username" label="用户名" min-width="120" class-name="mono" />
        <el-table-column prop="userId" label="用户ID" width="190" class-name="mono">
          <template #default="{ row }">
            {{ row.userId || '—' }}
          </template>
        </el-table-column>
        <el-table-column prop="ip" label="IP" width="130" class-name="mono" />
        <el-table-column prop="userAgent" label="浏览器标识" min-width="220" show-overflow-tooltip />
        <el-table-column label="结果" width="80">
          <template #default="{ row }">
            <el-tag :type="row.success === 1 ? 'success' : 'danger'" class="dot">
              {{ row.success === 1 ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="failReason" label="失败原因" min-width="200" show-overflow-tooltip />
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
  success: undefined as number | undefined,
})

async function load() {
  loading.value = true
  try {
    const data: any = await logApi.loginPage({ ...query })
    rows.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
