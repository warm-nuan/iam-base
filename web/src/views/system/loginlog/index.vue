<template>
  <div class="page">
    <section class="panel">
      <div class="panel-toolbar">
        <el-input
          v-model="query.username"
          :placeholder="t('common.username')"
          clearable
          style="width: 160px"
          :prefix-icon="Search"
          @keyup.enter="load"
        />
        <el-select v-model="query.success" :placeholder="t('common.result')" clearable style="width: 110px">
          <el-option :label="t('common.success')" :value="1" />
          <el-option :label="t('common.fail')" :value="0" />
        </el-select>
        <span class="spacer" />
        <el-button type="primary" plain :icon="Search" @click="load">{{ t('common.search') }}</el-button>
      </div>

      <el-table :data="rows" v-loading="loading" class="iam-table"
                :tooltip-options="{ appendTo: 'body' }">
        <el-table-column prop="createdAt" :label="t('common.time')" width="170" class-name="mono" />
        <el-table-column prop="username" :label="t('common.username')" min-width="120" class-name="mono" />
        <el-table-column prop="userId" :label="t('loginlog.userId')" width="190" class-name="mono">
          <template #default="{ row }">
            {{ row.userId || '—' }}
          </template>
        </el-table-column>
        <el-table-column prop="ip" :label="t('common.ip')" width="130" class-name="mono" />
        <el-table-column prop="userAgent" :label="t('loginlog.userAgent')" min-width="220" show-overflow-tooltip />
        <el-table-column :label="t('common.result')" width="80">
          <template #default="{ row }">
            <el-tag :type="row.success === 1 ? 'success' : 'danger'" class="dot">
              {{ row.success === 1 ? t('common.success') : t('common.fail') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="failReason" :label="t('loginlog.failReason')" min-width="200" show-overflow-tooltip />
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
