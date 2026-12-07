<template>
  <el-container class="layout dusk-scene-deep">
    <!-- 侧边栏 -->
    <el-aside :width="collapsed ? '64px' : '236px'" class="iam-sidebar">
      <div class="brand" @click="router.push('/dashboard')">
        <BrandMark :size="26" />
        <transition name="el-fade-in">
          <span v-if="!collapsed" class="brand-text">
            <span class="brand-name">IAM</span>
            <span class="brand-sub mono">IAM CONSOLE</span>
          </span>
        </transition>
      </div>

      <el-scrollbar class="menu-scroll">
        <el-menu
          ref="menuRef"
          :default-active="route.path"
          :default-openeds="defaultOpeneds"
          :collapse="collapsed"
          :collapse-transition="false"
          router
          class="iam-side-menu"
        >
          <MenuTree :menus="store.menus" />
        </el-menu>
      </el-scrollbar>
    </el-aside>

    <el-container class="body-col">
      <!-- 顶栏 -->
      <el-header class="iam-topbar">
        <div class="topbar-left">
          <button class="ghost-btn" :title="collapsed ? t('layout.expandMenu') : t('layout.collapseMenu')" @click="collapsed = !collapsed">
            <el-icon :size="17"><Expand v-if="collapsed" /><Fold v-else /></el-icon>
          </button>
          <nav class="crumbs">
            <span class="crumb root">{{ t('layout.console') }}</span>
            <template v-for="(c, i) in crumbs" :key="i">
              <span class="crumb-sep">/</span>
              <span class="crumb" :class="{ last: i === crumbs.length - 1 }">{{ c }}</span>
            </template>
          </nav>
        </div>

        <div class="topbar-right">
          <span class="clock mono" :title="dateText">{{ clock }}</span>
          <LangSwitch />
          <button class="ghost-btn" :title="t('layout.fullscreen')" @click="toggleFullscreen">
            <el-icon :size="16"><FullScreen /></el-icon>
          </button>
          <el-dropdown popper-class="iam-user-popper" @command="onCommand">
            <button class="user-chip">
              <span class="avatar">{{ initials }}</span>
              <span class="user-meta">
                <span class="user-name">{{ store.userInfo?.nickname || store.userInfo?.username }}</span>
                <span class="user-sub mono">{{ store.userInfo?.username }}</span>
              </span>
              <el-icon class="caret" :size="13"><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <div class="dropdown-head">
                  <span class="avatar lg">{{ initials }}</span>
                  <div>
                    <div class="dh-name">{{ store.userInfo?.nickname || store.userInfo?.username }}</div>
                    <div class="dh-sub mono">{{ store.userInfo?.username }}</div>
                  </div>
                </div>
                <el-dropdown-item command="profile">
                  <el-icon><User /></el-icon>{{ t('layout.profile') }}
                </el-dropdown-item>
                <el-dropdown-item command="logout" divided>
                  <el-icon><SwitchButton /></el-icon>{{ t('layout.logout') }}
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <!-- 主区域：场景由外壳 .layout 提供 -->
      <el-main class="iam-main">
        <router-view v-slot="{ Component }">
          <transition name="page-fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </el-main>
    </el-container>

    <!-- 个人信息（含改密）：右上角下拉入口 -->
    <ProfileDialog v-model="profileVisible" />
    <!-- 默认密码强制修改：mustChangePassword 时不可关闭地覆盖整个控制台 -->
    <ForcePasswordDialog />
  </el-container>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import type { MenuInstance } from 'element-plus'
import MenuTree from '@/components/MenuTree.vue'
import BrandMark from '@/components/BrandMark.vue'
import LangSwitch from '@/components/LangSwitch.vue'
import ProfileDialog from '@/components/ProfileDialog.vue'
import ForcePasswordDialog from '@/components/ForcePasswordDialog.vue'
import { useAuthStore, type MenuNode } from '@/stores/auth'
import { menuLabel } from '@/i18n'

