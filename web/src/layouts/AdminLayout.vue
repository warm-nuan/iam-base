<template>
  <el-container class="layout">
    <!-- 侧边栏 -->
    <el-aside :width="collapsed ? '64px' : '236px'" class="iam-sidebar">
      <div class="brand" @click="router.push('/dashboard')">
        <BrandMark :size="26" />
        <transition name="el-fade-in">
          <span v-if="!collapsed" class="brand-text">
            <span class="brand-name">iam-base</span>
            <span class="brand-sub mono">IAM CONSOLE</span>
          </span>
        </transition>
      </div>

      <el-scrollbar class="menu-scroll">
        <el-menu
          :default-active="route.path"
          :collapse="collapsed"
          :collapse-transition="false"
          router
          class="iam-side-menu"
        >
          <MenuTree :menus="store.menus" />
        </el-menu>
      </el-scrollbar>

      <div v-if="!collapsed" class="side-foot mono">RS256 · DUAL-DOMAIN</div>
    </el-aside>

    <el-container class="body-col">
      <!-- 顶栏 -->
      <el-header class="iam-topbar">
        <div class="topbar-left">
          <button class="ghost-btn" :title="collapsed ? '展开菜单' : '收起菜单'" @click="collapsed = !collapsed">
            <el-icon :size="17"><Expand v-if="collapsed" /><Fold v-else /></el-icon>
          </button>
          <nav class="crumbs">
            <span class="crumb root">控制台</span>
            <template v-for="(c, i) in crumbs" :key="i">
              <span class="crumb-sep">/</span>
              <span class="crumb" :class="{ last: i === crumbs.length - 1 }">{{ c }}</span>
            </template>
          </nav>
        </div>

        <div class="topbar-right">
          <span class="clock mono" :title="dateText">{{ clock }}</span>
          <button class="ghost-btn" title="全屏" @click="toggleFullscreen">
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
                <el-dropdown-item command="logout" divided>
                  <el-icon><SwitchButton /></el-icon>退出登录
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <!-- 主区域 -->
      <el-main class="iam-main">
        <router-view v-slot="{ Component }">
          <transition name="page-fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import MenuTree from '@/components/MenuTree.vue'
import BrandMark from '@/components/BrandMark.vue'
import { useAuthStore, type MenuNode } from '@/stores/auth'
import { authApi } from '@/api/system'
import { clearTokens, loadTokens } from '@/api/http'

const route = useRoute()
const router = useRouter()
const store = useAuthStore()

/** 窄屏默认收起侧边栏 */
const collapsed = ref(window.innerWidth < 1024)

const initials = computed(() => {
  const name = store.userInfo?.nickname || store.userInfo?.username || '?'
  return name.slice(0, 1)
})

/** 面包屑：从菜单树里找到当前路由的名称链 */
const crumbs = computed(() => {
  const chain: string[] = []
  const walk = (list: MenuNode[]): boolean => {
    for (const m of list) {
      chain.push(m.name)
      if (m.path && m.path === route.path) return true
      if (m.children?.length && walk(m.children)) return true
      chain.pop()
    }
    return false
  }
  walk(store.menus)
  return chain
})

/** 顶栏时钟 */
const now = ref(new Date())
let timer: number | undefined
const clock = computed(() =>
  now.value.toLocaleTimeString('zh-CN', { hour12: false }),
)
const dateText = computed(() =>
  now.value.toLocaleDateString('zh-CN', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' }),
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
  if (cmd === 'logout') {
    const t = loadTokens()
    if (t?.refreshToken) {
      try {
        await authApi.logout(t.refreshToken)
      } catch {
        /* 登出接口失败也继续本地清理 */
      }
    }
    clearTokens()
    store.reset()
    ElMessage.success('已退出登录')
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

/* ---------- 侧边栏 ---------- */
.iam-sidebar {
  display: flex;
  flex-direction: column;
  background:
    radial-gradient(360px 200px at 0% 0%, rgba(79, 124, 255, 0.08), transparent 62%),
    linear-gradient(180deg, #0b1322, #090f1c);
  border-right: 1px solid var(--iam-border);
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
  border-bottom: 1px solid var(--iam-border);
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
  color: var(--iam-text-1);
}

.brand-sub {
  font-size: 8.5px;
  letter-spacing: 0.3em;
  color: var(--iam-text-3);
  margin-top: 3px;
}

.menu-scroll {
  flex: 1;
}

.side-foot {
  flex: none;
  padding: 12px 0 14px;
  text-align: center;
  font-size: 9px;
  letter-spacing: 0.24em;
  color: var(--iam-text-3);
  border-top: 1px solid var(--iam-border);
}

/* ---------- 顶栏 ---------- */
.iam-topbar {
  position: relative;
  z-index: 6;
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 20px 0 12px;
  background: rgba(10, 16, 31, 0.72);
  backdrop-filter: blur(14px);
  border-bottom: 1px solid var(--iam-border);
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
  border-radius: 9px;
  border: 1px solid var(--iam-border);
  background: rgba(148, 163, 184, 0.05);
  color: var(--iam-text-2);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: all 0.15s ease;
}

.ghost-btn:hover {
  color: #fff;
  border-color: rgba(79, 124, 255, 0.5);
  background: rgba(79, 124, 255, 0.1);
  box-shadow: 0 0 14px rgba(79, 124, 255, 0.22);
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
  color: var(--iam-text-3);
  transition: color 0.2s;
}

.crumb.root {
  letter-spacing: 0.3px;
}

.crumb.last {
  color: var(--iam-text-1);
  font-weight: 600;
}

.crumb-sep {
  color: var(--iam-text-3);
  opacity: 0.5;
  font-size: 12px;
}

.clock {
  font-size: 13px;
  color: var(--iam-text-2);
  letter-spacing: 0.08em;
  padding: 4px 10px;
  border-radius: 8px;
  border: 1px solid var(--iam-border);
  background: rgba(7, 11, 21, 0.45);
}

/* ---------- 用户区 ---------- */
.user-chip {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 5px 10px 5px 5px;
  border-radius: 999px;
  border: 1px solid var(--iam-border);
  background: rgba(148, 163, 184, 0.05);
  cursor: pointer;
  transition: all 0.15s ease;
}

.user-chip:hover {
  border-color: rgba(79, 124, 255, 0.45);
  background: rgba(79, 124, 255, 0.08);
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
  background: linear-gradient(135deg, #4f7cff, #22d3ee);
  box-shadow: 0 0 0 2px rgba(79, 124, 255, 0.22);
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
  color: var(--iam-text-1);
}

.user-sub {
  font-size: 10px;
  color: var(--iam-text-3);
  margin-top: 1px;
}

.caret {
  color: var(--iam-text-3);
  transition: transform 0.2s;
}

.user-chip:hover .caret {
  color: var(--iam-text-2);
}

/* ---------- 主区域 ---------- */
.body-col {
  min-width: 0;
}

.iam-main {
  position: relative;
  padding: 22px;
  overflow-y: auto;
  background:
    radial-gradient(1100px 460px at 82% -8%, rgba(34, 211, 238, 0.055), transparent 62%),
    radial-gradient(900px 420px at 8% -10%, rgba(79, 124, 255, 0.065), transparent 62%),
    var(--iam-canvas);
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
