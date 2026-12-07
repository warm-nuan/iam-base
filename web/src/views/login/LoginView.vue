<template>
  <div class="login-page dusk-scene">
    <!-- 卡片：居中毛玻璃 -->
    <div class="login-card">
      <header class="card-head">
        <BrandMark :size="40" />
        <h2 class="head-title">
          IAM<span class="head-sub">{{ t('login.subtitle') }}</span>
        </h2>
      </header>

      <div class="form">
        <el-input
          ref="userRef"
          v-model="form.username"
          size="large"
          :placeholder="t('login.usernamePh')"
          autocomplete="username"
          :prefix-icon="User"
          @keyup.enter="focusPwd"
        />
        <el-input
          ref="pwdRef"
          v-model="form.password"
          size="large"
          type="password"
          show-password
          :placeholder="t('login.passwordPh')"
          autocomplete="current-password"
          :prefix-icon="Lock"
          @keyup="detectCaps"
          @blur="capsOn = false"
          @keyup.enter="submit"
        />
        <transition name="el-zoom-in-top">
          <div v-if="capsOn" class="caps-warn">
            <el-icon><Warning /></el-icon>
            {{ t('login.capsWarn') }}
          </div>
        </transition>

        <el-button
          type="primary"
          size="large"
          class="login-btn"
          :loading="loading"
          @click="submit"
        >
          {{ t('login.submit') }}
        </el-button>
      </div>
    </div>

    <!-- 滑块验证码：弹窗（登录连续失败 / 短信发送等同件复用） -->
    <CaptchaDialog ref="captchaDialogRef" v-model="captchaVisible" @done="onCaptchaDone" />

    <!-- 语言切换：右上角 -->
    <div class="lang-corner">
      <LangSwitch />
    </div>

    <!-- 页脚：版权声明 -->
    <div class="page-foot">
      <span>{{ t('login.copyright') }}</span>
      <span class="dot">·</span>
      <span>{{ t('login.rights') }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { Lock, User } from '@element-plus/icons-vue'
import { authApi, BizCode, type SlideCaptchaPayload } from '@/api/system'
import { saveTokens } from '@/api/http'
import BrandMark from '@/components/BrandMark.vue'
import CaptchaDialog from '@/components/CaptchaDialog.vue'
import LangSwitch from '@/components/LangSwitch.vue'

const router = useRouter()
const { t } = useI18n()
const loading = ref(false)
const form = reactive({ username: '', password: '' })

const userRef = ref()
const pwdRef = ref()

/** Caps Lock 提示 */
const capsOn = ref(false)

/** 密码失败过一次后，服务端要求滑块验证（弹窗承载） */
const needCaptcha = ref(false)
const captchaVisible = ref(false)
const captchaDialogRef = ref<InstanceType<typeof CaptchaDialog>>()
const captcha = ref<SlideCaptchaPayload | null>(null)

onMounted(() => userRef.value?.focus())

function focusPwd() {
  if (!form.password) pwdRef.value?.focus()
  else submit()
}

function detectCaps(e: KeyboardEvent) {
  if (e.getModifierState) capsOn.value = e.getModifierState('CapsLock')
}

async function submit() {
  if (loading.value) return
  if (!form.username || !form.password) {
    ElMessage.warning(t('login.needInput'))
    return
  }
  if (needCaptcha.value && !captcha.value) {
    captchaVisible.value = true
    return
  }
  loading.value = true
  try {
    const data: any = await authApi.login({
      username: form.username,
      password: form.password,
      captcha: captcha.value ?? undefined,
    })
    saveTokens(data)
    captchaVisible.value = false
    ElMessage.success(t('login.success'))
    router.push('/')
  } catch (e) {
    // 错误信息（失败次数 / 锁定剩余时间等）已由拦截器提示，这里只驱动验证码状态
    const code = (e as { code?: number })?.code ?? 0
    if (code === BizCode.CAPTCHA_REQUIRED || code === BizCode.CAPTCHA_INVALID) {
      // 滑块被否决（未完成 / 位置不对 / 已过期）：弹窗保持打开并换新题，滑块复位
      captcha.value = null
      captchaVisible.value = true
      captchaDialogRef.value?.refresh()
    } else {
      // 密码错误（400）/ 账号锁定（423）等：验证码已消费、弹窗无再试价值，关闭。
      // 密码错误时标记下次需验证；下次点「登录」重新开弹窗（destroy-on-close 自动拉新题）
      if (code === 400) needCaptcha.value = true
      captcha.value = null
      captchaVisible.value = false
    }
  } finally {
    loading.value = false
  }
}

function onCaptchaDone(payload: SlideCaptchaPayload) {
  captcha.value = payload
  // 拼图完成即自动继续登录（账号密码已填好时）
  if (!loading.value && form.username && form.password) {
    submit()
  }
}
</script>

<style scoped>
.login-page {
  position: relative;
  height: 100%;
  box-sizing: border-box;
  overflow-x: hidden;
  overflow-y: auto;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px 20px 72px;
}

/* ---------- 卡片（Backdrop 配方：430px · 24px 圆角 · 白 0.12 + blur 22） ---------- */
.login-card {
  width: 100%;
  max-width: 430px;
  /* 上（logo 到上沿）与下（登录按钮到下沿）等距 */
  padding: 34px 36px;
  border-radius: 24px;
  background: rgba(255, 255, 255, 0.12);
  backdrop-filter: blur(22px) saturate(150%);
  -webkit-backdrop-filter: blur(22px) saturate(150%);
  border: 1px solid rgba(255, 255, 255, 0.28);
  box-shadow:
    0 30px 80px -20px rgba(0, 0, 0, 0.6),
    inset 0 1px 0 rgba(255, 255, 255, 0.25);
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 14px;
  margin-bottom: 26px;
}

.head-title {
  margin: 0;
  font-size: 26px;
  font-weight: 700;
  color: #fff;
  letter-spacing: 1.5px;
  line-height: 1;
  display: flex;
  align-items: baseline;
  gap: 10px;
}

.head-sub {
  font-size: 13px;
  font-weight: 500;
  color: rgba(255, 255, 255, 0.62);
  letter-spacing: 1px;
  position: relative;
  padding-left: 12px;
  white-space: nowrap;
}

.head-sub::before {
  content: "";
  position: absolute;
  left: 0;
  top: 50%;
  transform: translateY(-50%);
  width: 1px;
  height: 13px;
  background: rgba(255, 255, 255, 0.32);
}

/* ---------- 表单 ---------- */
.form {
  display: flex;
  flex-direction: column;
  gap: 15px;
}

.caps-warn {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #fcc64f;
}

.login-btn {
  margin-top: 8px;
  height: 48px;
  border-radius: 12px;
  font-size: 15px;
  letter-spacing: 2px;
}

/* ---------- 语言切换：右上角 ---------- */
.lang-corner {
  position: absolute;
  top: 18px;
  right: 20px;
  z-index: 2;
}

/* ---------- 页脚条：版权声明 ---------- */
.page-foot {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 11px 16px;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.8);
  background: rgba(10, 12, 30, 0.45);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  border-top: 1px solid rgba(255, 255, 255, 0.1);
}

.page-foot .dot {
  color: rgba(255, 255, 255, 0.35);
}

@media (max-width: 400px) {
  .login-card {
    padding: 26px 22px 20px;
  }

  .head-sub {
    display: none;
  }
}
</style>
