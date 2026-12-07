<template>
  <el-dialog v-model="visible" :title="t('profile.title')" width="480px" @closed="onClosed">
    <el-tabs v-model="tab" class="profile-tabs">
      <el-tab-pane :label="t('profile.tabInfo')" name="info">
        <el-form
          ref="infoFormRef"
          :model="infoForm"
          :rules="infoRules"
          label-position="top"
          class="profile-form"
          @submit.prevent
        >
          <el-form-item :label="t('common.username')">
            <el-input :model-value="store.userInfo?.username" disabled class="mono" />
          </el-form-item>
          <el-form-item :label="t('common.nickname')" prop="nickname">
            <el-input v-model="infoForm.nickname" maxlength="64" :placeholder="t('profile.nicknamePh')" />
          </el-form-item>
          <el-form-item :label="t('common.phone')" prop="phone">
            <el-input v-model="infoForm.phone" maxlength="32" :placeholder="t('common.phonePh')" />
          </el-form-item>
          <el-form-item :label="t('common.email')" prop="email">
            <el-input v-model="infoForm.email" maxlength="128" :placeholder="t('profile.optionalPh')" />
          </el-form-item>
        </el-form>
        <div class="pane-actions">
          <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
          <el-button type="primary" :loading="saving" @click="saveInfo">{{ t('common.save') }}</el-button>
        </div>
      </el-tab-pane>

      <el-tab-pane :label="t('profile.tabPassword')" name="password">
        <PasswordFields ref="pwdRef" @submit="changePwd" />
        <div class="pane-actions tip-row">
          <span class="tip">{{ t('profile.pwdTip') }}</span>
          <el-button type="primary" :loading="changing" @click="changePwd">{{ t('profile.confirmChange') }}</el-button>
        </div>
      </el-tab-pane>
    </el-tabs>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import PasswordFields from '@/components/PasswordFields.vue'
import { useAuthStore } from '@/stores/auth'
import { authApi } from '@/api/system'
import { saveTokens } from '@/api/http'

/** 右上角用户下拉「个人信息」入口：基本信息 + 改密（旧密码校验在后端） */
const visible = defineModel<boolean>({ default: false })

const { t } = useI18n()
const store = useAuthStore()
const tab = ref('info')
const saving = ref(false)
const changing = ref(false)
const pwdRef = ref<InstanceType<typeof PasswordFields>>()
const infoFormRef = ref()

const infoForm = reactive({ nickname: '', phone: '', email: '' })

/* 手机号 / 邮箱选填，填了才校验格式（与后端 Formats 同构：大陆 11 位，或 + 国家码国际格式） */
const infoRules = computed(() => ({
  nickname: [{ required: true, message: t('profile.nicknameRequired'), trigger: 'blur' }],
  phone: [{ pattern: /^(1[3-9]\d{9}|\+[1-9]\d{6,14})$/, message: t('common.phoneInvalid'), trigger: 'blur' }],
  email: [{ type: 'email', message: t('common.emailInvalid'), trigger: ['blur', 'change'] }],
}))

watch(visible, (v) => {
  if (!v) return
  tab.value = 'info'
  infoForm.nickname = store.userInfo?.nickname || ''
  infoForm.phone = store.userInfo?.phone || ''
  infoForm.email = store.userInfo?.email || ''
})

async function saveInfo() {
  try {
    await infoFormRef.value?.validate()
  } catch {
    return
  }
  saving.value = true
  try {
    await authApi.updateProfile({
      nickname: infoForm.nickname.trim(),
      phone: infoForm.phone.trim(),
      email: infoForm.email.trim(),
    })
    store.patchProfile({ nickname: infoForm.nickname.trim(), phone: infoForm.phone.trim(), email: infoForm.email.trim() })
    ElMessage.success(t('profile.updated'))
    visible.value = false
  } finally {
    saving.value = false
  }
}

async function changePwd() {
  if (changing.value) return
  const payload = await pwdRef.value?.validate()
  if (!payload) return
  changing.value = true
  try {
    const tokens: any = await authApi.changePassword(payload)
    saveTokens(tokens)
    pwdRef.value?.reset()
    ElMessage.success(t('profile.pwdChanged'))
    visible.value = false
  } finally {
    changing.value = false
  }
}

function onClosed() {
  pwdRef.value?.reset()
}
</script>

<style scoped>
.profile-tabs :deep(.el-tabs__header) {
  margin-bottom: 14px;
}

.profile-form {
  padding: 2px 4px 0;
}

.pane-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 10px;
}

.tip-row {
  justify-content: space-between;
}

.tip {
  font-size: 12px;
  color: var(--iam-text-3);
  margin-right: auto;
}
</style>
