<template>
  <div class="login-page">
    <!-- 背景层：极光 + 网格 -->
    <div class="aurora a1" />
    <div class="aurora a2" />
    <div class="aurora a3" />
    <div class="grid-layer" />

    <div class="login-shell">
      <!-- 左侧：品牌叙事 -->
      <section class="brand-pane">
        <div class="pane-logo">
          <BrandMark :size="46" />
          <div>
            <div class="logo-name">iam-base</div>
            <div class="logo-sub mono">IDENTITY · ACCESS · MANAGEMENT</div>
          </div>
        </div>

        <h1 class="headline">
          构建安全的<br />
          <span class="grad-text">统一权限中枢</span>
        </h1>
        <p class="lead">
          双域隔离的身份基座，为业务系统提供开箱即用的用户、角色、菜单与权限点管理能力。
        </p>

        <ul class="feat">
          <li>
            <span class="feat-ico"><el-icon><Lock /></el-icon></span>
            <div>
              <b>RS256 双密钥</b>
              <span>管理员域与会员域独立签发，互不越界</span>
            </div>
          </li>
          <li>
            <span class="feat-ico"><el-icon><Connection /></el-icon></span>
            <div>
              <b>双身份域隔离</b>
              <span>sys_user / member_user 完全分表，密码学层面隔离</span>
            </div>
          </li>
          <li>
            <span class="feat-ico"><el-icon><Key /></el-icon></span>
            <div>
              <b>JWKS 开放验签</b>
              <span>外部 AI 服务可本地校验会员 token</span>
            </div>
          </li>
          <li>
            <span class="feat-ico"><el-icon><DocumentChecked /></el-icon></span>
            <div>
              <b>全链路防护</b>
              <span>操作审计脱敏、登录日志、滑块验证与锁定保护</span>
            </div>
          </li>
        </ul>

        <div class="pane-foot mono">TOKEN · RS256&nbsp;&nbsp;JWKS · READY&nbsp;&nbsp;AUDIT · ON</div>
      </section>

      <!-- 右侧：登录表单 -->
      <section class="form-pane">
        <div class="login-card">
          <header class="card-head">
            <h2>欢迎回来</h2>
            <p>登录管理控制台</p>
          </header>

          <div class="form">
            <el-input
              ref="userRef"
              v-model="form.username"
              size="large"
              placeholder="用户名"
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
              placeholder="密码"
              autocomplete="current-password"
              :prefix-icon="Lock"
              @keyup="detectCaps"
              @blur="capsOn = false"
              @keyup.enter="submit"
            />
            <transition name="el-zoom-in-top">
              <div v-if="capsOn" class="caps-warn">
                <el-icon><Warning /></el-icon>
                Caps Lock 已开启，注意密码大小写
              </div>
            </transition>

            <!-- 滑块验证码：连续登录失败后由后端要求（4001） -->
            <transition name="el-zoom-in-top">
              <div v-if="needCaptcha" class="captcha-block">
                <div class="captcha-head">
                  <span class="captcha-title">安全验证</span>
                  <el-button link type="primary" size="small" @click="reloadCaptcha">
                    <el-icon><RefreshRight /></el-icon>
                    <span>换一张</span>
                  </el-button>
                </div>
                <SlideCaptcha ref="captchaRef" @done="onCaptchaDone" />
              </div>
            </transition>

            <el-button
              type="primary"
              size="large"
              class="login-btn"
              :loading="loading"
              :disabled="needCaptcha && !captcha"
              @click="submit"
            >
              {{ needCaptcha ? '验证完成，点击登录' : '登 录' }}
            </el-button>
          </div>

          <footer class="card-foot">
            默认账号 <span class="mono">admin / 123456</span>，登录后请尽快修改密码
          </footer>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Lock, User } from '@element-plus/icons-vue'
import { authApi, BizCode, type SlideCaptchaPayload } from '@/api/system'
import { saveTokens } from '@/api/http'
import BrandMark from '@/components/BrandMark.vue'
import SlideCaptcha from '@/components/SlideCaptcha.vue'

const router = useRouter()
const loading = ref(false)
const form = reactive({ username: '', password: '' })

