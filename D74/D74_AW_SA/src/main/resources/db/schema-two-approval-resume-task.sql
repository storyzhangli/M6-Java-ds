-- ============================================================================
-- D69 R2（P1-02）：two_approval_resume_task —— 审批成功后的「恢复任务」持久化载体
--
-- 定位（必须先读，防误用）：本表是<b>可查询、可重试、可审计的恢复任务表</b>（transactional
--   outbox 形制），一行＝「某次生效审批所承诺的一次工作流恢复」及其执行状态。
--   它与在册四张链路表的关系（不是重复建设，各答一问）：
--     two_workflow_state （D65，可 CAS）＝当前位：执行到哪、还能不能推进；
--     two_workflow_recovery（D68，只追加）＝链尝试判定台账：这条链第 N 次跑成了什么判定，
--       <b>无 status／无重试列／建行后不得改写</b>，故<b>不能</b>充当待办任务（R2 扫描实测）；
--     two_ticket_approval（D69 R1，只追加）＝审批裁决权威：谁在何时裁了什么、理由原文；
--     本表（D69 R2）＝裁决之后「承诺要恢复」这件事本身的落账：还欠不欠、试了几次、
--       下次何时可试、失败收口在哪、要不要转人工。
--   本表存在的唯一理由（R2 任务书 P1-02 风险原文）：R1 的编排把「审批写入」与「恢复执行」
--   放在同一段顺序代码里，审批提交后若恢复写失败或进程退出，库面留下
--   「APPROVED 但没有任何地方记着还要恢复」的中间态——既不可查也不可重试。
--
-- 一致性边界（P1-02 第 5 条，与 §三 设计一致）：
--   本表建行与审批行写入处于<b>同一本地事务</b>（外层 ApprovalResumeOutbox#commit 开事务，
--   在册 TicketApprovalWriter#persist 的 {@code @Transactional} 以 REQUIRED 并入）；
--   审批与工单同库（ai_db，实测单数据源），故<b>不</b>引入消息中间件、<b>不</b>假设跨库最终一致。
--   JSONL 台账（TicketApprovalWriter 内 ledger.write）是文件侧载体，<b>不参与</b>数据库回滚，
--   该边界在 R2 风险清单如实登记，不在本表伪造「原子」承诺。
--
-- 并发控制（P1-01 第 9 条／P1-02 第 11 条）：
--   uk_two_approval_resume_task_key 保证「一次审批最多一条恢复任务」；
--   消费侧靠 version 列 CAS（status＋version 双谓词）认领，claim 判负即让位，
--   <b>不引入 FOR UPDATE</b>（沿用 D65 DEC-05 乙 与 MybatisWorkflowStateRepository 的同一口径）。
--
-- 授权边界（用户 2026-12-22 裁决「甲 新建 two_approval_resume_task」，锁死）：
--   ① 本文件仅 CREATE TABLE IF NOT EXISTS 一条语句，零 DROP／TRUNCATE／ALTER／DML；
--   ② 不引用任何历史表名，不对既有表做任何变更（含 two_workflow_recovery）；
--   ③ 零外键（跨表约束交应用层，沿用 D65 DEC-05 甲）；
--   ④ 执行完库面差异＝只多一张空表（two_ 前缀 11 枚 → 12 枚）；
--   ⑤ 合成数据 tenant_id 一律 two-fixture- 打头；本表仓储端口<b>不提供 delete*／updateAll</b>，
--      夹具清理走测试侧显式 SQL 并留痕（同 D68 纪律）。
--
-- 敏感面（沿用 D68 R6 ＋ D65「不存不必要的敏感 Prompt」）：
--   零凭据列（无 token／口令／Authorization 原文）；零 Prompt 列、零输入原文列、零响应文本列。
--   唯一的自由文本槽是 last_error_summary（≤512，与 WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH
--   同值），写入前必须过 {@code sanitizeSummary}（该函数内部先调 requireNoSensitive，
--   带凭据／Prompt 字面者直接拒），失败原因的权威机读位是 last_error_code 封闭码。
--
-- collation 显式 utf8mb4_0900_ai_ci（对齐 D64..D69 R1 实测基准，建成 general_ci 会与
--   既有表 join 报 1267 类错——D51 已记教训）。
-- ============================================================================

