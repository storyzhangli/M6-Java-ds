-- ============================================================================
-- D65 工作流状态机与合法转换：two_workflow_state（任务书 §2.3；DEC-01 甲；本代唯一新表）
--
-- 定位（必须先读，防误用）：本表是<b>当前位状态表</b>，不是链路轨迹台账。
--   台账＝ two_workflow_run（D64 建，只追加、无 version、无 updated_at）；
--   状态＝本表（可被 CAS 推进，承载「执行到哪、还能不能推进」）。
--   两表靠 run 轴关联但<b>无外键</b>（DEC-05 甲：跨表约束交给应用层，禁库级联）。
--
-- 授权边界（DEC-02 甲，锁死）：
--   ① 本文件仅 CREATE TABLE IF NOT EXISTS 一条语句，零 DROP / TRUNCATE / ALTER / DML；
--   ② 不引用任何历史表名：two_auth_principal、two_workflow_run、two_ticket_draft、
--      two_ticket_approval、two_spare_part_stock、two_vector_*、chat_*、knowledge_*、
--      prompt_* 均不出现在本文件（DEC-02 明令「不碰任何既有表」）；
--   ③ 执行完库面差异＝只多一张空表（前后对账臂见 docs/evidence/D65/db/）；
--   ④ 合成数据 tenant_id 一律以 two-fixture- 打头，当代清理，不在本文件内。
--
-- 凭据面（DEC-08 实质读法：判据钉死为「零凭据明文／零凭据摘要」）：
--   本表零凭据列——无 token、无口令、无口令摘要、无 Authorization 头原文；
--   身份只存 userId/tenantId 明文标识。文件完整性哈希不属本判据射程（不进任何列）。
--   R6：零 prompt 列——本表没有 prompt／question／answer 文本槽位，
--   唯一自由文本列 error_summary 入列前必须过敏感闸＋截断（≤512）。
--
-- collation 显式 utf8mb4_0900_ai_ci（对齐扫描件 §6 与 D64 实测基准；
--   建成 general_ci 会与 knowledge_document join 报 1267 类错——D51 已记教训）。
--
-- 唯一键分工：
--   uk_two_workflow_state_run —— 一个 run 一行「当前位」（并发重复推进靠 version 判负，
--                                不靠本键；本键防的是同一 run 被建两条线）；
--   last_event_key 只做二级索引、<b>不做唯一键</b>：幂等判定读的是「当前位的
--                                last_event_key 是否等于本次键」，唯一索引反而会挡住
--                                不同 run 之间的同形键（不同 run 同一步是同形事件，合法）。
-- ============================================================================

CREATE TABLE IF NOT EXISTS `two_workflow_state` (
  `id`             BIGINT       NOT NULL AUTO_INCREMENT,
  `run_id`         VARCHAR(64)  NOT NULL COMMENT 'WFS- + 32 hex；与 two_workflow_run.run_id 同轴不同表（台账＝历史，本表＝当前位）',
  `tenant_id`      VARCHAR(64)  NOT NULL COMMENT '服务端 AuthContext，禁自报；夹具行以 two-fixture- 打头',
  `user_id`        VARCHAR(64)  NOT NULL COMMENT '同上',
  `session_id`     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '会话关联，真名对齐 chat_session.session_id；无会话写空串（禁「无」/NA）',
  `draft_id`       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '工单草稿关联，形态 ^DR-[0-9a-f]{32}$ 或空串；禁名称相似的列替代（DEC-04 甲）',
  `state`          VARCHAR(32)  NOT NULL COMMENT 'WorkflowRunState 枚举名（8 值封闭，第三轴，与 verdict/stage 正交）',
  `current_node`   VARCHAR(32)  NOT NULL COMMENT 'WorkflowNode 枚举名（8 值封闭）；与 step_seq 双列互检',
  `step_seq`       INT          NOT NULL COMMENT '步序号，>=1 且严格递增；自环靠它区分「推进」与「重放」（DEC-09 甲）',
  `version`        INT          NOT NULL COMMENT '乐观锁，初值 0，每次 CAS +1；判定形制复用 claimForProcessing 先例（DEC-05 甲）',
  `last_event_key` VARCHAR(64)  NOT NULL COMMENT '幂等事件键 WS- + sha256 前 32；同键同载荷即 reused（DEC-06 甲）',
  `error_code`     VARCHAR(48)  NOT NULL DEFAULT '' COMMENT 'WorkflowFailureCode 枚举名；无失败写空串；进入 FAILED 必须非空（R5）',
  `error_summary`  VARCHAR(512) NOT NULL DEFAULT '' COMMENT '脱敏＋截断的错误摘要（DEC-07 甲，上限对齐 COMMENT_MAX_LENGTH 先例）；禁 Prompt 原文（R6）',
  `trace_id`       VARCHAR(64)  NOT NULL COMMENT '与工具台账 21 列 trace_id 同轴，供图↔台账↔状态三轨互检',
  `started_at`     DATETIME(6)  NOT NULL COMMENT '建行时刻（调用方时钟，入参注入，可重放）',
  `updated_at`     DATETIME(6)  NOT NULL COMMENT '末次推进时刻；本表允许改写——这是与只追加的 two_workflow_run 的关键区别（DEC-01 甲）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_workflow_state_run` (`run_id`),
  KEY `idx_two_workflow_state_tenant` (`tenant_id`, `state`),
  KEY `idx_two_workflow_state_session` (`session_id`),
  KEY `idx_two_workflow_state_event` (`last_event_key`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
