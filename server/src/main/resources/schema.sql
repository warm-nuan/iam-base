-- ============================================================
-- iam-base schema（幂等，可重复执行）
-- 管理员域 sys_* / 会员域 member_* / 共享基础设施 sys_refresh_token
-- ============================================================

-- ── 管理员域 ──────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS sys_user (
    id            BIGINT       NOT NULL PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    nickname      VARCHAR(64)  NOT NULL DEFAULT '',
    email         VARCHAR(128) NOT NULL DEFAULT '',
    phone         VARCHAR(32)  NOT NULL DEFAULT '',
    status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0禁用',
    token_version INT          NOT NULL DEFAULT 0 COMMENT '改密/踢人时+1，旧token失效',
    must_change_pwd TINYINT    NOT NULL DEFAULT 0 COMMENT '管理员发放的初始密码：1=登录后强制修改',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='管理员用户';

CREATE TABLE IF NOT EXISTS sys_role (
    id         BIGINT      NOT NULL PRIMARY KEY,
    code       VARCHAR(64) NOT NULL,
    name       VARCHAR(64) NOT NULL,
    sort       INT         NOT NULL DEFAULT 0,
    status     TINYINT     NOT NULL DEFAULT 1,
    remark     VARCHAR(255)         DEFAULT '',
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='角色';

CREATE TABLE IF NOT EXISTS sys_menu (
    id         BIGINT       NOT NULL PRIMARY KEY,
    parent_id  BIGINT       NOT NULL DEFAULT 0,
    name       VARCHAR(64)  NOT NULL,
    menu_type  TINYINT      NOT NULL DEFAULT 1 COMMENT '1目录 2菜单 3按钮',
    path       VARCHAR(255) NOT NULL DEFAULT '',
    component  VARCHAR(255) NOT NULL DEFAULT '',
    perms      VARCHAR(128) NOT NULL DEFAULT '' COMMENT '权限标识，如 user:list',
    icon       VARCHAR(64)  NOT NULL DEFAULT '',
    sort       INT          NOT NULL DEFAULT 0,
    visible    TINYINT      NOT NULL DEFAULT 1,
    status     TINYINT      NOT NULL DEFAULT 1,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_parent (parent_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='菜单/权限点';

CREATE TABLE IF NOT EXISTS sys_user_role (
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, role_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='用户-角色';

CREATE TABLE IF NOT EXISTS sys_role_menu (
    role_id BIGINT NOT NULL,
    menu_id BIGINT NOT NULL,
    PRIMARY KEY (role_id, menu_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='角色-菜单';

CREATE TABLE IF NOT EXISTS sys_audit_log (
    id         BIGINT        NOT NULL PRIMARY KEY,
    user_id    BIGINT                 DEFAULT NULL,
    username   VARCHAR(64)   NOT NULL DEFAULT '',
    module     VARCHAR(64)   NOT NULL DEFAULT '',
    action     VARCHAR(128)  NOT NULL DEFAULT '',
    detail     VARCHAR(1000) NOT NULL DEFAULT '',
    method     VARCHAR(16)   NOT NULL DEFAULT '',
    uri        VARCHAR(255)  NOT NULL DEFAULT '',
    ip         VARCHAR(64)   NOT NULL DEFAULT '',
    status     TINYINT       NOT NULL DEFAULT 1 COMMENT '1成功 0失败',
    created_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_user (user_id),
    KEY idx_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='操作审计日志';

CREATE TABLE IF NOT EXISTS sys_login_log (
    id          BIGINT       NOT NULL PRIMARY KEY,
    user_id     BIGINT                DEFAULT NULL COMMENT '成功/禁用时取自用户表，其余为 NULL',
    username    VARCHAR(64)  NOT NULL DEFAULT '',
    ip          VARCHAR(64)  NOT NULL DEFAULT '',
    user_agent  VARCHAR(255) NOT NULL DEFAULT '',
    success     TINYINT      NOT NULL DEFAULT 1 COMMENT '1成功 0失败',
    fail_reason VARCHAR(128) NOT NULL DEFAULT '',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_user (user_id),
    KEY idx_username (username),
    KEY idx_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='管理员登录日志';

-- ── 共享基础设施：两域共用的 refresh token 存储 ────────────
CREATE TABLE IF NOT EXISTS sys_refresh_token (    id         BIGINT      NOT NULL PRIMARY KEY,
    token_hash CHAR(64)    NOT NULL,
    domain     VARCHAR(16) NOT NULL COMMENT 'admin / member',
    user_id    BIGINT      NOT NULL,
    expires_at DATETIME    NOT NULL,
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_ip VARCHAR(64) NOT NULL DEFAULT '',
    UNIQUE KEY uk_token_hash (token_hash),
    KEY idx_user (domain, user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='refresh token（存SHA-256摘要，轮换制）';

-- ── 共享基础设施：登录失败保护（两域共用，按 guard_key 隔离）──
CREATE TABLE IF NOT EXISTS sys_login_guard (
    guard_key    VARCHAR(191) NOT NULL COMMENT 'admin:用户名 / member:手机号等标识',
    fail_count   INT          NOT NULL DEFAULT 0 COMMENT '连续密码错误次数',
    locked_until DATETIME              DEFAULT NULL COMMENT '锁定截止时间，NULL 未锁定；到期视为自动解锁',
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (guard_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='登录失败保护（滑块验证码阈值 / 锁定）';

-- ── 会员域 ────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS member_user (
    id            BIGINT       NOT NULL PRIMARY KEY,
    nickname      VARCHAR(64)  NOT NULL DEFAULT '',
    avatar        VARCHAR(512) NOT NULL DEFAULT '',
    gender        TINYINT      NOT NULL DEFAULT 0 COMMENT '0未知 1男 2女',
    status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1正常 0禁用',
    registered_ip VARCHAR(64)  NOT NULL DEFAULT '',
    last_login_at DATETIME              DEFAULT NULL,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_nickname (nickname)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='会员主表';

CREATE TABLE IF NOT EXISTS member_auth (
    id            BIGINT       NOT NULL PRIMARY KEY,
    member_id     BIGINT       NOT NULL,
    identity_type VARCHAR(16)  NOT NULL COMMENT 'phone / email / wechat',
    identifier    VARCHAR(128) NOT NULL COMMENT '手机号 / 邮箱 / openid',
    credential    VARCHAR(100)          DEFAULT NULL COMMENT 'bcrypt哈希；wechat登录为NULL',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_ident (identity_type, identifier),
    KEY idx_member (member_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='会员登录身份（一人可绑多个）';

CREATE TABLE IF NOT EXISTS member_login_log (
    id            BIGINT       NOT NULL PRIMARY KEY,
    member_id     BIGINT                DEFAULT NULL,
    identity_type VARCHAR(16)  NOT NULL DEFAULT '',
    identifier    VARCHAR(128) NOT NULL DEFAULT '',
    ip            VARCHAR(64)  NOT NULL DEFAULT '',
    user_agent    VARCHAR(255) NOT NULL DEFAULT '',
    success       TINYINT      NOT NULL DEFAULT 1,
    fail_reason   VARCHAR(128) NOT NULL DEFAULT '',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_member (member_id),
    KEY idx_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='会员登录记录';
