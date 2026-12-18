-- ============================================================================
-- D64 Workflow 与 Agent 边界设计：two_workflow_run（任务书 §14 DEC-11 乙；本代唯一新表）
--
-- 定位（必须先读，防误用）：本表是<b>链路轨迹台账</b>，不是业务状态表。
--   工作流引擎（com.zl.d64.workflow.WorkflowEngine）本身<b>零 Spring Bean、零库写入</b>
--   （DEC-01 甲），只有在调用方显式使用 WorkflowRunRepository 时才落行；
--   本代调用方＝boot 轮验证件与 WF 族测试，主链路（EquipmentChatService）未接入。
--
-- 安全边界自证四条（照 schema-two-ticket-approval.sql 风格）：
--   ① 本文件仅 CREATE TABLE IF NOT EXISTS 一条语句，无 DROP / TRUNCATE / ALTER / DELETE；
--   ② 不触碰任何历史表：two_auth_principal、two_ticket_draft、two_ticket_approval、
--      two_spare_part_stock、chat_*、knowledge_*、prompt_* 均不出现在本文件；
--   ③ 执行完库面差异＝只多一张空表（前后对账臂见 docs/evidence/D64/db/）；
--   ④ collation 显式 utf8mb4_0900_ai_ci（对齐 F12/D51 实测基准；建成 general_ci 会与
--      knowledge_document join 报 1267 类错——D51 已记教训）。
--
-- 凭据面（DEC-03 实质读法）：本表<b>零凭据列</b>——无 token、无口令、无口令摘要、
--   无 Authorization 头原文，身份只存 userId/tenantId 明文标识（与 approval 表同形制）。
--
-- 只追加载体（对齐 approval 的 I5 纪律）：无 updated_at；任何路径禁 UPDATE/DELETE。
--   夹具行清理走显式 SQL（tenant_id LIKE 'two-fixture-%'）并留痕，不在本文件内。
--
-- 唯一键分工：
--   uk_two_workflow_run_id —— 一次 run 一行（重复落账即 DuplicateKeyException，
--                             不做成幂等重放：轨迹重放等于伪造执行历史）；
--   无第二枚唯一键——node_path 允许同形（不同 run 走同一条路是正常态）。
-- ============================================================================

CREATE TABLE IF NOT EXISTS `two_workflow_run` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT,
  `run_id`        VARCHAR(64)  NOT NULL COMMENT 'WFR- + 32 hex；调用方生成，夹具行带 two-fixture- 前缀',
  `tenant_id`     VARCHAR(64)  NOT NULL COMMENT '服务端 AuthContext，禁自报',
  `user_id`       VARCHAR(64)  NOT NULL COMMENT '同上',
  `entry_node`    VARCHAR(32)  NOT NULL COMMENT '恒 AUTHZ（WorkflowDefinition.ENTRY）；显式存一列供反向核验',
  `terminal_node` VARCHAR(32)  NOT NULL COMMENT '恒 AUDIT；I2「审计必须收口」的库面证据',
  `node_path`     VARCHAR(256) NOT NULL COMMENT '节点序串，> 连接，与引擎 RunResult.path() 逐字等值',
  `node_count`    INT          NOT NULL COMMENT '步数；必须等于 node_path 的分段数（测试互检）',
  `verdict`       VARCHAR(32)  NOT NULL COMMENT 'WorkflowVerdict 枚举名（六值封闭）',
  `final_stage`   VARCHAR(48)  NOT NULL COMMENT 'WorkflowStage 枚举名（18 值封闭，映射三源枚举）',
  `failure_code`  VARCHAR(48)  NOT NULL COMMENT 'WorkflowFailureCode 枚举名；无失败写空串（对齐 approval.comment 空串合法纪律，禁写「无」/NA）',
  `audited`       TINYINT(1)   NOT NULL COMMENT '1=AUDIT 步已落账；引擎返回 true 才允许写 1',
  `trace_id`      VARCHAR(64)  NOT NULL COMMENT '与工具台账 21 列 trace_id 同轴，供图↔台账双轨互检',
  `started_at`    DATETIME(6)  NOT NULL COMMENT '首步时刻（调用方时钟，入参注入，可重放）',
  `finished_at`   DATETIME(6)  NOT NULL COMMENT '末步时刻；只追加，禁回填',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_workflow_run_id` (`run_id`),
  KEY `idx_two_workflow_run_tenant` (`tenant_id`, `finished_at`),
  KEY `idx_two_workflow_run_trace` (`trace_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
