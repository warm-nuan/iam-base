import { fileURLToPath, URL } from 'node:url'
import { defineConfig, mergeConfig } from 'vitest/config'
import viteConfig from './vite.config'

// 只给 vitest 用（vitest 优先读取 vitest.config.ts）：沿用 vite.config 的插件与 @ 别名，
// 不改动构建配置本身。源码目录保持干净：测试放在 tests/ 下，不进 vue-tsc 的检查范围
export default mergeConfig(
  viteConfig,
  defineConfig({
    test: {
      environment: 'happy-dom',
      include: ['tests/**/*.spec.ts'],
      // 每个用例结束后还原 vi.spyOn / 状态快照：用例之间不共享 mock
      restoreMocks: true,
    },
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
        '@tests': fileURLToPath(new URL('./tests', import.meta.url)),
      },
    },
  }),
)
