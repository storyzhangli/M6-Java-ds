# D64 交付物②｜八节点契约表（输入／输出／失败态／可重复条件）

生成时刻=2026-12-17 16:54:01　来源=`WorkflowContracts.all()` 现算（权威位点为源码实读锚点，非设计意图）

**口径**：每节点的"权威位点"是**唯一判定出处**（BR-5 判定权威单点）；"合法阶段／失败码"是对应枚举的**真子集**，越集即引擎抛 `WF_INVARIANT_STAGE_OFF_CONTRACT`／`WF_INVARIANT_CODE_OFF_CONTRACT`。

节点数 = **8**（与 `WorkflowNode` 全枚同集，WF-2 族 S84 已钉）。

## 1｜AUTHZ — 鉴权（服务端可信身份与角色闸）

| 要素 | 值 |
|---|---|
| 权威位点 | `AccessGuard#require` |
| 输入类型 | `String` |
| 输入字段 | `authorizationBearer` |
| 输出类型 | `AuthContext` |
| 合法阶段（3／18） | `TOOL_OK`, `DENIED`, `ARGS_INVALID` |
| 允许失败码（3／16） | `TOOL_DENIED_ROLE`, `TOOL_DENIED_CONTEXT`, `TOOL_DENIED_SCOPE` |
| 可重放 | **是** |
| 幂等键字段 | — |
| 可重试的失败类型 | — |
| 可重复执行条件（机制串） | 纯读：Bearer → SHA-256 点查 two_auth_principal（PrincipalRepository.SELECT_BY_HASH），同凭据重放必得同一身份三轴集，零写侧。MCP 面同一判定走传输上下文键（McpBearerContext，端点与 CTX_KEY 均单源），禁在工具入参里自证身份。 |

## 2｜CLASSIFY — 问题分类（事实抽取＋澄清判定＋工单分类候选）

| 要素 | 值 |
|---|---|
| 权威位点 | `EquipmentCandidateExtractor#extract` |
| 输入类型 | `List`, `String` |
| 输入字段 | `userMessages`, `latestMessage` |
| 输出类型 | `EquipmentTicketCandidate` |
| 合法阶段（4／18） | `TOOL_OK`, `CLARIFY_REQUIRED`, `TOOL_EMPTY`, `ARGS_INVALID` |
| 允许失败码（1／16） | `TOOL_ARGS_INVALID` |
| 可重放 | **是** |
| 幂等键字段 | — |
| 可重试的失败类型 | — |
| 可重复执行条件（机制串） | 确定性规则集，零模型调用：extract(List<String>)→EquipmentFacts（EquipmentInformationExtractor:71），assess(facts)→Assessment（EquipmentClarificationPolicy:26），extract(facts, assessment, size)→EquipmentTicketCandidate（EquipmentCandidateExtractor:26）。同输入必得同输出、无外部状态，故重放安全且无需幂等键。scene 白名单闸在 requireEquipmentScene:253（仅两个在册 scene），越界即 ARGS_INVALID。 |

## 3｜CONTEXT_LOAD — 上下文装载（模板解析＋会话绑定＋轮次落库）

| 要素 | 值 |
|---|---|
| 权威位点 | `RoleConversationService#prepare` |
| 输入类型 | `ChatRequest`, `String` |
| 输入字段 | `enrichedRequest`, `owner` |
| 输出类型 | `PreparedConversation` |
| 合法阶段（3／18） | `TOOL_ERROR`, `TOOL_OK`, `ARGS_INVALID` |
| 允许失败码（2／16） | `TOOL_UPSTREAM_ERROR`, `TOOL_ARGS_INVALID` |
| 可重放 | **否** |
| 幂等键字段 | — |
| 可重试的失败类型 | — |
| 可重复执行条件（机制串） | 写侧节点：prepare 同时完成会话绑定与 PENDING 用户消息落库（方法注释 L56 原话，实现 L66 startTurn）。本代不引入幂等键（键位属下一议题），故 replaySafe=false 如实登记——重入本节点会多落一条 PENDING 消息，唯一的合法重跑方式是新建一次 run，禁就地重试。另：requireOwnedSession:283 对「会话不存在」与「非本人归属」抛同一串（会话不存在或无权访问），本代不假装能区分，故该失败并入选 ARGS_INVALID 而非 DENIED，此合并口径须在交付物② §5 显式外显。 |

