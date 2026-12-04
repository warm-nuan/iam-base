<template>
  <div class="login-page">
    <el-card class="card">
      <h2 class="title">iam-base 管理后台</h2>
      <el-form :model="form" @keyup.enter="submit">
        <el-form-item>
          <el-input v-model="form.username" placeholder="用户名" size="large">
            <template #prefix><el-icon><User /></el-icon></template>
          </el-input>
        </el-form-item>
        <el-form-item>
          <el-input
            v-model="form.password"
            type="password"
            placeholder="密码"
            size="large"
            show-password
          >
            <template #prefix><el-icon><Lock /></el-icon></template>
          </el-input>
        </el-form-item>
        <el-button type="primary" size="large" class="btn" :loading="loading" @click="submit">
          登 录
        </el-button>
      </el-form>
      <p class="hint">默认账号 admin / 123456，登录后请修改</p>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api/system'
import { saveTokens } from '@/api/http'

const router = useRouter()
const loading = ref(false)
const form = reactive({ username: '', password: '' })

async function submit() {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    const data: any = await authApi.login({ ...form })
    saveTokens(data)
    ElMessage.success('登录成功')
    router.push('/')
  } catch {
    /* 错误信息已由拦截器提示 */
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #1677ff10, #001529);
  background-color: #f0f2f5;
}
.card {
  width: 380px;
}
.title {
  text-align: center;
  margin: 8px 0 24px;
}
.btn {
  width: 100%;
}
.hint {
  color: #999;
  font-size: 12px;
  text-align: center;
  margin-bottom: 0;
}
</style>