const route = useRoute()
const router = useRouter()
const store = useAuthStore()
const { t, locale } = useI18n()

/** 「个人信息」弹窗 */
const profileVisible = ref(false)

/** 窄屏默认收起侧边栏 */
const collapsed = ref(window.innerWidth < 1024)

const menuRef = ref<MenuInstance>()

/** 左侧菜单默认全部展开：收集所有含子节点的菜单 index（与 MenuTree 的 sub-menu index 规则一致） */
const defaultOpeneds = computed(() => {
  const keys: string[] = []
  const walk = (list: MenuNode[]) => {
    for (const m of list) {
      if (m.children?.length) {
        keys.push(m.path || String(m.id))
        walk(m.children)
      }
    }
  }
  walk(store.menus)
  return keys
})

/* el-menu 只在初始化时读一次 default-openeds，且折叠态下不生效：
   从折叠展开侧边栏时补一次全展开，保证任何入口进来默认都是展开的 */
watch(collapsed, (val) => {
  if (val) return
  nextTick(() => defaultOpeneds.value.forEach((k) => menuRef.value?.open(k)))
})

const initials = computed(() => {
  const name = store.userInfo?.nickname || store.userInfo?.username || '?'
  return name.slice(0, 1)
})

/** 面包屑：从菜单树里找到当前路由的名称链（名称经 menuLabel 国际化） */
const crumbs = computed(() => {
  const chain: string[] = []
  const walk = (list: MenuNode[]): boolean => {
    for (const m of list) {
      chain.push(menuLabel(m))
      if (m.path && m.path === route.path) return true
      if (m.children?.length && walk(m.children)) return true
      chain.pop()
    }
    return false
  }
  walk(store.menus)
  return chain
})

/** 顶栏时钟（时间格式与日期提示语跟随当前语言） */
const now = ref(new Date())
let timer: number | undefined
const clock = computed(() =>
  now.value.toLocaleTimeString(locale.value, { hour12: false }),
)
const dateText = computed(() =>
  now.value.toLocaleDateString(locale.value, { year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' }),
)

function toggleFullscreen() {
  if (document.fullscreenElement) document.exitFullscreen()
  else document.documentElement.requestFullscreen()
}

/** 路由切换后回到顶部 */
let mainEl: HTMLElement | null = null
watch(
  () => route.path,
  () => nextTick(() => mainEl?.scrollTo({ top: 0 })),
)

async function onCommand(cmd: string) {
  if (cmd === 'profile') {
    profileVisible.value = true
    return
  }
  if (cmd === 'logout') {
    await store.logout()
    ElMessage.success(t('layout.loggedOut'))
    router.push('/login')
  }
}

onMounted(() => {
  mainEl = document.querySelector('.iam-main')
  timer = window.setInterval(() => (now.value = new Date()), 1000)
})

onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<style scoped>
.layout {
  height: 100%;
}

/* ---------- 侧边栏：毛玻璃 ---------- */
.iam-sidebar {
  display: flex;
  flex-direction: column;
  background: rgba(16, 18, 40, 0.42);
  backdrop-filter: blur(24px) saturate(150%);
  -webkit-backdrop-filter: blur(24px) saturate(150%);
  /* 用内阴影画右边线，不占布局宽度：折叠态 logo 与菜单图标才能同轴对齐 */
  box-shadow: inset -1px 0 0 rgba(255, 255, 255, 0.14);
  transition: width 0.25s ease;
  overflow: hidden;
}

.brand {
  flex: none;
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 0 14px;
  cursor: pointer;
  border-bottom: 1px solid rgba(255, 255, 255, 0.12);
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.1;
  overflow: hidden;
  white-space: nowrap;
}

.brand-name {
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.5px;
  color: #fff;
}

.brand-sub {
  font-size: 8.5px;
  letter-spacing: 0.3em;
  color: rgba(255, 255, 255, 0.42);
  margin-top: 3px;
}

.menu-scroll {
  flex: 1;
}

/* ---------- 顶栏：毛玻璃 ---------- */
.iam-topbar {
  position: relative;
  z-index: 6;
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px 0 12px;
  background: rgba(16, 18, 40, 0.38);
  backdrop-filter: blur(24px) saturate(150%);
  -webkit-backdrop-filter: blur(24px) saturate(150%);
  border-bottom: 1px solid rgba(255, 255, 255, 0.12);
}

.topbar-left,
.topbar-right {
  display: flex;
  align-items: center;
  gap: 14px;
  min-width: 0;
}

.ghost-btn {
  width: 34px;
  height: 34px;
  flex: none;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.28);
  background: rgba(255, 255, 255, 0.1);
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: all 0.15s ease;
}

.ghost-btn:hover {
  color: #fff;
  border-color: rgba(255, 255, 255, 0.5);
  background: rgba(255, 255, 255, 0.18);
}

.crumbs {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13.5px;
  overflow: hidden;
  white-space: nowrap;
}

.crumb {
  color: rgba(255, 255, 255, 0.55);
  transition: color 0.2s;
}

.crumb.root {
  letter-spacing: 0.3px;
}

.crumb.last {
  color: #fff;
  font-weight: 600;
}

.crumb-sep {
  color: rgba(255, 255, 255, 0.35);
  font-size: 12px;
}

.clock {
  font-size: 13px;
  color: rgba(255, 255, 255, 0.8);
  letter-spacing: 0.08em;
  padding: 4px 10px;
  border-radius: 9px;
  border: 1px solid rgba(255, 255, 255, 0.24);
  background: rgba(255, 255, 255, 0.08);
}

/* ---------- 用户区 ---------- */
.user-chip {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 5px 10px 5px 5px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.28);
  background: rgba(255, 255, 255, 0.1);
  cursor: pointer;
  transition: all 0.15s ease;
}

