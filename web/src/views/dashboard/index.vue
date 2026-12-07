<template>
  <div class="page dash">
    <!-- 问候横幅 -->
    <section class="hero panel">
      <div class="hero-rings">
        <span class="ring r1" />
        <span class="ring r2" />
        <span class="ring r3" />
        <span class="core mono">IAM</span>
      </div>
      <div class="hero-body">
        <div class="overline mono">{{ t('dashboard.overline') }}</div>
        <h1 class="greet">{{ greetLine }}</h1>
        <p class="hero-desc">
          {{ t('dashboard.desc') }}
        </p>
      </div>
    </section>

    <!-- 统计卡片 -->
    <section class="stat-grid">
      <div v-for="s in statCards" :key="s.label" class="stat-card panel">
        <span class="stat-ico" :class="s.tone"><el-icon :size="20"><component :is="s.icon" /></el-icon></span>
        <div class="stat-meta">
          <div class="stat-value mono">{{ s.value ?? '—' }}</div>
          <div class="stat-label">{{ s.label }}</div>
        </div>
      </div>
    </section>

    <!-- 权限 / 能力 -->
    <section class="info-grid">
      <div class="info-card panel">
        <header class="info-head">
          <h3>{{ t('dashboard.myPerms') }}</h3>
          <span class="info-tag mono" v-if="isSuper">SUPER ADMIN</span>
          <span class="info-tag mono" v-else>{{ t('dashboard.permCount', { n: perms.length }) }}</span>
        </header>
        <div v-if="isSuper" class="super-chip">
          <el-icon><MagicStick /></el-icon>
          {{ t('dashboard.superHint') }}
        </div>
        <template v-else>
          <div class="perm-cloud">
            <span v-for="p in shownPerms" :key="p" class="perm-chip mono">{{ p }}</span>
          </div>
          <button v-if="perms.length > COLLAPSED_AT && !expanded" class="expand-btn" @click="expanded = true">
            {{ t('dashboard.expandAll', { n: perms.length }) }}
            <el-icon><ArrowDown /></el-icon>
          </button>
        </template>
      </div>

      <div class="info-card panel">
        <header class="info-head">
          <h3>{{ t('dashboard.caps') }}</h3>
          <span class="info-tag mono">CORE</span>
        </header>
        <div class="cap-grid">
          <div v-for="c in caps" :key="c.title" class="cap-item">
            <span class="cap-ico"><el-icon :size="16"><component :is="c.icon" /></el-icon></span>
            <div>
              <b>{{ t(c.title) }}</b>
              <span>{{ t(c.desc) }}</span>
            </div>
          </div>
        </div>
        <i18n-t keypath="dashboard.extendFoot" tag="footer" class="cap-foot">
          <template #code><code class="mono">biz_*</code></template>
        </i18n-t>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAuthStore } from '@/stores/auth'
import { userApi, roleApi, menuApi, memberApi } from '@/api/system'
import {
  ArrowDown,
  Avatar,
  DocumentChecked,
  Iphone,
  Key,
  MagicStick,
  Tickets,
  User,
} from '@element-plus/icons-vue'

const { t } = useI18n()
const store = useAuthStore()
const COLLAPSED_AT = 24

/* ---------- 问候 ---------- */
const now = new Date()
const greeting = computed(() => {
  const h = now.getHours()
  if (h < 5) return t('dashboard.greetNight')
  if (h < 9) return t('dashboard.greetMorning')
  if (h < 12) return t('dashboard.greetForenoon')
  if (h < 14) return t('dashboard.greetNoon')
  if (h < 18) return t('dashboard.greetAfternoon')
  return t('dashboard.greetEvening')
})
/* 拼接整行（中英文标点不同） */
const greetLine = computed(() =>
  t('dashboard.greetWithName', {
    greeting: greeting.value,
    name: store.userInfo?.nickname || store.userInfo?.username,
  }),
)

/* ---------- 权限展示 ---------- */
const perms = computed(() => store.userInfo?.perms || [])
const isSuper = computed(() => perms.value.includes('*'))
const expanded = ref(false)
const shownPerms = computed(() =>
  expanded.value ? perms.value : perms.value.slice(0, COLLAPSED_AT),
)

/* ---------- 统计（按权限预判：无权限的不发请求，避免全局 403 提示风暴；失败降级为 —） ---------- */
const userTotal = ref<number | null>(null)
const roleTotal = ref<number | null>(null)
const menuTotal = ref<number | null>(null)
const memberTotal = ref<number | null>(null)

