# IAM-Base

[English](README.md) | **简体中文**

前后端一体的身份与访问管理（IAM）基座：**一套代码，两种用法**——拉分支内嵌开发业务系统，或独立部署供业务系统走 API 依赖。

适用于各类管理后台：企业后端、ERP、游戏 / 小程序管理端。

## 界面预览

**登录页** —— 深色登录卡片，语言选择按浏览器记忆：

![登录页](docs/images/login.png)

**工作台** —— 侧边栏菜单由 RBAC 动态生成，深空控制台主题开箱即用：

![工作台](docs/images/dashboard.png)

## 功能

**管理员域（B 端 RBAC）**
- 用户 / 角色 / 菜单（目录 / 页面 / 按钮三级）/ 权限点管理
- 前端动态菜单路由 + `v-perm` 按钮级权限
- 中英文双语：控制台走 vue-i18n——页面、弹窗、提示与侧边栏菜单名全部跟随切换，顶栏与登录页均可切换语言，选择按浏览器记忆；后端业务提示按请求 `Accept-Language` 从 `messages*.properties` 解析，API 调用方同样拿到本地化文案
- 改密踢人、禁用即生效（token_version 机制）、refresh token 轮换
- 右上角用户菜单自助维护个人信息与修改密码（改密需校验旧密码；其他会话全部吊销，当前会话签发新 token 无感续期；手机号 / 邮箱带格式校验）
- 强制修改密码：仍以默认密码 `iam.login.default-password` 登录、或使用管理员发放的初始密码（创建用户 / 管理员重置）首登的账号，都会收到 `mustChangePassword=true`，前端弹不可关闭的改密窗直至本人设置新密码；接口层同步生效——改密前其余管理端接口一律返回 `4003`
- 防自我提权：`super_admin` 角色只属于内置 admin，不可外派、不可解除，admin 的密码只能本人修改；任何人都不能授出自己没有的权限，也不能操作权限高于自己的账号
- 管理域密码强度（`@StrongPassword`）：8-32 位且至少含大写 / 小写 / 数字 / 符号中的三类，本人改密、管理员重置、创建用户三处统一生效，规则在界面明示
- 操作审计日志（入参自动脱敏，保留期可配置）
- nginx 网关：IP 限流、安全响应头与内容安全策略
- 管理员登录日志（用户名 / IP / 浏览器标识 / 失败原因，失败尝试也留痕），审计日志与登录日志均有查询页面
- 登录防护分两个维度：按账号（失败计数、滑块验证码、锁定 2 小时）、按来源 IP（持续失败的来源会被暂时拒绝）

**会员域（C 端认证）**
- 手机号 + 密码注册登录（注册必须带短信验证码，证明手机号归属）、短信验证码登录、微信小程序登录（身份可插拔绑定）
- 会员管理：查询 / 禁用 / 重置密码 / 解绑身份 / 登录日志

**对外能力**
- RS256 双密钥：管理员与会员 token 在密码学层面互相隔离
- `GET /.well-known/jwks.json` 公钥端点：外部服务（如 Python agent 服务）本地验签，无需回调
- `POST /api/permissions/check` 轻量鉴权查询：与控制台同一套账号状态校验，已禁用 / 已被改密踢出的账号同样不通过

## 快速开始

依赖：Docker。

```bash
# 一键全栈：MySQL + 后端 + 前端（首次启动自动建库建表 + 种子数据）
docker compose up -d --build

# 前端  http://localhost        （管理控制台，nginx 托管）
# 后端  http://localhost:8081   （健康检查 /actuator/health）
```

默认管理员：`admin / 123456`（登录后请立即修改）。

JWT 签名密钥放在 `server/config/keys/`（已 gitignore），以 bind mount 挂进容器，镜像重建不换钥、token 不失效。生产环境请覆盖 `IAM_DB_*` 环境变量并保持 `TZ=Asia/Shanghai`。nginx 层做了 IP 限流（后台登录 `/api/admin/auth/login`、会员域登录 / 注册 / 发短信、滑块出图；超限返回 429 + JSON；阈值与说明见 `web/nginx.conf`，若部署在 LB/CDN 后需先用 realip 还原真实来源 IP，上游代理需覆盖而非追加 `X-Forwarded-For`）。后端 8081 与 MySQL 3306 只绑定本机回环地址——后端必须经 nginx 访问，直连会绕过限流并能伪造来源 IP。日志为双通道：`docker logs`（stdout，由 json-file 驱动轮转）+ 按天轮转的文件通道挂载在 `server/logs/`（保留 14 天），容器重建后历史仍可查。

需要热更新开发？只把 MySQL 留在 Docker，其余本地跑：

```bash
docker compose up -d mysql
cd server && SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
cd web && npm install && npm run dev   # http://localhost:5174
```

本地开发需要 Node `^20.19 || >=22.12`（Vite 8 的要求）。

### 测试

```bash
cd server && mvn test            # 单元测试 + 集成测试
cd web && npm test               # 前端（vitest）
cd web && npm run typecheck      # 不在构建流程里，改动 web/ 后请手动跑
```

后端集成测试通过 Testcontainers 启动一个一次性的 MySQL 8 容器，需要本机有 Docker；没有 Docker 时集成测试会被跳过，只跑单元测试。

[GitHub Actions](.github/workflows/ci.yml) 在每次推送到 `main`、提 Pull Request 和推送 `v*` 标签时跑以上全部检查，集成测试没有执行则判定失败。

dev profile 下短信验证码会直接回显在 `/api/member/auth/sms/send` 响应里，方便本地联调；生产环境严禁开启。基座自带的短信通道是占位实现（不发短信、只写日志，默认不记录验证码明文），上线前请实现 `SmsProvider` 接入真实通道。每个手机号 24 小时内最多发送 6 条验证码（`iam.sms.daily-limit`，dev profile 下放宽）。

## 技术栈

| 端 | 技术 |
|---|---|
| 后端 | Java 21 · Spring Boot 3.4 · MyBatis-Plus · MySQL 8 · nimbus-jose-jwt |
| 前端 | Vue 3 · TypeScript · Vite · Element Plus · Pinia |

## 基于本基座开发业务系统

- **拉分支内嵌**：fork 本仓库，业务代码放 `modules/biz`（表用 `biz_` 前缀），C 端接口挂 `/api/member/**`，管理端接口挂 `/api/admin/**` + `@RequiresPermission`
- **独立部署**：基座单独跑，业务系统（任意语言）验 JWT 或调 `/api/permissions/check`
- **AI / agent 能力**：另起 Python 服务，从 JWKS 端点取 member 公钥本地验签即可接入，基座语言不约束业务语言

详细规范（架构红线、目录结构、新增业务模块的分步指南）见 [AGENTS.md](AGENTS.md)。

## 安全

发现漏洞请私下反馈，见 [SECURITY.md](SECURITY.md)。面向用户的变更记录在 [CHANGELOG.md](CHANGELOG.md)。

## License

[MIT](LICENSE)
