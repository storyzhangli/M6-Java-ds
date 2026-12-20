-- ============================================================================
-- D67 路由与业务分支：two_route_decision（任务书 §2.2 原推荐「零 DDL」，DEC-08 乙 改为新建分支决策台账表）
--
-- 定位（必须先读，防误用）：本表是<b>路由决策台账</b>——一行＝一次「一句话→哪枚分支」的判定留痕，
--   承载「判到哪枚分支、置信第几档、给哪个裁决、失败码是什么、主名分与领先幅度多少」。
--   与三张同轴表的关系（四表分工，不是重复建设）：
--     two_workflow_run   （D64，只追加）＝节点轨迹链级台账，一行＝一次 run 的整条 path；
--     two_workflow_state （D65，可 CAS）＝当前位状态行，承载「执行到哪、还能不能推进」；
--     two_mainline_step  （D66，只追加）＝主链逐节点×阶段轴留痕（链<b>内部</b>的步序）；
--     two_route_decision （D67，本表，只追加）＝主链<b>之前</b>那一层的分支判定留痕。
--   本表<b>没有 run_id 列</b>：路由发生在建链之前，一次判定可能根本不建链（澄清轨、拒绝轨）；
--   与主链的关联只经 trace_id 同轴对齐（沿用 D66 的「四轨互检」思路，靠同轴列而非外键）。
--   跨表零外键（沿用 D65 DEC-05 甲：跨表约束交给应用层，禁库级联）。
--
-- 授权边界（DEC-08 乙，锁死）：
--   ① 本文件仅 CREATE TABLE IF NOT EXISTS 一条语句，零 DROP / TRUNCATE / ALTER / DML；
--   ② 不引用任何历史表名：two_auth_principal、two_workflow_run、two_workflow_state、
--      two_mainline_step、two_ticket_draft、two_ticket_approval、two_spare_part_stock、
--      two_vector_*、chat_*、knowledge_*、prompt_* 均不出现在本文件的语句中；
--   ③ 执行完库面差异＝只多一张空表（前后对账臂见 docs/evidence/D67/db/）；
--   ④ 合成数据 tenant_id 一律以 two-fixture- 打头，当代清理（清理走测试侧显式 SQL 并留痕，
--      本表仓储端口不提供 delete*，见 RouteDecisionRepository 类注释）。
--
-- 敏感面（DEC-08 乙 ＋ R6 的库面落点，比 D66 更严）：
--   零凭据列（无 token／口令／口令摘要／Authorization 原文）；
--   <b>零 prompt 列、零输入原文列、零输入摘要列</b>——本表没有 message／question／text／
--   anchors_hit／digest 任何文本槽位，甚至连"命中了哪些锚点词"都不落库（锚点集在
--   RouteSignals 内存快照里，进证据件但不进行侧账：一旦入列，台账就成了用户话语的间接副本）。
--   输入侧唯一可落盘事实是 input_chars（长度整数，非内容）；
--   分值与领先幅度是整数，分支／档位／裁决／失败码是封闭枚举名，无自由文本列。
--
-- collation 显式 utf8mb4_0900_ai_ci（对齐扫描件 §6 与 D64/D65/D66 实测基准；
--   建成 general_ci 会与既有表 join 报 1267 类错——D51 已记教训）。
--
-- 唯一键分工（两枚，各自守一件事）：
--   uk_two_route_decision_id —— (decision_id) 唯一：行标识，供第 10 枚工具按 id 精确回读。
--   uk_two_route_decision_trace —— (trace_id) 唯一：<b>本代「重复事件」判据的直接落点</b>。
--     一次请求（同 trace）只允许一条分支判定；重放同 trace 应命中本键冲突，
--     仓储按「同 trace 同结论则视为幂等、不同结论则拒绝改写」处置——
--     这与 D66 步序键「冲突即库面事故、不做 upsert 掩盖」<b>刻意不同</b>：
--     路由判定是纯函数的重算，同输入同结论的重复是可预期的；步序重复则意味着引擎不变量被绕过。
--   不设 last_event_key／version：本表只追加、不推进，幂等议题属 D65 状态表射程。
-- ============================================================================

CREATE TABLE IF NOT EXISTS `two_route_decision` (
  `id`               BIGINT       NOT NULL AUTO_INCREMENT,
  `decision_id`      VARCHAR(64)  NOT NULL COMMENT '行标识，形如 RTD-＋32 位十六进制（与 MainlineRequest.newRunId 同族形制，禁业务语义编码）',
  `trace_id`         VARCHAR(64)  NOT NULL COMMENT '与工具台账 21 列 trace_id／two_mainline_step.trace_id 同轴；本表唯一键，一次请求一条判定',
  `tenant_id`        VARCHAR(64)  NOT NULL COMMENT '服务端 AuthContext，禁自报；夹具行以 two-fixture- 打头',
  `session_id`       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '会话关联，真名对齐 chat_session.session_id；无会话写空串（禁「无」/NA）',
  `branch_code`      VARCHAR(32)  NOT NULL COMMENT 'RouteBranch 枚举名（5 值封闭：四枚业务分支＋CLARIFY 兜底）',
  `confidence_code`  VARCHAR(16)  NOT NULL COMMENT 'RouteConfidence 枚举名（3 值封闭：HIGH／MEDIUM／LOW，整数档位非浮点分）',
  `verdict_code`     VARCHAR(32)  NOT NULL COMMENT 'WorkflowVerdict 枚举名（6 值封闭，在册零扩枚）',
  `failure_code`     VARCHAR(48)  NOT NULL DEFAULT '' COMMENT 'WorkflowFailureCode 枚举名（18 值，本代零扩枚）；无失败写空串，禁「无」/NA',
  `top_score`        INT          NOT NULL DEFAULT 0 COMMENT '主名分支累计分（整数，锚点权重×命中枚数＋事实轴加权，禁浮点）',
  `margin`           INT          NOT NULL DEFAULT 0 COMMENT '主名对次名领先枚数；档位判据的两个输入之一，与 confidence_code 可互算自证',
  `anchor_count`     INT          NOT NULL DEFAULT 0 COMMENT '命中的意图动词锚枚数（去重后计数，不落锚词本身）',
  `input_chars`      INT          NOT NULL DEFAULT 0 COMMENT '本轮文本字符数（长度事实，零原文；R6 落地面）',
  `decided_at`       DATETIME(6)  NOT NULL COMMENT '判定时刻（调用方时钟注入，禁组件内取系统时钟）；本表只追加，建行后不得改写',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_two_route_decision_id` (`decision_id`),
  UNIQUE KEY `uk_two_route_decision_trace` (`trace_id`),
  KEY `idx_two_route_decision_tenant` (`tenant_id`, `branch_code`),
  KEY `idx_two_route_decision_session` (`session_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