.user-chip:hover {
  border-color: rgba(255, 255, 255, 0.5);
  background: rgba(255, 255, 255, 0.18);
}

.avatar {
  width: 30px;
  height: 30px;
  flex: none;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 600;
  color: #fff;
  background: linear-gradient(135deg, #f97316, #a855f7);
  box-shadow: 0 0 0 2px rgba(255, 255, 255, 0.25);
}

.avatar.lg {
  width: 40px;
  height: 40px;
  font-size: 16px;
}

.user-meta {
  display: flex;
  flex-direction: column;
  line-height: 1.2;
  text-align: left;
}

.user-name {
  font-size: 13px;
  font-weight: 600;
  color: #fff;
}

.user-sub {
  font-size: 10px;
  color: rgba(255, 255, 255, 0.45);
  margin-top: 1px;
}

.caret {
  color: rgba(255, 255, 255, 0.5);
  transition: transform 0.2s;
}

.user-chip:hover .caret {
  color: #fff;
}

/* ---------- 主区域：黄昏场景（比登录页压得更深，保证可读性） ---------- */
.body-col {
  min-width: 0;
}

.iam-main {
  position: relative;
  padding: 22px;
  overflow-y: auto;
  /* class 定义见 theme.css */
}

/* ---------- 响应式 ---------- */
@media (max-width: 900px) {
  .clock {
    display: none;
  }

  .iam-main {
    padding: 14px;
  }
}

@media (max-width: 700px) {
  .user-meta {
    display: none;
  }
}
</style>

<style>
/* 用户下拉浮层（teleport 到 body，需全局样式） */
.iam-user-popper .dropdown-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  margin-bottom: 4px;
  border-bottom: 1px solid var(--iam-border);
}

.iam-user-popper .dh-name {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--iam-text-1);
}

.iam-user-popper .dh-sub {
  font-size: 10.5px;
  color: var(--iam-text-3);
  margin-top: 2px;
}
</style>
