<template>
  <el-container class="layout">
    <el-aside :width="collapsed ? '64px' : '220px'" class="aside">
      <div class="logo">
        <span v-if="!collapsed">iam-base</span>
        <span v-else>i</span>
      </div>
      <el-menu
        :default-active="route.path"
        :collapse="collapsed"
        router
        class="menu"
      >
        <MenuTree :menus="store.menus" />
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <div class="header-left">
          <el-icon class="fold" @click="collapsed = !collapsed">
            <Fold v-if="!collapsed" />
            <Expand v-else />
          </el-icon>
        </div>
        <div class="header-right">
          <el-dropdown @command="onCommand">
            <span class="user">
              <el-avatar :size="28">{{ initials }}</el-avatar>
              <span class="nick">{{ store.userInfo?.nickname || store.userInfo?.username }}</span>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import MenuTree from '@/components/MenuTree.vue'
import { useAuthStore } from '@/stores/auth'
import { authApi } from '@/api/system'
import { clearTokens, loadTokens } from '@/api/http'

const route = useRoute()
const router = useRouter()
const store = useAuthStore()
const collapsed = ref(false)

const initials = computed(() => {
  const name = store.userInfo?.nickname || store.userInfo?.username || '?'
  return name.slice(0, 1)
})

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
</script>

<style scoped>
.layout {
  height: 100%;
}
.aside {
  background: #001529;
  transition: width 0.2s;
  overflow: hidden;
}
.logo {
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 18px;
  font-weight: 600;
  letter-spacing: 1px;
}
.menu {
  border-right: none;
  background: #001529;
}
:deep(.el-menu) {
  background: #001529;
}
:deep(.el-menu-item:hover),
:deep(.el-sub-menu__title:hover) {
  background: #112a4c;
}
:deep(.el-menu-item.is-active) {
  background: #1677ff;
}
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid #e5e7eb;
  background: #fff;
}
.header-left .fold {
  font-size: 20px;
  cursor: pointer;
}
.user {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
}
.nick {
  font-size: 14px;
}
.main {
  background: #f5f6f8;
}
</style>

<style>
/* 侧边菜单深色主题（el-menu collapse 模式下浮层） */
.el-menu--vertical .el-menu {
  background: #001529;
}
.el-popper.is-dark {
  background: #001529;
}
</style>
