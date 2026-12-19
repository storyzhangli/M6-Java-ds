# D66 交付物②｜节点契约表（输入·输出·失败状态·可重复条件，现算件）

生成时刻=2026-12-19 20:00:55　生成件=`docs/temp_docs/D66/D66Deliverables.java`　数据源＝`WorkflowContracts.all()` 逐件反射现读（record 组件即契约原文，非转述）　代次=`M6-Java-ds/D66`｜模块=`D66_AW_IODMP`｜包根=`com.zl.d66`

口径：在册节点契约数＝`WorkflowContracts.size()`＝8；每行 9 个组件全部现读，「失败集」与 `WorkflowFailureCode` 值域（18 枚）逐枚对账，集外码即不变量违例（由 `WorkflowContractTest` 把关）。

## 1. 逐节点契约（8 行）

| 节点（序） | 标题 | 权威位点 `authority` | 输入类型 | 输入形参名 | 输出类型 |
|---|---|---|---|---|---|
| `AUTHZ`（1，阶段 `INPUT_VALIDATE`） | 鉴权（服务端可信身份与角色闸） | `AccessGuard#require` | `String` | `authorizationBearer` | `AuthContext` |
| `CLASSIFY`（2，阶段 `INTENT_CLASSIFY`） | 问题分类（事实抽取＋澄清判定＋工单分类候选） | `EquipmentCandidateExtractor#extract` | `List`／`String` | `userMessages`／`latestMessage` | `EquipmentTicketCandidate` |
| `CONTEXT_LOAD`（3，阶段 `EVIDENCE_RETRIEVAL`） | 上下文装载（模板解析＋会话绑定＋轮次落库） | `RoleConversationService#prepare` | `ChatRequest`／`String` | `enrichedRequest`／`owner` | `PreparedConversation` |
| `RETRIEVE`（4，阶段 `EVIDENCE_RETRIEVAL`） | 证据检索（召回＋充分性评估门禁） | `EvidenceAssessmentService#assess` | `List`／`EquipmentFacts` | `retrieved`／`facts` | `EvidenceAssessment` |
| `RISK_GATE`（5，阶段 `ANSWER_GENERATION`） | 风险判断（风险档×副作用×预算×越权四闸合取） | `ToolCatalog#get` | `ToolInvocationRequest` | `toolName`／`arguments`／`context` | `ToolDefinitionSpec` |
| `EMIT`（6，阶段 `ANSWER_GENERATION`） | 回答或工单草稿（生成＋生成后校验／受控写草稿） | `GenerationService#generate` | `AssembledContext`／`String` | `context`／`query` | `RagResponse` |
| `APPROVAL`（7，阶段 `GOVERNANCE`） | 审批（人工裁决＋幂等重放＋审计链） | `TicketApprovalService#approve` | `String` | `tenantId`／`approverUserId`／`draftId`／`decision`／`comment`／`idempotencyKey` | `TicketApprovalResult` |
| `AUDIT`（8，阶段 `GOVERNANCE`） | 审计落账（链路终态与节点轨迹入账） | `ToolCallLedger#write` | `ToolCallLedgerEntry` | `entry` | `boolean` |

## 2. 失败状态面（每节点可产出的码集，现读 `failureCodes`）

