<template>
  <div class="slide-captcha">
    <!-- 加载 / 错误态 -->
    <div v-if="loading" class="sc-state mono">
      <el-icon class="is-loading"><Loading /></el-icon>
      <span>正在加载验证图…</span>
    </div>
    <div v-else-if="error" class="sc-state sc-error">
      <span>{{ error }}</span>
      <el-button link type="primary" size="small" @click="load">重试</el-button>
    </div>

    <template v-else>
      <!-- 验证画布：与后端渲染尺寸一致（310×155，拼块 69） -->
      <div class="sc-stage">
        <img class="sc-bg" :src="challenge?.background" alt="" draggable="false" />
        <img
          class="sc-piece"
          :class="{ dragging: state === 'dragging' }"
          :src="challenge?.slider"
          :style="{ left: `${dragX}px`, top: `${challenge?.sliderY ?? 0}px` }"
          alt=""
          draggable="false"
        />
        <span class="sc-mark mono">SECURITY · SLIDE</span>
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
        <span v-if="state === 'idle'" class="sc-hint">按住滑块，拖动完成拼图</span>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { captchaApi, type SlideCaptchaPayload } from '@/api/system'

/** 与后端 SlideCaptchaImages 常量保持一致 */
const CANVAS_W = 310
const PIECE = 69
const MAX_X = CANVAS_W - PIECE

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
let startAt = 0

onMounted(load)

/** 拉取新的验证题并复位 */
async function load() {
  loading.value = true
  error.value = ''
  try {
    challenge.value = (await captchaApi.slide()) as Challenge
    dragX.value = 0
    state.value = 'idle'
  } catch (e: any) {
    error.value = e?.message || '验证码加载失败'
  } finally {
    loading.value = false
  }
}

/** 供父组件在验证码过期/失效时重新拉题 */
defineExpose({ load, refresh: load })

function onDown(e: PointerEvent) {
  if (!challenge.value || loading.value) return
  trackRef.value?.setPointerCapture(e.pointerId)
  state.value = 'dragging'
  startX = e.clientX - dragX.value
  startAt = Date.now()
}

function onMove(e: PointerEvent) {
  if (state.value !== 'dragging') return
  dragX.value = Math.min(MAX_X, Math.max(0, Math.round(e.clientX - startX)))
}

function onUp() {
  if (state.value !== 'dragging') return
  // 位移太小视为误触，回到初始态
  if (dragX.value < 8) {
    state.value = 'idle'
    return
  }
  state.value = 'done'
  if (challenge.value) {
    const payload: SlideCaptchaPayload = {
      captchaId: challenge.value.captchaId,
      offset: dragX.value,
      costMillis: Date.now() - startAt,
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
  border: 1px dashed var(--iam-border-strong);
  border-radius: 10px;
  color: var(--iam-text-3);
  font-size: 12.5px;
}

.sc-state :deep(.is-loading) {
  font-size: 16px;
  color: var(--iam-primary);
}

.sc-error {
  color: var(--iam-danger);
}

/* 画布 */
.sc-stage {
  position: relative;
  width: 310px;
  height: 155px;
  margin: 0 auto;
  border-radius: 10px;
  overflow: hidden;
  border: 1px solid var(--iam-border-strong);
  background: #0a1120;
}

.sc-bg {
  width: 100%;
  height: 100%;
  display: block;
  user-select: none;
}

.sc-piece {
  position: absolute;
  width: 69px;
  height: 69px;
  left: 0;
  top: 0;
  user-select: none;
  filter: drop-shadow(0 2px 6px rgba(0, 0, 0, 0.55));
  will-change: left;
}

.sc-piece.dragging {
  filter: drop-shadow(0 0 10px rgba(79, 124, 255, 0.65));
}

.sc-mark {
  position: absolute;
  top: 8px;
  left: 10px;
  font-size: 9px;
  letter-spacing: 0.16em;
  color: rgba(232, 238, 251, 0.38);
  pointer-events: none;
}

/* 轨道 */
.sc-track {
  position: relative;
  width: 310px;
  height: 42px;
  margin: 0 auto;
  border-radius: 10px;
  background: rgba(7, 11, 21, 0.6);
  border: 1px solid var(--iam-border);
  cursor: grab;
  touch-action: none;
  user-select: none;
  transition: border-color 0.2s;
}

.sc-track.dragging {
  cursor: grabbing;
  border-color: rgba(79, 124, 255, 0.5);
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
  border-radius: 10px;
  background: linear-gradient(90deg, rgba(79, 124, 255, 0.2), rgba(34, 211, 238, 0.3));
}

.sc-track.done .sc-fill {
  background: rgba(52, 211, 153, 0.15);
}

.sc-knob {
  position: absolute;
  top: 2px;
  left: 0;
  width: 36px;
  height: 36px;
  border-radius: 9px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 16px;
  background: linear-gradient(135deg, #4f7cff, #2f9dff);
  box-shadow: 0 2px 12px rgba(79, 124, 255, 0.55);
  will-change: left;
}

.sc-track.done .sc-knob {
  background: linear-gradient(135deg, #34d399, #22d3ee);
  box-shadow: 0 2px 12px rgba(52, 211, 153, 0.5);
}

.sc-hint {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12.5px;
  letter-spacing: 0.06em;
  color: var(--iam-text-3);
  pointer-events: none;
}
</style>
