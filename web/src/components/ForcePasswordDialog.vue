<template>
  <el-dialog
    :model-value="store.mustChangePassword"
    :title="t('forcePwd.title')"
    width="440px"
    :show-close="false"
    :close-on-click-modal="false"
    :close-on-press-escape="false"
  >
    <PasswordFields ref="pwdRef" @submit="submit" />
    <template #footer>
      <el-button :loading="loggingOut" @click="onLogout">{{ t('layout.logout') }}</el-button>
      <el-button type="primary" :loading="changing" @click="submit">{{ t('profile.confirmChange') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import PasswordFields from '@/components/PasswordFields.vue'
import { useAuthStore } from '@/stores/auth'
import { authApi } from '@/api/system'
import { saveTokens } from '@/api/http'

/**
 * 默认密码强制修改：登录/刷新后 /me 返回 mustChangePassword=true 时弹出。
 * 不可关闭（无关闭按钮、点遮罩与 ESC 均无效），仅「改密成功」或「退出登录」两条出路；
 * 刷新页面也无济于事——标志由后端实时计算。
 */
const store = useAuthStore()
const router = useRouter()
const { t } = useI18n()

const pwdRef = ref<InstanceType<typeof PasswordFields>>()
const changing = ref(false)
const loggingOut = ref(false)

async function submit() {
  if (changing.value) return
  const payload = await pwdRef.value?.validate()
  if (!payload) return
  changing.value = true
  try {
    const tokens: any = await authApi.changePassword(payload)
    saveTokens(tokens)
    store.clearMustChangePassword()
    pwdRef.value?.reset()
    ElMessage.success(t('profile.pwdChanged'))
  } finally {
    changing.value = false
  }
}

async function onLogout() {
  loggingOut.value = true
  try {
    await store.logout()
    ElMessage.success(t('layout.loggedOut'))
    router.push('/login')
  } finally {
    loggingOut.value = false
  }
}
</script>