const userRef = ref()
const pwdRef = ref()

/** Caps Lock 提示 */
const capsOn = ref(false)

/** 密码失败过一次后，服务端要求滑块验证；拖动完成即持有一次性验证结果 */
const needCaptcha = ref(false)
const captchaRef = ref<InstanceType<typeof SlideCaptcha>>()
const captcha = ref<SlideCaptchaPayload | null>(null)

onMounted(() => userRef.value?.focus())

function focusPwd() {
  if (!form.password) pwdRef.value?.focus()
  else submit()
}

function detectCaps(e: KeyboardEvent) {
  if (e.getModifierState) capsOn.value = e.getModifierState('CapsLock')
}

function reloadCaptcha() {
  captcha.value = null
  captchaRef.value?.load()
}

async function submit() {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  if (needCaptcha.value && !captcha.value) {
    ElMessage.warning('请先拖动滑块完成验证')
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
    ElMessage.success('登录成功，正在进入控制台…')
    router.push('/')
  } catch (e) {
    // 错误信息（失败次数提示 / 锁定剩余时间等）已由拦截器提示，这里只驱动验证码状态
    const code = (e as { code?: number })?.code ?? 0
    if (code === BizCode.CAPTCHA_REQUIRED || code === BizCode.CAPTCHA_INVALID || code === 400) {
      // 密码错误或验证码失效：下次尝试需要滑块，提前加载
      needCaptcha.value = true
      captcha.value = null
      captchaRef.value?.load()
    }
    // 423（账号锁定）等其余情况不弹验证码
  } finally {
    loading.value = false
  }
}

function onCaptchaDone(payload: SlideCaptchaPayload) {
  captcha.value = payload
  // 拖动完成即自动继续登录（账号密码已填好时）
  if (!loading.value && form.username && form.password) {
    submit()
  }
}
</script>

<style scoped>
.login-page {
  position: relative;
  min-height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  background: var(--iam-canvas);
}

/* ---------- 背景特效 ---------- */
.aurora {
  position: absolute;
  border-radius: 50%;
  filter: blur(90px);
  opacity: 0.55;
  pointer-events: none;
}

.a1 {
  width: 560px;
  height: 560px;
  background: radial-gradient(circle, rgba(79, 124, 255, 0.34), transparent 65%);
  top: -160px;
  left: -140px;
  animation: drift-a 16s ease-in-out infinite alternate;
}

.a2 {
  width: 480px;
  height: 480px;
  background: radial-gradient(circle, rgba(34, 211, 238, 0.22), transparent 65%);
  bottom: -180px;
  right: -100px;
  animation: drift-b 20s ease-in-out infinite alternate;
}

.a3 {
  width: 400px;
  height: 400px;
  background: radial-gradient(circle, rgba(129, 140, 248, 0.18), transparent 65%);
  top: 34%;
  left: 56%;
  animation: drift-c 24s ease-in-out infinite alternate;
}

@keyframes drift-a {
  to {
    transform: translate(70px, 50px) scale(1.08);
  }
}

@keyframes drift-b {
  to {
    transform: translate(-60px, -40px) scale(1.12);
  }
}

@keyframes drift-c {
  to {
    transform: translate(-90px, 60px) scale(0.94);
  }
}