| 节点 | 可产出码数 | 失败码（按名称排序，现读） | 允许的阶段态 | 本代主链是否执行 |
|---|---|---|---|---|
| `AUTHZ` | 4 | `TOOL_ARGS_INVALID`／`TOOL_DENIED_CONTEXT`／`TOOL_DENIED_ROLE`／`TOOL_DENIED_SCOPE` | 3 枚：ARGS_INVALID／DENIED／TOOL_OK | 是（逐步落账） |
| `CLASSIFY` | 2 | `INTENT_CLASSIFY_FAILED`／`TOOL_ARGS_INVALID` | 4 枚：ARGS_INVALID／CLARIFY_REQUIRED／TOOL_EMPTY／TOOL_OK | 是（逐步落账） |
| `CONTEXT_LOAD` | 2 | `TOOL_ARGS_INVALID`／`TOOL_UPSTREAM_ERROR` | 3 枚：ARGS_INVALID／TOOL_ERROR／TOOL_OK | 是（逐步落账） |
| `RETRIEVE` | 7 | `EVIDENCE_CONFLICT`／`INSUFFICIENT_EVIDENCE`／`NO_EVIDENCE`／`TOOL_DATA_UNAVAILABLE`／`TOOL_DENIED_SCOPE`／`TOOL_TIMEOUT`／`TOOL_UPSTREAM_ERROR` | 7 枚：EVIDENCE_CONFLICT／NO_HIT／NO_USABLE_CONTEXT／RETRIEVAL_FAILED／TIMEOUT／TOOL_ERROR／TOOL_OK | 是（逐步落账） |
| `RISK_GATE` | 5 | `TOOL_ARGS_INVALID`／`TOOL_DENIED_CONTEXT`／`TOOL_DENIED_ROLE`／`TOOL_DENIED_SCOPE`／`TOOL_SIDE_EFFECT_FORBIDDEN` | 5 枚：ARGS_INVALID／DENIED／TIMEOUT／TOOL_OK／UNSUPPORTED | 是（逐步落账） |
| `EMIT` | 5 | `GENERATION_VALIDATION_FAILED`／`MODEL_TIMEOUT`／`TOOL_DATA_UNAVAILABLE`／`TOOL_TIMEOUT`／`TOOL_UPSTREAM_ERROR` | 6 枚：ANSWERED／GENERATION_FAILED／NO_USABLE_CONTEXT／PENDING_APPROVAL／TIMEOUT／TOOL_ERROR | 是（逐步落账） |
| `APPROVAL` | 5 | `APPROVAL_ARGS_INVALID`／`APPROVAL_AUDIT_UNAVAILABLE`／`APPROVAL_IDEMPOTENCY_CONFLICT`／`APPROVAL_TICKET_EXPIRED`／`TOOL_DENIED_ROLE` | 6 枚：APPROVED／ARGS_INVALID／DENIED／EXPIRED／PENDING_APPROVAL／REJECTED | 否（D64 在册但本代主链不执行审批） |
| `AUDIT` | 1 | `APPROVAL_AUDIT_UNAVAILABLE` | 2 枚：TOOL_ERROR／TOOL_OK | 是（逐步落账） |

码集对账（两种口径分列，禁混用）：逐节点声明处数相加＝31；跨节点去重后＝18 枚；`WorkflowFailureCode` 值域共 18 枚 ⇒ 未被任何节点声明的 0 枚＝主链不产出的码（含 D64 审批链专用与本代 `MainlineReasonCode` 之外的结构位）。

## 3. 可重复执行条件（现读 `Repeatability` 四组件）

