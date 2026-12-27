-- ============================================================================
-- D68 失败分支、重试与终止：two_workflow_recovery（任务书 §4 F7；DEC-07 甲 建表 ＋ DEC-08 甲 新表自带 chain_id）
--
-- 定位（必须先读，防误用）：本表是<b>链尝试台账</b>——一行＝一条链上的一次 run 及其恢复判定，
--   承载「这是第几次尝试、失败在哪枚节点、属哪个失败源族、判成哪种处置、理由是什么、
--   收口在状态轴哪一格、判定时链上还剩多少预算」。
--   与四张同族表的关系（五表分工，不是重复建设）：
--     two_workflow_run   （D64，只追加）＝节点轨迹链级台账，一行＝一次 run 的整条 path；
--     two_workflow_state （D65，可 CAS）＝当前位状态行，承载「执行到哪、还能不能推进」；
--     two_mainline_step  （D66，只追加）＝主链逐节点×阶段轴留痕（链<b>内部</b>的步序）；
--     two_route_decision （D67，只追加）＝主链<b>之前</b>那一层的分支判定留痕；
--     two_workflow_recovery（D68，本表，只追加）＝<b>跨 run</b>那一层的重驱判定留痕。
--   本表存在的唯一理由（任务书 §1.6 G2）：链级重驱每次都是<b>新 run_id</b>，
--   而上述四张表全部以 run_id 为轴，于是「这条链一共试了几次」在既有库面上<b>不可查</b>——
--   「达到重试上限后终止」没有可对账的承载体。本表以 chain_id 补上这条缺失的轴。
--   跨表零外键（沿用 D65 DEC-05 甲：跨表约束交给应用层，禁库级联）；
--   与三张 run 轴表的关联只经 run_id 同轴对齐（沿用 D66/D67 的互检思路，靠同轴列而非外键）。
--
-- 授权边界（DEC-07 甲 本轮授权，锁死）：
--   ① 本文件仅 CREATE TABLE IF NOT EXISTS 一条语句，零 DROP / TRUNCATE / ALTER / DML；
--   ② 不引用任何历史表名：two_auth_principal、two_workflow_run、two_workflow_state、
--      two_mainline_step、two_route_decision、two_ticket_draft、two_ticket_approval、
--      two_spare_part_stock、two_vector_*、chat_*、knowledge_*、prompt_* 均不出现在本文件的语句中；
--   ③ 不动 two_workflow_run（DEC-08 甲 否决了「给既有 run 表加 attempt 列」的方案，
--      理由是该表建表注释写明「不做成幂等重放：轨迹重放等于伪造执行历史」，加列即触其结构纪律）；
--   ④ 执行完库面差异＝只多一张空表（ai_db 实测 59 表 / two_ 前缀 10 枚 → 60 表 / 11 枚）；
--   ⑤ 合成数据 tenant_id 一律以 two-fixture- 打头，当代清理走测试侧显式 SQL 并留痕
--      （本表仓储端口不提供 delete*，见 ChainAttemptLedger 与 MybatisChainAttemptLedger 类注释）。
--
-- 敏感面（R6 ＋ D65「不存不必要的敏感 Prompt」的同族纪律）：
--   零凭据列（无 token／口令／口令摘要／Authorization 原文）；
--   <b>零 prompt 列、零输入原文列、零输入摘要列、零响应文本列</b>——
--   本表没有 message／question／prompt／answer／error_summary／path 任何文本槽位。
--   与 two_workflow_state 的 error_summary 列<b>刻意不同</b>：状态表是「当前位」，
--   一句人话摘要有助排障；恢复台账是「历史流水」，一旦落文本就成了按次增长的原文堆积，
--   且失败原因已由 failure_code＋reason_code 两枚封闭枚举完整机读表达，文本列纯属冗余风险。
--   输入侧唯一可落盘事实是 executed_nodes（长度整数，非内容）；
--   六个码列全是封闭枚举名，两个数值列是整数，无自由文本列。
--
-- collation 显式 utf8mb4_0900_ai_ci（对齐 D64/D65/D66/D67 实测基准；
--   建成 general_ci 会与既有表 join 报 1267 类错——D51 已记教训）。
--
-- 唯一键分工（一枚，只守一件事）：
--   uk_two_workflow_recovery_attempt —— (chain_id, attempt_no) 唯一：
--     <b>本代「重复事件」与「重试上限」两条判据的直接落点</b>。
--     一条链的同一尝试号只允许一行；越上限（默认允许 2 次 run＝1 次重驱）的第 3 行
--     在 Java 侧 MybatisChainAttemptLedger 即被拒（WF_LOOP_GUARD_TRIP），
--     <b>不</b>依赖库面 CHECK——本仓同族表实测均为 VARCHAR／INT 无 CHECK，约束一律落应用层。
--     重放同 chain+attempt 且十一列（剔除 decided_at）全等 → 仓储返 0（幂等，不落第二行）；
--     任一列不等 → 抛 WF_ATTEMPT_REJECT_REROLL（同一次尝试不可能给出两种判定）。
--     这与 D67 trace 唯一键的处置同族（纯函数重算，同输入同结论的重复可预期），
--     而与 D66 步序键「冲突即库面事故、不做 upsert 掩盖」刻意不同。
--   不设 last_event_key／version／updated_at：本表只追加、不推进，推进议题属 D65 状态表射程。
-- ============================================================================

