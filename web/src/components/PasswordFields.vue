<template>
  <el-form
    ref="formRef"
    :model="form"
    :rules="rules"
    label-position="top"
    @submit.prevent
  >
    <p class="rule-hint">{{ t('pwd.ruleHint') }}</p>
    <el-form-item :label="t('pwd.current')" prop="oldPassword">
      <el-input
        v-model="form.oldPassword"
        type="password"
        show-password
        autocomplete="current-password"
      />
    </el-form-item>
    <el-form-item :label="t('pwd.next')" prop="newPassword">
      <el-input
        v-model="form.newPassword"
        type="password"
        show-password
        autocomplete="new-password"
      />
    </el-form-item>
    <el-form-item :label="t('pwd.confirm')" prop="confirmPassword">
      <el-input
        v-model="form.confirmPassword"
        type="password"
        show-password
        autocomplete="new-password"
        @keyup.enter="emit('submit')"
      />
    </el-form-item>
  </el-form>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'

/** 改密表单三件套：强制改密弹窗与「个人信息」弹窗共用，校验规则单一来源 */
const emit = defineEmits<{ submit: [] }>()

const { t } = useI18n()

const formRef = ref()
const form = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

/* computed 包一层：切换语言时校验提示同步更新 */
const rules = computed(() => ({
  oldPassword: [{ required: true, message: t('pwd.currentRequired'), trigger: 'blur' }],
  newPassword: [
    { required: true, message: t('pwd.nextRequired'), trigger: 'blur' },
    {
      // 与后端 @StrongPassword 同构：8-32 位，大写/小写/数字/符号至少三类
      validator: (_r: unknown, v: string, cb: (e?: Error) => void) =>
        cb(v && !strongEnough(v) ? new Error(t('pwd.weak')) : undefined),
      trigger: 'blur',
    },
    {
      validator: (_r: unknown, v: string, cb: (e?: Error) => void) =>
        cb(v && v === form.oldPassword ? new Error(t('pwd.sameAsOld')) : undefined),
      trigger: 'blur',
    },
  ],
  confirmPassword: [
    { required: true, message: t('pwd.confirmRequired'), trigger: 'blur' },
    {
      validator: (_r: unknown, v: string, cb: (e?: Error) => void) =>
        cb(v !== form.newPassword ? new Error(t('pwd.mismatch')) : undefined),
      trigger: 'blur',
    },
  ],
}))

function strongEnough(v: string) {
  if (v.length < 8 || v.length > 32) return false
  let classes = 0
  if (/[a-z]/.test(v)) classes++
  if (/[A-Z]/.test(v)) classes++
  if (/\d/.test(v)) classes++
  if (/[^a-zA-Z0-9]/.test(v)) classes++
  return classes >= 3
}

/** 校验通过返回提交载荷，否则返回 null（错误提示由表单自身展示） */
async function validate(): Promise<{ oldPassword: string; newPassword: string } | null> {
  try {
    await formRef.value?.validate()
    return { oldPassword: form.oldPassword, newPassword: form.newPassword }
  } catch {
    return null
  }
}

function reset() {
  form.oldPassword = ''
  form.newPassword = ''
  form.confirmPassword = ''
  formRef.value?.clearValidate()
}

defineExpose({ validate, reset })
</script>

<style scoped>
/* 密码规则透出：与其让用户试错，不如一行明示 */
.rule-hint {
  margin: 0 0 2px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--iam-text-3);
}
</style>
