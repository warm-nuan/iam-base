# AGENTS.md

面向 AI 编码代理（Claude Code / Codex / Cursor 等）的项目指南。修改本仓库前请先读完本文。

## 这是什么项目

iam-base 是一个前后端一体的**权限管理基座**，用于拉分支快速开发业务系统：

- **管理员域**（B 端）：用户 / 角色 / 菜单 / 权限点，标准 RBAC，前端动态菜单路由
- **会员域**（C 端）：手机号+密码 / 短信 / 微信小程序登录，扁平身份（无角色菜单）
- 两种使用方式：**拉分支内嵌开发**（基座代码 + 业务代码同进程）或 **独立部署**（业务系统走 HTTP API + JWT 验签）
- 目标场景：独立项目、ERP、游戏 App / 小程序的管理后台

## 架构红线（改代码前必读，违反即事故）

1. **双身份域隔离是密码学层面的**。`sys_user`（管理员）与 `member_user`（会员）完全分表，JWT 用两把独立 RSA 密钥签发（kid: `iam-admin` / `iam-member`），见 `server/.../security/Domain.java` 与 `KeyManager.java`。
   - 永远不要把两个域合并成一张 user 表 + type 字段
   - 永远不要让两个域共用签名密钥；agent / 外部服务只装 member 公钥时，admin token 必须验签失败
2. **基座不写业务逻辑**。业务代码（订单、商品等）通过拉分支后新增模块实现，不要把业务字段塞进 `sys_*` / `member_*` 表。业务表请用业务前缀（如 `biz_`）。
3. **会员域没有 RBAC**。VIP / 等级 / 分组是业务属性，放业务侧表。不要给会员加角色菜单。
4. **密钥文件 `server/config/keys/` 绝不提交**（已在 .gitignore）。泄露 = 可伪造任意 token。
5. `iam.sms.echo-code` 只允许在 dev profile 为 true（验证码回显）。生产配置一律 false。
6. 内置账号 `admin/123456`（id=1）与 `super_admin` 角色（code，跳过所有权限检查）受保护：不可删除、不可禁用。
7. 密码用 BCrypt；refresh token 库里只存 SHA-256 摘要且一次性轮换。审计切面会脱敏 `password/token/secret/code` 字段——新增敏感字段名时同步改 `AuditAspect.SENSITIVE` 正则。

## 技术栈与版本

| 层 | 选型 |
|---|---|
| 后端 | Java 21 + Spring Boot 3.4 + MyBatis-Plus 3.5 + MySQL 8 |
| 认证 | nimbus-jose-jwt（RS256 手写 TokenService，不用 Spring Security 过滤器链） |
| 密码 | spring-security-crypto 的 BCryptPasswordEncoder（仅此一个 spring-security 依赖） |
| 前端 | Vue 3.5 + TypeScript + Vite + Element Plus + Pinia + vue-router |

## 常用命令

```bash
# 1. 本地 MySQL（首次自动建库）
docker compose up -d

# 2. 后端（dev profile：SQL 日志 + 短信回显）
cd server && SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
#   健康检查 http://localhost:8081/actuator/health

# 3. 前端（端口固定 5174，代理 /api 与 /.well-known 到 8081）
cd web && npm install && npm run dev

# 4. 前端构建
cd web && npm run build
```

改完后端的验收方式（至少跑通）：admin 登录 → 带 token 调 `/api/admin/auth/menus` → 用返回 token 调 `/api/permissions/check`。

## 开发约定

### 文档与提交（开源仓库规范）
- `README.md` 为英文默认版，`README.zh-CN.md` 为中文版，两者顶部互链；改功能时**两份同步更新**
- Git 提交信息默认**英文**，conventional commits 风格（`feat:` / `fix:` / `docs:` / `refactor:`），一行摘要 + 可选正文
- 仓库已配置仓库级 git 身份（warm-nuan + GitHub noreply 邮箱）；不要改回全局公司身份，避免公司邮箱进入公开历史

### 后端
- 统一响应 `R<T>`：`code=0` 成功；业务失败 `BizException`（HTTP 200 + code 4xx）；认证失败 HTTP 401/403（拦截器直写）
- 接口鉴权：Controller 方法上 `@RequiresPermission("user:list")`；写操作同时加 `@AuditLog(module, action)`
- 权限点命名 `模块:动作`（`user:create`、`member:unbind`）。**新增权限点 = sys_menu 加一行 type=3 的按钮记录 + 分配给角色**，代码里引用同名标识
- 实体继承 `BaseEntity`（id 雪花 + createdAt 自动填充）；`updatedAt` 各实体自带 `FieldFill.INSERT_UPDATE`
- 分页用 `Page.of(page, size)` + `PageResult.of()`；SQL 建表进 `schema.sql`，保持幂等（IF NOT EXISTS）

### 前端
- 页面放 `src/views/<模块>/index.vue`，与菜单表 `component` 字段一一对应（如 `system/user/index`）
- 按钮权限用 `v-perm="'user:create'"`；接口走 `src/api/` 封装，拦截器已处理 401 自动刷新
- 新增页面三步：写 vue 文件 → 菜单管理里加菜单（component 填相对路径）→ 分配给角色

### 新增一个业务模块（拉分支后的标准动作）
1. `schema.sql` 加 `biz_*` 表；后端在 `modules/` 下建 `biz` 模块（entity/mapper/service/controller）
2. C 端接口挂 `/api/member/...`（会员 token 自动可调），管理端接口挂 `/api/admin/...` + `@RequiresPermission`
3. 菜单表加菜单与按钮权限点，前端加页面，角色分配
4. AI 服务（可选）：另起 Python 服务，从 `/.well-known/jwks.json` 取 member 公钥本地验签，或调 `/api/permissions/check`

## 已知边界（贡献 / 二开时注意）

- 验证码与「60 秒重发」限制在内存（单实例语义）；多实例部署需换 Redis 实现 `SmsCodeService`
- 登录无失败次数限制与图形验证码；公网生产建议在网关或应用层补
- `SysMenuService.buildTree` 是 O(n²) 的父节点查找，菜单量 <500 无感知；更多则改为一次 groupBy
- 本地默认数据库口令仅用于开发环境，生产一律用 `IAM_DB_*` 环境变量覆盖并改用强口令

## 数据库连接（本地默认）

`jdbc:mysql://localhost:3306/iam_base`。生产用 `IAM_DB_*` 环境变量覆盖。
