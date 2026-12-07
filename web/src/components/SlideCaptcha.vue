<template>
  <div class="slide-captcha">
    <!-- 加载 / 错误态 -->
    <div v-if="loading" class="sc-state mono">
      <el-icon class="is-loading"><Loading /></el-icon>
      <span>{{ t('captcha.loading') }}</span>
    </div>
    <div v-else-if="error" class="sc-state sc-error">
      <span>{{ error }}</span>
      <el-button link type="primary" size="small" @click="load">{{ t('captcha.retry') }}</el-button>
    </div>

    <template v-else>
      <!-- 验证画布：与后端渲染尺寸一致（310×155，拼块 50） -->
      <div class="sc-stage">
        <img class="sc-bg" :src="challenge?.background" alt="" draggable="false" />
        <img
          class="sc-piece"
          :class="{ active: state === 'dragging' }"
          :src="challenge?.slider"
          :style="{ left: `${dragX}px`, top: `${challenge?.sliderY ?? 0}px` }"
          alt=""
          draggable="false"
        />
        <span v-if="state === 'done'" class="sc-ok mono">{{ t('captcha.done') }}</span>
      </div>
      <!-- 拖动轨道 -->
      <div
        ref="trackRef"
        class="sc-track"
        :class="state"
        @pointerdown="onDown"
        @pointermove="onMove"
        @pointerup="onUp"
        @pointercancel="onUp"
      >
        <div class="sc-fill" :style="{ width: `${dragX}px` }" />
        <div class="sc-knob" :style="{ left: `${dragX}px` }">
          <el-icon v-if="state === 'done'"><Check /></el-icon>
          <el-icon v-else><DArrowRight /></el-icon>
        </div>
        <span v-if="state === 'idle'" class="sc-hint">{{ t('captcha.hint') }}</span>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { captchaApi, type SlideCaptchaPayload } from '@/api/system'
import { friendlyHttpError } from '@/api/http'

const { t } = useI18n()

/** 与后端 SlideCaptchaImages 常量保持一致（PIECE_BOX = 40 + 2×5） */
const CANVAS_W = 310
const PIECE_BOX = 50
const MAX_X = CANVAS_W - PIECE_BOX

interface Challenge {
  captchaId: string
  background: string
  slider: string
  sliderY: number
}

const emit = defineEmits<{
  /** 拖动完成，携带一次性验证结果 */
  done: [payload: SlideCaptchaPayload]
  /** done 的别名，语义化调用方任选 */
  verified: [payload: SlideCaptchaPayload]
}>()

const loading = ref(false)
const error = ref('')
const challenge = ref<Challenge | null>(null)
const dragX = ref(0)
const state = ref<'idle' | 'dragging' | 'done'>('idle')
const trackRef = ref<HTMLElement>()

let startX = 0
let downAt = 0

onMounted(load)

/** 拉取新的验证题并复位 */
async function load() {
  loading.value = true
  error.value = ''
  try {
    challenge.value = (await captchaApi.slide()) as Challenge
    dragX.value = 0
    state.value = 'idle'
  } catch (e: unknown) {
    // 统一错误文案：发布/断网时不再透出 axios 原始报错
    error.value = friendlyHttpError(e)
  } finally {
    loading.value = false
  }
}

/** 供父组件在验证过期/失效时重新拉题（别名 refresh） */
defineExpose({ load, refresh: load })

function onDown(e: PointerEvent) {
  if (!challenge.value || loading.value || state.value === 'done') return
  trackRef.value?.setPointerCapture(e.pointerId)
  state.value = 'dragging'
  startX = e.clientX - dragX.value
  downAt = Date.now()
}

function onMove(e: PointerEvent) {
  if (state.value !== 'dragging') return
  dragX.value = Math.min(MAX_X, Math.max(0, Math.round(e.clientX - startX)))
}

function onUp() {
  if (state.value !== 'dragging') return
  // 位移太小视为误触，回到初始态
  if (dragX.value < 8) {
    dragX.value = 0
    state.value = 'idle'
    return
  }
  state.value = 'done'
  if (challenge.value) {
    const payload: SlideCaptchaPayload = {
      captchaId: challenge.value.captchaId,
      offset: dragX.value,
      costMillis: Date.now() - downAt,
    }
    emit('done', payload)
    emit('verified', payload)
  }
}
</script>

<style scoped>
.slide-captcha {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.sc-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 88px;
  border: 1px dashed rgba(255, 255, 255, 0.24);
  border-radius: 12px;
  color: rgba(255, 255, 255, 0.45);
  font-size: 12.5px;
}

.sc-state :deep(.is-loading) {
  font-size: 16px;
  color: #fdba74;
}

.sc-error {
  color: #fb8fa0;
}

/* 画布 */
.sc-stage {
  position: relative;
  width: 310px;
  height: 155px;
  margin: 0 auto;
  border-radius: 12px;
  overflow: hidden;
  border: 1px solid rgba(255, 255, 255, 0.26);
  background: #0e1024;
}

.sc-bg {
  width: 100%;
  height: 100%;
  display: block;
  user-select: none;
}

.sc-piece {
  position: absolute;
  width: 50px;
  height: 50px;
  left: 0;
  top: 0;
  user-select: none;
  filter: drop-shadow(0 2px 6px rgba(0, 0, 0, 0.55));
  will-change: left;
}

.sc-piece.active {
  filter: drop-shadow(0 0 8px rgba(249, 115, 22, 0.75));
}

.sc-ok {
  position: absolute;
  right: 8px;
  bottom: 6px;
  font-size: 10px;
  letter-spacing: 0.14em;
  padding: 2px 8px;
  border-radius: 999px;
  color: #5ce0ae;
  background: rgba(52, 211, 153, 0.16);
  border: 1px solid rgba(52, 211, 153, 0.4);
}

/* 轨道 */
.sc-track {
  position: relative;
  width: 310px;
  height: 40px;
  margin: 0 auto;
  border-radius: 12px;
  background: rgba(14, 16, 36, 0.62);
  border: 1px solid rgba(255, 255, 255, 0.22);
  cursor: grab;
  touch-action: none;
  user-select: none;
  transition: border-color 0.2s;
}

.sc-track.dragging {
  cursor: grabbing;
  border-color: rgba(249, 115, 22, 0.55);
}

.sc-track.done {
  cursor: default;
  border-color: rgba(52, 211, 153, 0.45);
}

.sc-fill {
  position: absolute;
  top: 0;
  bottom: 0;
  left: 0;
  border-radius: 12px;
  background: linear-gradient(90deg, rgba(249, 115, 22, 0.22), rgba(249, 115, 22, 0.32));
}

.sc-track.done .sc-fill {
  background: rgba(52, 211, 153, 0.16);
}

.sc-knob {
  position: absolute;
  top: 2px;
  left: 0;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 15px;
  background: linear-gradient(135deg, #f97316, #fb923c);
  box-shadow: 0 2px 14px rgba(249, 115, 22, 0.55);
  will-change: left;
}

.sc-track.done .sc-knob {
  background: linear-gradient(135deg, #34d399, #2dd4bf);
  box-shadow: 0 2px 12px rgba(52, 211, 153, 0.5);
}

.sc-hint {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  /* 两侧留出滑块宽度，避免文字被滑块压住 */
  padding: 0 42px;
  font-size: 12.5px;
  letter-spacing: 0.06em;
  color: rgba(255, 255, 255, 0.8);
  text-shadow: 0 1px 3px rgba(0, 0, 0, 0.55);
  /* 提示只占一行，超宽截断（词条本身已足够短） */
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  pointer-events: none;
}
</style>
