-- ============================================================================
-- D66 确定性主流程实现：two_mainline_step（任务书 §2.4 原为「零 DDL」，DEC-06 乙 改为新建步骤台账表）
--
-- 定位（必须先读，防误用）：本表是<b>主链步序台账</b>——一行＝主链执行过的一个治理节点，
--   承载「第几步、在哪个节点、落在哪个阶段、给出哪个结论、失败码是什么、耗时多少」。
--   与两张同轴表的关系（三表分工，不是重复建设）：
--     two_workflow_run   （D64，只追加）＝节点轨迹<b>链级</b>台账，一行＝一次 run 的整条 path；
--     two_workflow_state （D65，可 CAS）＝<b>当前位</b>状态行，承载「执行到哪、还能不能推进」；
--     two_mainline_step  （D66，本表，只追加）＝<b>阶段轴×逐节点</b>留痕，
--                          是「固定输入→固定步序」这条本代验收语句的库面证据。
--   三表靠 run_id 关联但<b>零外键</b>（沿用 D65 DEC-05 甲：跨表约束交给应用层，禁库级联）。
--
-- 授权边界（DEC-06 乙，锁死）：
--   ① 本文件仅 CREATE TABLE IF NOT EXISTS 一条语句，零 DROP / TRUNCATE / ALTER / DML；
--   ② 不引用任何历史表名：two_auth_principal、two_workflow_run、two_workflow_state、
--      two_ticket_draft、two_ticket_approval、two_spare_part_stock、two_vector_*、
--      chat_*、knowledge_*、prompt_* 均不出现在本文件的语句中；
--   ③ 执行完库面差异＝只多一张空表（前后对账臂见 docs/evidence/D66/db/）；
--   ④ 合成数据 tenant_id 一律以 two-fixture- 打头，当代清理（清理走测试侧显式 SQL 并留痕，
--      本表仓储端口不提供 delete*，见 MainlineStepRepository 类注释）。
--
-- 敏感面（DEC-08 甲 实质读法＋R6）：
--   零凭据列（无 token／口令／口令摘要／Authorization 原文）；
--   零 prompt 列——本表<b>没有</b> message／question／answer／context 文本槽位，
--   输入侧唯一可落盘事实是 input_chars（长度整数，非内容）。
--   文本列全部是封闭枚举名或标识符，无自由文本列，因此不存在"入列前须过敏感闸"的例外面。
--
-- collation 显式 utf8mb4_0900_ai_ci（对齐扫描件 §6 与 D64/D65 实测基准；
--   建成 general_ci 会与既有表 join 报 1267 类错——D51 已记教训）。
--
-- 唯一键分工：
--   uk_two_mainline_step_run_seq —— (run_id, step_seq) 唯一：同一 run 的同一步序不得落两行。
--     本键是本代「重跑同一步会不会多一行」的直接判据：主链在内存推进时步序由
--     WorkflowEngine 的 Step.index() 给出，天然唯一；若因异常路径重放同一节点，
--     WorkflowEngine 会以 WF_INVARIANT_NODE_REENTRY 直接抛出，写不到本表——
--     因此本键命中冲突等于「引擎不变量被绕过」，属库面事故，不做 upsert 掩盖。
--   不设 last_event_key／version：本表只追加、不推进，幂等议题属 D65 状态表射程。
-- ============================================================================

CREATE TABLE IF NOT EXISTS `two_mainline_step` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT,
  `run_id`        VARCHAR(64)  NOT NULL COMMENT '与 two_workflow_run.run_id／two_workflow_state.run_id 同轴（DEC-14 乙 联动键）',
  `tenant_id`     VARCHAR(64)  NOT NULL COMMENT '服务端 AuthContext，禁自报；夹具行以 two-fixture- 打头',
  `session_id`    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '会话关联，真名对齐 chat_session.session_id；无会话写空串（禁「无」/NA）',
  `trace_id`      VARCHAR(64)  NOT NULL COMMENT '与工具台账 21 列 trace_id 同轴，供图↔台账↔状态↔步骤四轨互检',
  `step_seq`      INT          NOT NULL COMMENT '步序号，>=1 且严格递增，值取 WorkflowEngine Step.index()+1（单源，禁主链自计数）',
  `node_code`     VARCHAR(32)  NOT NULL COMMENT 'WorkflowNode 枚举名（8 值封闭，拓扑轴）',
  `phase_code`    VARCHAR(32)  NOT NULL COMMENT 'MainlinePhase 枚举名（5 值封闭，本代第四轴；由节点折叠单源派生）',
  `stage_code`    VARCHAR(32)  NOT NULL COMMENT 'WorkflowStage 枚举名（18 值封闭，对外结论轴）',
  `verdict_code`  VARCHAR(32)  NOT NULL COMMENT 'WorkflowVerdict 枚举名（6 值封闭，裁决轴）',
  `failure_code`  VARCHAR(48)  NOT NULL DEFAULT '' COMMENT 'WorkflowFailureCode 枚举名（D66 起 18 值）；无失败写空串，禁「无」/NA（沿用 WorkflowRunRecorder.NO_FAILURE 口径）',
  `input_chars`   INT          NOT NULL DEFAULT 0 COMMENT '本步消费的过境文本字符数（长度事实，零原文；R6 落地面）',
  `started_at`    DATETIME(6)  NOT NULL COMMENT '本步开始时刻（MainlineClock 注入，禁组件内取系统时钟）',
  `finished_at`   DATETIME(6)  NOT NULL COMMENT '本步结束时刻；本表只追加，建行后不得改写（与可推进的 two_workflow_state 的关键区别）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_mainline_step_run_seq` (`run_id`, `step_seq`),
  KEY `idx_two_mainline_step_tenant` (`tenant_id`, `phase_code`),
  KEY `idx_two_mainline_step_session` (`session_id`),
  KEY `idx_two_mainline_step_trace` (`trace_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