.grid-layer {
  position: absolute;
  inset: 0;
  pointer-events: none;
  background-image:
    linear-gradient(rgba(148, 163, 184, 0.05) 1px, transparent 1px),
    linear-gradient(90deg, rgba(148, 163, 184, 0.05) 1px, transparent 1px);
  background-size: 44px 44px;
  -webkit-mask-image: radial-gradient(ellipse 75% 65% at 50% 45%, #000 25%, transparent 78%);
  mask-image: radial-gradient(ellipse 75% 65% at 50% 45%, #000 25%, transparent 78%);
}

/* ---------- 布局 ---------- */
.login-shell {
  position: relative;
  z-index: 1;
  display: grid;
  grid-template-columns: 1.05fr 1fr;
  align-items: center;
  gap: 72px;
  width: 100%;
  max-width: 1080px;
  padding: 48px 40px;
}

/* ---------- 品牌区 ---------- */
.pane-logo {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 34px;
}

.logo-name {
  font-size: 21px;
  font-weight: 700;
  letter-spacing: 0.4px;
  color: var(--iam-text-1);
}

.logo-sub {
  font-size: 10px;
  letter-spacing: 0.32em;
  color: var(--iam-text-3);
  margin-top: 3px;
}

.headline {
  font-size: 40px;
  line-height: 1.28;
  font-weight: 700;
  color: var(--iam-text-1);
  margin: 0 0 18px;
  letter-spacing: 0.5px;
}

.grad-text {
  background: linear-gradient(92deg, #6f97ff 0%, #22d3ee 70%);
  -webkit-background-clip: text;
  background-clip: text;
  -webkit-text-fill-color: transparent;
  color: transparent;
}

.lead {
  font-size: 14.5px;
  line-height: 1.8;
  color: var(--iam-text-2);
  margin: 0 0 34px;
  max-width: 460px;
}

.feat {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.feat li {
  display: flex;
  gap: 14px;
  align-items: flex-start;
}

.feat-ico {
  flex: none;
  width: 38px;
  height: 38px;
  border-radius: 11px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 17px;
  color: #9ec2ff;
  background: rgba(79, 124, 255, 0.12);
  border: 1px solid rgba(79, 124, 255, 0.28);
  box-shadow: inset 0 0 12px rgba(79, 124, 255, 0.08);
}

.feat b {
  display: block;
  font-size: 14px;
  font-weight: 600;
  color: var(--iam-text-1);
  margin-bottom: 2px;
}

.feat span {
  font-size: 12.5px;
  color: var(--iam-text-3);
  line-height: 1.5;
}

.pane-foot {
  margin-top: 40px;
  font-size: 10px;
  letter-spacing: 0.22em;
  color: var(--iam-text-3);
}

/* ---------- 表单卡片 ---------- */
.form-pane {
  display: flex;
  justify-content: center;
}

.login-card {
  position: relative;
  width: 100%;
  max-width: 420px;
  padding: 34px 34px 24px;
  border-radius: 20px;
  background: rgba(13, 21, 38, 0.68);
  border: 1px solid rgba(148, 163, 184, 0.16);
  backdrop-filter: blur(20px);
  box-shadow:
    0 28px 80px rgba(0, 0, 0, 0.45),
    inset 0 1px 0 rgba(255, 255, 255, 0.06);
}

.login-card::before {
  content: "";
  position: absolute;
  top: 0;
  left: 24px;
  right: 24px;
  height: 1px;
  background: linear-gradient(90deg, transparent, rgba(79, 124, 255, 0.6), transparent);
}

.card-head h2 {
  margin: 0 0 6px;
  font-size: 22px;
  font-weight: 700;
  color: var(--iam-text-1);
  letter-spacing: 0.3px;
}

.card-head p {
  margin: 0 0 26px;
  font-size: 13px;
  color: var(--iam-text-3);
  letter-spacing: 0.5px;
}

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
  color: var(--iam-warning);
}

.captcha-block {
  border: 1px solid var(--iam-border);
  border-radius: 12px;
  padding: 12px;
  background: rgba(7, 11, 21, 0.45);
}

.captcha-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.captcha-title {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--iam-text-2);
  letter-spacing: 0.4px;
}

.login-btn {
  margin-top: 8px;
  height: 44px;
  border-radius: 10px;
  font-size: 15px;
  letter-spacing: 4px;
}

.card-foot {
  margin-top: 22px;
  padding-top: 14px;
  border-top: 1px dashed var(--iam-border);
  font-size: 12px;
  color: var(--iam-text-3);
  text-align: center;
}

.card-foot .mono {
  color: var(--iam-text-2);
  padding: 1px 5px;
  border-radius: 5px;
  background: rgba(148, 163, 184, 0.08);
}

/* ---------- 响应式 ---------- */
@media (max-width: 920px) {
  .login-shell {
    grid-template-columns: 1fr;
    gap: 0;
    max-width: 480px;
    padding: 32px 20px;
  }

  .brand-pane {
    display: none;
  }
}

@media (max-width: 400px) {
  .login-card {
    padding: 26px 22px 20px;
  }
}
</style>