CREATE TABLE IF NOT EXISTS `two_workflow_recovery` (
  `id`                 BIGINT       NOT NULL AUTO_INCREMENT,
  `chain_id`           VARCHAR(64)  NOT NULL COMMENT '链标识，形如 WFC-＋32 位十六进制（LoopGuard.CHAIN_ID_PREFIX 单源）；一次用户请求的多次 run 共享一枚',
  `run_id`             VARCHAR(64)  NOT NULL COMMENT '本次 run 标识，与 two_workflow_run／two_workflow_state／two_mainline_step 的 run_id 同轴（WFS-＋32 位十六进制）',
  `tenant_id`          VARCHAR(64)  NOT NULL COMMENT '服务端投影，禁自报；身份缺失写 UNATTRIBUTED 哨兵（与主链落账同值）；夹具行以 two-fixture- 打头',
  `attempt_no`         INT          NOT NULL COMMENT '链内尝试序号，从 1 起严格递增；与本表唯一键共同承载「第几次尝试」这条既有四表都缺失的轴',
  `source_code`        VARCHAR(32)  NOT NULL DEFAULT '' COMMENT 'FailureSource 枚举名（4 值封闭，18 枚失败码的两两不相交全覆盖分区）；无失败写空串，禁「无」/NA',
  `failure_code`       VARCHAR(48)  NOT NULL DEFAULT '' COMMENT 'WorkflowFailureCode 枚举名（18 值，本代零扩枚）；无失败写空串（与 two_mainline_step.failure_code 同口径）',
  `failed_node`        VARCHAR(32)  NOT NULL DEFAULT '' COMMENT 'WorkflowNode 枚举名（8 值封闭）；无失败写空串；本列与 failure_code 必须同空同非空（应用层闸）',
  `disposition_code`   VARCHAR(32)  NOT NULL COMMENT 'RecoveryDisposition 枚举名（4 值封闭：RETRY_REDRIVE／CLOSE_WITH_ANSWER／DEFER_TO_HUMAN／TERMINATE）',
  `reason_code`        VARCHAR(48)  NOT NULL COMMENT 'RecoveryReason 枚举名（10 值封闭）；本列是「为什么停」的唯一机读答案，取代自由文本摘要列',
  `closing_state`      VARCHAR(32)  NOT NULL COMMENT 'WorkflowRunState 枚举名（8 值封闭，零扩枚）；本 run 在状态轴的落点（重驱轮＝running，收口轮＝四枚终态之一）',
  `executed_nodes`     INT          NOT NULL DEFAULT 0 COMMENT '本次 run 实际执行节点数（长度整数，不落 path 串；与 two_workflow_run.node_count 可互检）',
  `budget_remained_ms` BIGINT       NOT NULL DEFAULT 0 COMMENT '判定时刻的链剩余墙钟预算（毫秒，非负；负数意味着时钟回拨，由应用层拒写）',
  `decided_at`         DATETIME(6)  NOT NULL COMMENT '判定时刻（调用方时钟注入，禁组件内取系统时钟）；本表只追加，建行后不得改写',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_workflow_recovery_attempt` (`chain_id`, `attempt_no`),
  KEY `idx_two_workflow_recovery_run` (`run_id`),
  KEY `idx_two_workflow_recovery_tenant` (`tenant_id`, `disposition_code`),
  KEY `idx_two_workflow_recovery_stop` (`reason_code`, `decided_at`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