CREATE TABLE IF NOT EXISTS `two_approval_resume_task` (
  `id`                 BIGINT       NOT NULL AUTO_INCREMENT,
  `task_key`           VARCHAR(64)  NOT NULL COMMENT '恢复任务幂等标识，形如 ART-＋32 位十六进制，由 (tenant_id, draft_id, approval_id) 确定性现算；同一次审批重复落任务必撞本列唯一键',
  `tenant_id`          VARCHAR(64)  NOT NULL COMMENT '服务端可信租户投影，禁自报；夹具行以 two-fixture- 打头',
  `approval_id`        VARCHAR(64)  NOT NULL COMMENT '所承诺恢复的审批标识（AP-…），与 two_ticket_approval.approval_id 同轴（零外键，应用层对齐）',
  `draft_id`           VARCHAR(64)  NOT NULL COMMENT '工单草稿标识（DR-＋32hex），与 two_workflow_state.draft_id 同形制',
  `paused_run_id`      VARCHAR(64)  NOT NULL COMMENT '挂起 run 标识（WFS-＋32hex）：本次等待发生在哪条执行上，<b>只读引用，本表不推进它</b>',
  `resume_run_id`      VARCHAR(64)  NOT NULL COMMENT '关联状态行标识（WFS-＋32hex，ApprovalSuspensionService#associationRunIdOf 现算）：恢复实际体现在这条新行上',
  `session_id`         VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '会话关联轴（空串＝无会话），供恢复时还原主链会话上下文',
  `status`             VARCHAR(16)  NOT NULL COMMENT 'ResumeTaskStatus 枚举名（5 值封闭：PENDING／PROCESSING／SUCCEEDED／FAILED／TERMINAL）；本列是「还欠不欠恢复」的唯一机读答案',
  `attempt_no`         INT          NOT NULL DEFAULT 0 COMMENT '已尝试执行次数，从 0 起每次认领＋1；与 max_attempts 共同承载「超限转人工」判据',
  `max_attempts`       INT          NOT NULL DEFAULT 3 COMMENT '允许尝试上限（建行时快照，禁运行期改写策略常量）；越上限即收口 TERMINAL',
  `version`            INT          NOT NULL DEFAULT 0 COMMENT 'CAS 版本轴，与 status 共同构成认领谓词（沿用 two_workflow_state.version 口径）',
  `next_attempt_at`    DATETIME(6)  NULL COMMENT '下次可尝试时刻（退避阶梯现算）；NULL＝未排队／已收口；扫描器以 (status, next_attempt_at) 取due 集',
  `claimed_at`         DATETIME(6)  NULL COMMENT '本次认领时刻；进程中断留下的 PROCESSING 行由 reclaimStale 按租约判定回置 FAILED，从而可被重新认领',
  `finished_at`        DATETIME(6)  NULL COMMENT '收口时刻（SUCCEEDED／TERMINAL 必填，FAILED 为空——仍可重试）',
  `last_error_code`    VARCHAR(48)  NOT NULL DEFAULT '' COMMENT '最近一次失败封闭码（AP_FLOW_*／WF_*）；成功写空串，禁 NA／无',
  `last_error_summary` VARCHAR(512) NOT NULL DEFAULT '' COMMENT '最近一次失败安全摘要（≤512，必过 sanitizeSummary；禁凭据与 Prompt 字面，禁整段堆栈）',
  `trace_id`           VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '观测轴，与 two_workflow_state.trace_id 可对齐；不落请求体',
  `created_at`         DATETIME(6)  NOT NULL COMMENT '建行时刻（调用方时钟注入，禁组件内自取系统时间）',
  `updated_at`         DATETIME(6)  NOT NULL COMMENT '最后改写时刻（本表允许状态推进，故与 D68 只追加表刻意不同）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_approval_resume_task_key` (`task_key`),
  KEY `idx_two_approval_resume_due` (`status`, `next_attempt_at`),
  KEY `idx_two_approval_resume_draft` (`tenant_id`, `draft_id`),
  KEY `idx_two_approval_resume_paused` (`paused_run_id`, `attempt_no`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