## 4｜RETRIEVE — 证据检索（召回＋充分性评估门禁）

| 要素 | 值 |
|---|---|
| 权威位点 | `EvidenceAssessmentService#assess` |
| 输入类型 | `List`, `EquipmentFacts` |
| 输入字段 | `retrieved`, `facts` |
| 输出类型 | `EvidenceAssessment` |
| 合法阶段（7／18） | `TOOL_OK`, `TOOL_ERROR`, `EVIDENCE_CONFLICT`, `RETRIEVAL_FAILED`, `NO_HIT`, `TIMEOUT`, `NO_USABLE_CONTEXT` |
| 允许失败码（7／16） | `INSUFFICIENT_EVIDENCE`, `NO_EVIDENCE`, `EVIDENCE_CONFLICT`, `TOOL_TIMEOUT`, `TOOL_UPSTREAM_ERROR`, `TOOL_DENIED_SCOPE`, `TOOL_DATA_UNAVAILABLE` |
| 可重放 | **是** |
| 幂等键字段 | — |
| 可重试的失败类型 | `TIMEOUT`, `RATE_LIMITED`, `UPSTREAM_ERROR` |
| 可重复执行条件（机制串） | 召回在 RagRetrievalService#retrieve:34（向量/关键词读），评估门禁在 assess:61，两段皆只读，重放不改库面；可重跑条件＝链预算有余量（ToolInvokeService#chainBudget:912 单点判定）。NO_HIT／NO_USABLE_CONTEXT／EVIDENCE_CONFLICT 三态互斥且均为受控返回：禁把零命中改写成检索失败，也禁把互斥证据择一洗白（任务书 §13 死路 6）。 |

## 5｜RISK_GATE — 风险判断（风险档×副作用×预算×越权四闸合取）

| 要素 | 值 |
|---|---|
| 权威位点 | `ToolCatalog#get` |
| 输入类型 | `ToolInvocationRequest` |
| 输入字段 | `toolName`, `arguments`, `context` |
| 输出类型 | `ToolDefinitionSpec` |
| 合法阶段（5／18） | `TOOL_OK`, `DENIED`, `UNSUPPORTED`, `ARGS_INVALID`, `TIMEOUT` |
| 允许失败码（5／16） | `TOOL_ARGS_INVALID`, `TOOL_DENIED_CONTEXT`, `TOOL_SIDE_EFFECT_FORBIDDEN`, `TOOL_DENIED_ROLE`, `TOOL_DENIED_SCOPE` |
| 可重放 | **是** |
| 幂等键字段 | — |
| 可重试的失败类型 | — |
| 可重复执行条件（机制串） | 纯判定，零写、零模型：风险档与副作用成对（ToolCatalog:105 R3 拒载／:111 R4↔DB_WRITE 成对）、字段白名单与 schema 双向等集（:254/:260/:264）、审批动词拒载（:57-58/:271）全部读已在册契约，本节点不新增任何判据。UNSUPPORTED＝契约未登记该工具名，此时禁降级放行（fail-closed）。本枚按 DEC-09 乙 以只读工具 assess_request_risk 暴露到 MCP 面，转调本判定、不复制判定逻辑（零第二套逻辑，由 V5-G8 与 McpSurfaceNoSecondLogicTest 共同守）。 |

## 6｜EMIT — 回答或工单草稿（生成＋生成后校验／受控写草稿）

| 要素 | 值 |
|---|---|
| 权威位点 | `GenerationService#generate` |
| 输入类型 | `AssembledContext`, `String` |
| 输入字段 | `context`, `query` |
| 输出类型 | `RagResponse` |
| 合法阶段（6／18） | `GENERATION_FAILED`, `NO_USABLE_CONTEXT`, `TIMEOUT`, `TOOL_ERROR`, `ANSWERED`, `PENDING_APPROVAL` |
| 允许失败码（4／16） | `GENERATION_VALIDATION_FAILED`, `TOOL_DATA_UNAVAILABLE`, `TOOL_TIMEOUT`, `TOOL_UPSTREAM_ERROR` |
| 可重放 | **是** |
| 幂等键字段 | `draftId` |
| 可重试的失败类型 | `UPSTREAM_ERROR`, `TIMEOUT` |
| 可重复执行条件（机制串） | 两轨分治。回答轨：GenerationService#generate:50 含一次受控模型调用，不保证逐字重放，故其重跑等价性只断言终态轴一致（状态＋决策＋引用存在性），不断言内容字节等。写轨：create_ticket_draft 以 draftId＝"DR-"＋sha256(稳定字段) 前 32 位为天然幂等键（TicketDraftIdempotencyPolicy 在册），同键同载荷命中现值、同键异载荷冲突；且工具面结构上只能产出 PENDING_APPROVAL——APPROVED／REJECTED 仅审核 API 可写。 |