| 节点 | replaySafe | 幂等键字段 | 允许自动重试的失败种类 | 机制（在册依据，原文节录） |
|---|---|---|---|---|
| `AUTHZ` | 是 | （空列表＝纯读无需键／或追加式台账不适用） | 空集（失败即整链重入） | 纯读：Bearer → SHA-256 点查 two_auth_principal（PrincipalRepository.SELECT_BY_HASH），同凭据重放必得同一身份三轴集，零写侧。MCP 面同一判定走传输上下文键（McpBearerContext，端点与 CTX_KEY 均单源），禁在工具入参里自证身份。 |
| `CLASSIFY` | 是 | （空列表＝纯读无需键／或追加式台账不适用） | 空集（失败即整链重入） | 确定性规则集，零模型调用：extract(List<String>)→EquipmentFacts（EquipmentInformationExtractor:71），assess(facts)→Assessment（EquipmentClarificationPolicy:26），extract(facts, assessment, size)→EquipmentTicketCandidate（EquipmentCandidateExtractor:26）。同输入必得同输出、无外部状态，故重放安全且无需幂等键。scene 白名单闸在 requireEquipmentScene:253（仅两个在册 scene），越界即 ARGS_INVALID。 |
| `CONTEXT_LOAD` | 否 | （空列表＝纯读无需键／或追加式台账不适用） | 空集（失败即整链重入） | 写侧节点：prepare 同时完成会话绑定与 PENDING 用户消息落库（方法注释 L56 原话，实现 L66 startTurn）。本代不引入幂等键（键位属下一议题），故 replaySafe=false 如实登记——重入本节点会多落一条 PENDING 消息，唯一的合法重跑方式是新建一次 run，禁就地重试。另：requireOwnedSession:283 对「会话不存在」与「非本人归属」抛同一串（会话不存在或无权访问），本代不假装能区分，故该失败并入选 ARGS_INVALID 而非 DENIED，此合并口径须在交付物② §5 显式外显。 |
| `RETRIEVE` | 是 | （空列表＝纯读无需键／或追加式台账不适用） | `RATE_LIMITED`／`TIMEOUT`／`UPSTREAM_ERROR` | 召回在 RagRetrievalService#retrieve:34（向量/关键词读），评估门禁在 assess:61，两段皆只读，重放不改库面；可重跑条件＝链预算有余量（ToolInvokeService#chainBudget:912 单点判定）。NO_HIT／NO_USABLE_CONTEXT／EVIDENCE_CONFLICT 三态互斥且均为受控返回：禁把零命中改写成检索失败，也禁把互斥证据择一洗白（任务书 §13 死路 6）。 |
| `RISK_GATE` | 是 | （空列表＝纯读无需键／或追加式台账不适用） | 空集（失败即整链重入） | 纯判定，零写、零模型：风险档与副作用成对（ToolCatalog:105 R3 拒载／:111 R4↔DB_WRITE 成对）、字段白名单与 schema 双向等集（:254/:260/:264）、审批动词拒载（:57-58/:271）全部读已在册契约，本节点不新增任何判据。UNSUPPORTED＝契约未登记该工具名，此时禁降级放行（fail-closed）。本枚按 DEC-09 乙 以只读工具 assess_request_risk 暴露到 MCP 面，转调本判定、不复制判定逻辑（零第二套逻辑，由 V5-G8 与 McpSurfaceNoSecondLogicTest 共同守）。 |
| `EMIT` | 是 | `draftId` | `TIMEOUT`／`UPSTREAM_ERROR` | 两轨分治。回答轨：GenerationService#generate:50 含一次受控模型调用，不保证逐字重放，故其重跑等价性只断言终态轴一致（状态＋决策＋引用存在性），不断言内容字节等。写轨：create_ticket_draft 以 draftId＝"DR-"＋sha256(稳定字段) 前 32 位为天然幂等键（TicketDraftIdempotencyPolicy 在册），同键同载荷命中现值、同键异载荷冲突；且工具面结构上只能产出 PENDING_APPROVAL——APPROVED／REJECTED 仅审核 API 可写。 |
| `APPROVAL` | 是 | `tenantId`／`draftId`／`idempotencyKey` | `DUPLICATE` | 人工节点：工作流只能等待与回显，不得自动批准（DEC-01 甲）。重放口径取已在册策略——同键同载荷＝重放现值（APPROVAL_IDEMPOTENT_REPLAY），同键异载荷＝409 冲突，终态后再写＝APPROVAL_ALREADY_DECIDED；EXPIRED 只允许以视图态出现，写路径落 EXPIRED 即缺陷（须同时外显 storedStatus 与 viewStatus）。本节点对模型与 MCP 面结构不可达：审批动词命中 ToolCatalog#APPROVAL_VERB_TOKENS:57-58 即拒载。 |
| `AUDIT` | 否 | （空列表＝纯读无需键／或追加式台账不适用） | 空集（失败即整链重入） | 追加式台账（ToolCallLedger#write:29，synchronized boolean）：重入即多一行，故 replaySafe=false 且无幂等键。链路级不变量由 WorkflowEngine 强制——每条 run 恰好执行本节点一次且必须是最后一步。写失败一律上报 APPROVAL_AUDIT_UNAVAILABLE 并使整链失败（fail-closed），禁静默放过；本代 two_workflow_run 表只是该台账的观测副本，不是判定权威。 |

分布（现算 8 件）：声明幂等键的节点 2 枚；`retryableOn` 为空集（＝失败不自动重试、必须整链重入）的节点 5 枚——这是本代「确定性」的直接体现：重试策略不在节点内自造，唯一权威＝`ToolFailureKind` 声明集。

## 4. 本代主链对契约的三处增量（差异登记，非契约面自身）

| 增量 | 位置 | 内容与后果 |
|---|---|---|
| AUTHZ 失败集补 `TOOL_ARGS_INVALID` | `WorkflowContracts.AUTHZ`（L54 块内） | 主链 N1 先过场景白名单/长度门再过身份，入参越门与身份缺失必须分码归因；副作用＝同一码在越权统计口径下会把参数错误计入越权事件，结项汇报已登记 |
| CLASSIFY／EMIT 各补 1 枚 | `WorkflowContracts` 对应块 | `INTENT_CLASSIFY_FAILED`／`MODEL_TIMEOUT`（`WorkflowFailureCode` 16→18），使「分类失败」「模型超时」两类需求点有在册码可归因 |
| EMIT 的 `NO_USABLE_CONTEXT` 改码 | `WorkflowContracts.EMIT` | 原登记为 `NO_EVIDENCE/INSUFFICIENT_EVIDENCE`（证据轴码），实测无检索直答轨的可观测码是 `TOOL_DATA_UNAVAILABLE`，按「实测优先」改登记 |

