<template>
  <div>
    <el-row :gutter="16">
      <el-col :span="8">
        <el-card>
          <template #header>欢迎</template>
          <p>{{ store.userInfo?.nickname || store.userInfo?.username }}，你好。</p>
          <p style="color: #999; font-size: 13px">
            这是 iam-base 基座的默认首页。左侧菜单由后端角色动态下发；
            在「菜单管理」里把 component 指向你的业务页面即可扩展。
          </p>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card>
          <template #header>你的权限</template>
          <el-tag v-for="p in permPreview" :key="p" style="margin: 0 4px 4px 0">{{ p }}</el-tag>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card>
          <template #header>基座能力</template>
          <ul style="color: #666; font-size: 13px; padding-left: 18px; line-height: 1.9">
            <li>管理员域 RBAC：用户 / 角色 / 菜单 / 权限点</li>
            <li>会员域：手机号 / 短信 / 微信登录，独立 token</li>
            <li>RS256 双密钥，JWKS 端点供外部服务本地验签</li>
            <li>操作审计与会员登录日志</li>
          </ul>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useAuthStore } from '@/stores/auth'

const store = useAuthStore()
const permPreview = computed(() => (store.userInfo?.perms || []).slice(0, 20))
</script>