## 7｜APPROVAL — 审批（人工裁决＋幂等重放＋审计链）

| 要素 | 值 |
|---|---|
| 权威位点 | `TicketApprovalService#approve` |
| 输入类型 | `String` |
| 输入字段 | `tenantId`, `approverUserId`, `draftId`, `decision`, `comment`, `idempotencyKey` |
| 输出类型 | `TicketApprovalResult` |
| 合法阶段（6／18） | `APPROVED`, `EXPIRED`, `DENIED`, `PENDING_APPROVAL`, `ARGS_INVALID`, `REJECTED` |
| 允许失败码（5／16） | `APPROVAL_ARGS_INVALID`, `APPROVAL_IDEMPOTENCY_CONFLICT`, `TOOL_DENIED_ROLE`, `APPROVAL_TICKET_EXPIRED`, `APPROVAL_AUDIT_UNAVAILABLE` |
| 可重放 | **是** |
| 幂等键字段 | `tenantId`, `draftId`, `idempotencyKey` |
| 可重试的失败类型 | `DUPLICATE` |
| 可重复执行条件（机制串） | 人工节点：工作流只能等待与回显，不得自动批准（DEC-01 甲）。重放口径取已在册策略——同键同载荷＝重放现值（APPROVAL_IDEMPOTENT_REPLAY），同键异载荷＝409 冲突，终态后再写＝APPROVAL_ALREADY_DECIDED；EXPIRED 只允许以视图态出现，写路径落 EXPIRED 即缺陷（须同时外显 storedStatus 与 viewStatus）。本节点对模型与 MCP 面结构不可达：审批动词命中 ToolCatalog#APPROVAL_VERB_TOKENS:57-58 即拒载。 |

## 8｜AUDIT — 审计落账（链路终态与节点轨迹入账）

| 要素 | 值 |
|---|---|
| 权威位点 | `ToolCallLedger#write` |
| 输入类型 | `ToolCallLedgerEntry` |
| 输入字段 | `entry` |
| 输出类型 | `boolean` |
| 合法阶段（2／18） | `TOOL_ERROR`, `TOOL_OK` |
| 允许失败码（1／16） | `APPROVAL_AUDIT_UNAVAILABLE` |
| 可重放 | **否** |
| 幂等键字段 | — |
| 可重试的失败类型 | — |
| 可重复执行条件（机制串） | 追加式台账（ToolCallLedger#write:29，synchronized boolean）：重入即多一行，故 replaySafe=false 且无幂等键。链路级不变量由 WorkflowEngine 强制——每条 run 恰好执行本节点一次且必须是最后一步。写失败一律上报 APPROVAL_AUDIT_UNAVAILABLE 并使整链失败（fail-closed），禁静默放过；本代 two_workflow_run 表只是该台账的观测副本，不是判定权威。 |

## 汇总：写侧与不可重放节点

| 节点 | 含写侧 | replaySafe | 幂等键 | 本代处置 |
|---|---|---|---|---|
| AUTHZ | 否 | true | 无 | 读面，重放等价 |
| CLASSIFY | 否 | true | 无 | 读面，重放等价 |
| CONTEXT_LOAD | 是 | **false** | 无 | 如实登记不可重放，禁就地重试 |
| RETRIEVE | 否 | true | 无 | 读面，重放等价 |
| RISK_GATE | 否 | true | 无 | 读面，重放等价 |
| EMIT | 是 | true | `draftId` | 如实登记不可重放，禁就地重试 |
| APPROVAL | 是 | true | `tenantId`, `draftId`, `idempotencyKey` | 如实登记不可重放，禁就地重试 |
| AUDIT | 是 | **false** | 无 | 如实登记不可重放，禁就地重试 |

**不可重放且无幂等键的节点集恰＝{CONTEXT_LOAD, AUDIT}**（前者写 PENDING 消息、后者追加台账各一次），这是 WF-2 族 S90 的钉值判据。