const statCards = computed(() => [
  { label: t('dashboard.statAdmins'), value: userTotal.value, icon: User, tone: 't1' },
  { label: t('dashboard.statRoles'), value: roleTotal.value, icon: Avatar, tone: 't2' },
  { label: t('dashboard.statMenus'), value: menuTotal.value, icon: Tickets, tone: 't3' },
  { label: t('dashboard.statMembers'), value: memberTotal.value, icon: Iphone, tone: 't4' },
])

/* title/desc 存 i18n key，渲染时再翻译 */
const caps = [
  { icon: Key, title: 'dashboard.capJwksTitle', desc: 'dashboard.capJwksDesc' },
  { icon: Iphone, title: 'dashboard.capMemberTitle', desc: 'dashboard.capMemberDesc' },
  { icon: DocumentChecked, title: 'dashboard.capAuditTitle', desc: 'dashboard.capAuditDesc' },
  { icon: Avatar, title: 'dashboard.capRbacTitle', desc: 'dashboard.capRbacDesc' },
]

function countTree(nodes: any[]): number {
  return nodes.reduce((n, m) => n + 1 + (m.children?.length ? countTree(m.children) : 0), 0)
}

onMounted(async () => {
  const safe = (perm: string, fn: () => Promise<any>) =>
    store.hasPerm(perm) ? fn().catch(() => null) : null
  const [users, roles, menus, members] = await Promise.all([
    safe('user:list', () => userApi.page({ page: 1, size: 1 })),
    safe('role:list', () => roleApi.listAll()),
    safe('menu:list', () => menuApi.tree()),
    safe('member:list', () => memberApi.page({ page: 1, size: 1 })),
  ])
  userTotal.value = users ? (users as any).total : null
  roleTotal.value = roles ? (roles as any[]).length : null
  menuTotal.value = menus ? countTree(menus as any[]) : null
  memberTotal.value = members ? (members as any).total : null
})
</script>

<style scoped>
.dash {
  gap: 18px;
}

/* ---------- 问候横幅：暮色渐变 + 玻璃 ---------- */
.hero {
  position: relative;
  overflow: hidden;
  padding: 30px 34px;
  border-radius: 18px;
  background:
    linear-gradient(115deg, rgba(249, 115, 22, 0.16), rgba(168, 85, 247, 0.1) 46%, transparent 72%),
    rgba(255, 255, 255, 0.07);
  backdrop-filter: blur(22px) saturate(150%);
  -webkit-backdrop-filter: blur(22px) saturate(150%);
}

.hero-body {
  position: relative;
  z-index: 1;
  max-width: 640px;
}

.overline {
  font-size: 10px;
  letter-spacing: 0.3em;
  color: rgba(255, 255, 255, 0.45);
  margin-bottom: 10px;
}

.greet {
  margin: 0 0 12px;
  font-size: 26px;
  font-weight: 700;
  color: #fff;
  letter-spacing: 0.4px;
}

.hero-desc {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.75;
  color: rgba(255, 255, 255, 0.62);
}

/* 同心环装饰：暮色光晕（对应黄昏地平线） */
.hero-rings {
  position: absolute;
  right: 26px;
  top: 50%;
  transform: translateY(-50%);
  width: 300px;
  height: 300px;
  pointer-events: none;
}

.ring {
  position: absolute;
  inset: 0;
  margin: auto;
  border-radius: 50%;
  border: 1px solid rgba(249, 115, 22, 0.32);
}

.ring.r2 {
  border-color: rgba(168, 85, 247, 0.28);
}

.ring.r3 {
  border-color: rgba(255, 255, 255, 0.16);
}

.ring.r1 {
  width: 240px;
  height: 240px;
}

.ring.r2 {
  width: 170px;
  height: 170px;
}

.ring.r3 {
  width: 100px;
  height: 100px;
}

.core {
  position: absolute;
  inset: 0;
  margin: auto;
  width: 58px;
  height: 58px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  font-size: 11px;
  letter-spacing: 0.14em;
  color: #ffe8d6;
  background: linear-gradient(135deg, rgba(249, 115, 22, 0.4), rgba(168, 85, 247, 0.3));
  border: 1px solid rgba(249, 115, 22, 0.5);
  box-shadow: 0 0 32px rgba(249, 115, 22, 0.4);
  animation: pulse 3.6s ease-in-out infinite;
}

@keyframes pulse {
  50% {
    box-shadow: 0 0 48px rgba(249, 115, 22, 0.55);
  }
}

/* ---------- 统计卡片：玻璃 + 暮色图标 ---------- */
.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 14px;
}

.stat-card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 18px 20px;
  border-radius: 16px;
  transition: transform 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
}

