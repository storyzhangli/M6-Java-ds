-- ============================================================================
-- D52 人工审批与审计：two_ticket_approval（任务书 §7.2，A15；用户授权 D-02 后人工执行）
--
-- 安全边界自证四条（照 D51 schema-two-ticket-draft.sql 风格）：
--   ① 本文件仅 CREATE TABLE IF NOT EXISTS 一条语句，无 DROP / TRUNCATE / ALTER / DELETE；
--   ② 不触碰任何历史表（two_ticket_draft、knowledge_*、prompt_* 等均不出现在本文件）；
--   ③ 执行完库面差异 = 只多一张空表（对账臂见 evidence/D52/db/）；
--   ④ collation 显式 utf8mb4_0900_ai_ci（对齐 F12/D51 实测基准；建成 general_ci 会与
--      knowledge_document join 报 1267 类错——D51 已记教训）。
--
-- 两枚唯一键分工（任务书 §5.2，注释写死防误读）：
--   uk_two_ticket_approval_key —— 管「同一审批人同一动作重放不产生第二行」（I4）；
--   uk_two_ticket_approval_id  —— 对外标识的防御性约束（对齐 D51 注 2 处理）；
--   两枚都【不管抢审】——异人抢审的唯一正确性落点是草稿表 CAS 影响行数（§5.2）。
--
-- 只追加载体（I5）：本表无 updated_at（区别于 two_ticket_draft 的防御性保留列），
--   任何路径禁 UPDATE/DELETE；夹具清理走显式 SQL 并留痕（§7.3 T7）。
-- ============================================================================

CREATE TABLE IF NOT EXISTS `two_ticket_approval` (
  `id`               BIGINT       NOT NULL AUTO_INCREMENT,
  `approval_id`      VARCHAR(64)  NOT NULL COMMENT 'AP- + sha256 前 32，由幂等键派生',
  `idempotency_key`  VARCHAR(64)  NOT NULL COMMENT '审批幂等键；服务端构造；写入后不可变',
  `draft_id`         VARCHAR(64)  NOT NULL COMMENT '被裁决草稿，前缀 DR-',
  `tenant_id`        VARCHAR(64)  NOT NULL COMMENT '服务端 AuthContext，禁自报',
  `approver_user_id` VARCHAR(64)  NOT NULL COMMENT '同上',
  `approver_role`    VARCHAR(16)  NOT NULL COMMENT '恒 ADMIN（唯一合法审批角色）',
  `decision`         VARCHAR(16)  NOT NULL COMMENT 'APPROVED | REJECTED',
  `comment`          VARCHAR(512) NOT NULL COMMENT '驳回必填；空串合法，禁写「无」',
  `status_before`    VARCHAR(32)  NOT NULL COMMENT '裁决读取到的草稿态',
  `status_after`     VARCHAR(32)  NOT NULL COMMENT '本次试图写入的目标态',
  `effective`        TINYINT(1)   NOT NULL COMMENT '1=CAS 抢赢生效；0=抢败/过期/已裁决未生效',
  `expired_at_apply` TINYINT(1)   NOT NULL COMMENT '1=发起时已超 TTL',
  `ttl_millis`       BIGINT       NOT NULL COMMENT '判定所用 TTL（可重放）',
  `draft_created_at` DATETIME(6)  NOT NULL COMMENT 'TTL 基准快照',
  `decided_at`       DATETIME(6)  NOT NULL COMMENT '裁决时刻（服务端时钟，入参注入）',
  `trace_id`         VARCHAR(64)  NOT NULL,
  `request_id`       VARCHAR(64)  NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_ticket_approval_id`  (`approval_id`),
  UNIQUE KEY `uk_two_ticket_approval_key` (`idempotency_key`),
  KEY `idx_two_ticket_approval_draft` (`tenant_id`, `draft_id`, `decided_at`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
