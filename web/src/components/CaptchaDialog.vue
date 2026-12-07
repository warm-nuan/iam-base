<template>
  <el-dialog
    v-model="visible"
    width="auto"
    align-center
    destroy-on-close
    class="captcha-dialog"
    @closed="emit('closed')"
  >
    <template #header>
      <div class="cap-head">
        <span class="cap-title">{{ t('captcha.title') }}</span>
        <span class="cap-sep">·</span>
        <span class="cap-desc">{{ t('captcha.desc') }}</span>
      </div>
    </template>
    <SlideCaptcha ref="captchaRef" @done="onDone" />
  </el-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import SlideCaptcha from './SlideCaptcha.vue'
import type { SlideCaptchaPayload } from '@/api/system'

/**
 * 通用滑块验证码弹窗：登录连续失败、短信发送等场景直接复用。
 * 打开 → 用户拖完 → done(payload)。
 * 是否关闭由父组件决定（登录成功/需改密码时关；验证未过时调 refresh 换题重试）。
 * destroy-on-close 保证每次打开都拉新题。
 */
const visible = defineModel<boolean>({ default: false })

const { t } = useI18n()

const emit = defineEmits<{
  done: [payload: SlideCaptchaPayload]
  closed: []
}>()

const captchaRef = ref()

function onDone(payload: SlideCaptchaPayload) {
  emit('done', payload)
}

/** 换新题并复位滑块（验证未通过 / 过期时调用） */
function refresh() {
  captchaRef.value?.load()
}

defineExpose({ refresh })
</script>

<style scoped>
/* 头部一行：标题 + 引导语 */
.cap-head {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
  padding-right: 28px; /* 给右上角关闭按钮留位 */
  white-space: nowrap;
}

.cap-title {
  font-size: 14.5px;
  font-weight: 600;
  color: #fff;
  letter-spacing: 0.4px;
}

.cap-sep {
  color: rgba(255, 255, 255, 0.3);
}

.cap-desc {
  font-size: 12.5px;
  color: rgba(255, 255, 255, 0.55);
  overflow: hidden;
  text-overflow: ellipsis;
}
</style>

<style>
/* 弹窗按内容自适应宽度（内含 310px 画布） */
.captcha-dialog {
  width: auto !important;
  max-width: 92vw;
}

.captcha-dialog .el-dialog {
  border-radius: 20px;
}

.captcha-dialog .el-dialog__header {
  padding: 20px 24px 0;
  margin-right: 0;
}

.captcha-dialog .el-dialog__headerbtn {
  top: 14px;
  right: 12px;
}

.captcha-dialog .el-dialog__body {
  padding: 14px 24px 26px;
}
</style>
