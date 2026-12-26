-- ============================================================================
-- two_auth_principal｜凭据表（D60 DEC-01 建表，用户 2026-12-13 授权）
--
-- 命名依据：matrix L239 的 D-18 冻结条「身份表命名迁移 d60_auth_principal → two_auth_principal」。
--   本文件即该条的落地件。表名遵守新规 ^two_[a-z0-9_]+$，不含代际号（对齐 two_ticket_draft /
--   two_spare_part_stock 同构前缀）。代码侧唯一消费点：PrincipalRepository.SELECT_BY_HASH。
--
-- 安全边界（逐条自证，禁靠注释声称）：
--   1. 仅 CREATE TABLE IF NOT EXISTS；无 DROP / TRUNCATE / ALTER / RENAME；
--   2. 不触碰任何既有表——本库为跨线共用（实测含 one_auth_principal 与 d39–d44_auth_principal
--      六枚同构表），本文件对这些表零引用、零写入；
--   3. 无历史数据 DELETE；执行完的库面差异 = 只多一张空表；
--   4. 本文件不含 INSERT。合成数据一律由测试运行时现插，user_id / tenant_id / dept_id
--      带 two-fixture- 前缀，当代清理；token 的 SHA-256 值禁写入本文件与任何证据件
--      （DEC-03 实质口径：零凭据明文／零凭据摘要）。
--
-- 列形依据（本代实测，非推定）：
--   · PrincipalRepository.SELECT_BY_HASH 取 8 列，本表逐列对齐，不多不少，
--     否则 SELECT 报 1054（Unknown column）或读空；
--   · 与库内 d39–d44_auth_principal 同构（token_sha256 CHAR(64) PK ＋ 三轴 VARCHAR(64)
--     ＋ device_scopes JSON ＋ role ENUM ＋ enabled TINYINT(1) ＋ expires_at DATETIME NULL
--     ＋ created_at DEFAULT CURRENT_TIMESTAMP ＋ user_id 索引）；
--   · device_scopes 取 JSON 而非 TEXT：对齐 d39–d44 五枚实测形；one_auth_principal 用 TEXT
--     属前代差异，本表采多数同构形（AuthPrincipal 侧按字符串读出后 Jackson 解析，两者皆可）。
--
-- COLLATE 依据：对齐同目录 schema-two-ticket-draft.sql 注记——two_* 表列级实测
--   utf8mb4_0900_ai_ci，@@collation_server 同值。建成 general_ci 的后果是跨表 join 报 1267
--   （Illegal mix of collations）。
--
-- 主键取舍：采 token_sha256 为 PK，不引入代理 id。理由——本表唯一访问路径是
--   WHERE token_sha256 = ? 的点查，哈希本身即唯一业务键；代理 id 会多一列零用途字段，
--   且与库内六枚同构表形状不一致。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `two_auth_principal` (
  `token_sha256` CHAR(64)     NOT NULL COMMENT 'Bearer token 的 SHA-256 小写 hex（AuthTokenHasher 同口径）；明文永不入库',
  `user_id`      VARCHAR(64)  NOT NULL COMMENT '身份轴一：发起用户；合成数据前缀 two-fixture-',
  `tenant_id`    VARCHAR(64)  NOT NULL COMMENT '身份轴二：租户；null 一律拒（PermissionScope 实测）',
  `dept_id`      VARCHAR(64)      NULL COMMENT '身份轴三：部门；可空',
  `device_scopes` JSON            NULL COMMENT '设备可见范围数组；PermissionScope.allows 末段为字面成员判定，ALL 非通配',
  `role`         ENUM('USER','ADMIN') NOT NULL DEFAULT 'USER' COMMENT 'G3 ROLE 轴；admin 不 bypass 租户（实测）',
  `enabled`      TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '0 → AUTH_DISABLED（fail-closed，不降级为无过滤）',
  `expires_at`   DATETIME         NULL COMMENT 'NULL＝永不过期；早于当前时刻 → AUTH_EXPIRED',
  `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '行落库时刻，仅审计可读',
  PRIMARY KEY (`token_sha256`),
  KEY `idx_two_auth_principal_user` (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = 'MCP 身份链凭据表（D60 DEC-01）；只读消费，写入由测试夹具受控执行并当代清理';