.stat-card:hover {
  transform: translateY(-2px);
  border-color: rgba(249, 115, 22, 0.4);
  box-shadow:
    0 10px 30px rgba(0, 0, 0, 0.35),
    0 0 20px rgba(249, 115, 22, 0.12);
}

.stat-ico {
  flex: none;
  width: 44px;
  height: 44px;
  border-radius: 13px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
}

/* 暮色四色：橙 / 紫 / 玫红 / 琥珀 */
.stat-ico.t1 {
  background: linear-gradient(135deg, #f97316, #fb923c);
  box-shadow: 0 4px 16px rgba(249, 115, 22, 0.4);
}

.stat-ico.t2 {
  background: linear-gradient(135deg, #a855f7, #7c3aed);
  box-shadow: 0 4px 16px rgba(168, 85, 247, 0.4);
}

.stat-ico.t3 {
  background: linear-gradient(135deg, #eb5a8c, #e0705f);
  box-shadow: 0 4px 16px rgba(235, 90, 140, 0.38);
}

.stat-ico.t4 {
  background: linear-gradient(135deg, #fbbf24, #f97316);
  box-shadow: 0 4px 16px rgba(251, 191, 36, 0.36);
}

.stat-value {
  font-size: 24px;
  font-weight: 600;
  color: #fff;
  line-height: 1.1;
}

.stat-label {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.45);
  margin-top: 3px;
  letter-spacing: 0.3px;
}

/* ---------- 信息区：玻璃 ---------- */
.info-grid {
  display: grid;
  grid-template-columns: 3fr 2fr;
  gap: 14px;
  align-items: stretch;
}

.info-card {
  border-radius: 16px;
  padding: 18px 20px;
}

.info-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}

.info-head h3 {
  margin: 0;
  font-size: 14.5px;
  font-weight: 600;
  color: #fff;
  letter-spacing: 0.3px;
}

.info-tag {
  font-size: 10px;
  letter-spacing: 0.18em;
  color: #fdba74;
  padding: 3px 8px;
  border-radius: 999px;
  border: 1px solid rgba(249, 115, 22, 0.35);
  background: rgba(249, 115, 22, 0.09);
}

.super-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 14px 16px;
  border-radius: 12px;
  font-size: 13px;
  color: #ffedd5;
  background: linear-gradient(120deg, rgba(249, 115, 22, 0.2), rgba(168, 85, 247, 0.14));
  border: 1px solid rgba(249, 115, 22, 0.35);
}

.perm-cloud {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  max-height: 240px;
  overflow-y: auto;
}

.perm-chip {
  font-size: 11.5px;
  color: rgba(255, 255, 255, 0.85);
  padding: 4px 9px;
  border-radius: 7px;
  background: rgba(255, 255, 255, 0.09);
  border: 1px solid rgba(255, 255, 255, 0.2);
}

.expand-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  margin-top: 12px;
  padding: 5px 12px;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.65);
  background: transparent;
  border: 1px dashed rgba(255, 255, 255, 0.28);
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.15s;
}

.expand-btn:hover {
  color: #fdba74;
  border-color: rgba(249, 115, 22, 0.5);
}

.cap-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px 16px;
}

.cap-item {
  display: flex;
  gap: 11px;
  align-items: flex-start;
}

.cap-ico {
  flex: none;
  width: 32px;
  height: 32px;
  border-radius: 9px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fdba74;
  background: rgba(249, 115, 22, 0.12);
  border: 1px solid rgba(249, 115, 22, 0.3);
}

.cap-item b {
  display: block;
  font-size: 13px;
  font-weight: 600;
  color: #fff;
  margin-bottom: 2px;
}

.cap-item span {
  font-size: 11.5px;
  line-height: 1.5;
  color: rgba(255, 255, 255, 0.5);
}

.cap-foot {
  margin-top: 16px;
  padding-top: 12px;
  border-top: 1px dashed rgba(255, 255, 255, 0.16);
  font-size: 11.5px;
  color: rgba(255, 255, 255, 0.5);
}

.cap-foot code {
  color: #fdba74;
  font-size: 11px;
  padding: 1px 5px;
  border-radius: 5px;
  background: rgba(249, 115, 22, 0.1);
}

/* ---------- 响应式 ---------- */
@media (max-width: 1100px) {
  .stat-grid {
    grid-template-columns: repeat(2, 1fr);
  }

  .info-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 760px) {
  .hero-rings {
    display: none;
  }

  .hero {
    padding: 24px;
  }

  .cap-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 560px) {
  .stat-grid {
    grid-template-columns: 1fr;
  }
}
</style>
