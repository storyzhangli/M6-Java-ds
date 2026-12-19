# D66 交付物④｜主链时序图与逐步时序表（现算件）

生成时刻=2026-12-19 20:00:55　生成件=`docs/temp_docs/D66/D66Deliverables.java`　数据源＝`WorkflowDefinition.TRANSITIONS` 行走序＋`WorkflowMainlineChainTest` 期望字面量互检　代次=`M6-Java-ds/D66`｜模块=`D66_AW_IODMP`｜包根=`com.zl.d66`

说明：本仓已锁 Mermaid 口径为**仅 `graph TD`**（不用 `sequenceDiagram`），故时序以「带 `step_seq` 编号的有向边」表达——每条边标注该步序号，读序即时间序；逐步表给出每步的端口权威位点与落账列值。

## 1. 节点路由表（现读 `WorkflowDefinition.TRANSITIONS`）

| 起点节点 | 裁决 → 去向 | 该节点契约权威位点 |
|---|---|---|
| `AUTHZ`（1） | `ANSWER` → `CLASSIFY`；`CLARIFY` → `CLASSIFY`；`CONFLICT` → `CLASSIFY`；`DEFER_TO_HUMAN` → `CLASSIFY`；`DENIED` → `AUDIT`；`REFUSE` → `AUDIT` | `AccessGuard#require` |
| `CLASSIFY`（2） | `ANSWER` → `CONTEXT_LOAD`；`CLARIFY` → `CONTEXT_LOAD`；`CONFLICT` → `CONTEXT_LOAD`；`DEFER_TO_HUMAN` → `CONTEXT_LOAD`；`DENIED` → `AUDIT`；`REFUSE` → `AUDIT` | `EquipmentCandidateExtractor#extract` |
| `CONTEXT_LOAD`（3） | `ANSWER` → `RETRIEVE`；`CLARIFY` → `EMIT`；`CONFLICT` → `RETRIEVE`；`DEFER_TO_HUMAN` → `RETRIEVE`；`DENIED` → `AUDIT`；`REFUSE` → `AUDIT` | `RoleConversationService#prepare` |
| `RETRIEVE`（4） | `ANSWER` → `RISK_GATE`；`CLARIFY` → `EMIT`；`CONFLICT` → `EMIT`；`DEFER_TO_HUMAN` → `RISK_GATE`；`DENIED` → `AUDIT`；`REFUSE` → `EMIT` | `EvidenceAssessmentService#assess` |
| `RISK_GATE`（5） | `ANSWER` → `EMIT`；`CLARIFY` → `EMIT`；`CONFLICT` → `EMIT`；`DEFER_TO_HUMAN` → `EMIT`；`DENIED` → `AUDIT`；`REFUSE` → `EMIT` | `ToolCatalog#get` |
| `EMIT`（6） | `ANSWER` → `AUDIT`；`CLARIFY` → `AUDIT`；`CONFLICT` → `AUDIT`；`DEFER_TO_HUMAN` → `APPROVAL`；`DENIED` → `AUDIT`；`REFUSE` → `AUDIT` | `GenerationService#generate` |
| `APPROVAL`（7） | `ANSWER` → `AUDIT`；`CLARIFY` → `AUDIT`；`CONFLICT` → `AUDIT`；`DEFER_TO_HUMAN` → `AUDIT`；`DENIED` → `AUDIT`；`REFUSE` → `AUDIT` | `TicketApprovalService#approve` |
| `AUDIT`（8） | （终态，无出边） | `ToolCallLedger#write` |

## 2. Mermaid 时序图（`graph TD`，边标＝step_seq）

```mermaid
graph TD
    A0["1 AUTHZ｜AccessGuard＃require"]
    A0 -->|step_1| A1
    A1["2 CLASSIFY｜EquipmentCandidateExtractor＃extract"]
    A1 -->|step_2| A2
    A2["3 CONTEXT_LOAD｜RoleConversationService＃prepare"]
    A2 -->|step_3| A3
    A3["4 RETRIEVE｜EvidenceAssessmentService＃assess"]
    A3 -->|step_4| A4
    A4["5 RISK_GATE｜ToolCatalog＃get"]
    A4 -->|step_5| A5
    A5["6 EMIT｜GenerationService＃generate"]
    A5 -->|step_6| A6
    A6["7 AUDIT｜ToolCallLedger＃write"]
```

上图＝全通过链（7 步，等 `CHAIN_HAPPY`＝7）；其余五形制在同一节点集上的前缀截断见 §4 表。

## 3. 引擎侧硬约束（现读在册常量，时序合法性的判定依据）

| 约束 | 实值（现读） | 时序后果 |
|---|---|---|
| 步上限 | `WorkflowEngine` 恒 8 步（`MainlineConfig.maxSteps` 默认 10 为其上界配置） | `CHAIN_DRAFT`＝8 恰为满链，无第九条链形制可容纳 |
| 阶段单调 | `MainlinePhase.isMonotonic` | 链上不得出现阶段回退（RETRIEVE 失败不回头跑 CLASSIFY） |
| 入参必填位 | `tenantId/userId/latestMessage` 只禁 null；`owner/traceId/scene/runId` 禁空白 | 鉴权前拿不到租户号是生产事实，故「身份列非空」生效位移到落账侧归一 |
| 双轨 EMIT | 有证据轨 `GenerationService`；无检索直答轨 `KnowledgeChatOrchestrator#chat` | `usable` 闸结构上无法承担直答（设备请求 `retrieveEnabled` 默认 false） |
| 身份闸可空 | `AccessGuard` 受 `app.access.enabled` 条件装配 | 缺席时造最小身份视图＋`devIdentity`＋WARN，禁伪成已鉴权 |
| 收口节点 | AUDIT＝第 8 节点，恒定执行 | 结果轴以审计轴为上限（审计无账即报 `AUDIT_UNAVAILABLE`） |

## 4. 六形制逐步时序表（TRANSITIONS 现算行走 ＋ CHAIN_* 常量对账）

口径（三段分列，禁混用）：① 裁决路径＝该形制的在册收口声明（与 `WorkflowMainline` 各臂出口同轴）；② 节点序＝按 ① 在 `WorkflowDefinition.TRANSITIONS` 上从 `ENTRY` 行走的**现算**结果；③ 步数对账＝②长度 与 `WorkflowMainline.CHAIN_*` 常量现读值逐一比较。另取 `WorkflowMainlineChainTest:75` 的期望字面量（断言本体，非注释）作全通过链的第二重互检。

| 链形制 | 裁决路径（声明） | 行走节点序（现算 `TRANSITIONS`） | 步数（现算/常量） | 判定 | 阶段序列（现算） |
|---|---|---|---|---|---|
| 全通过（有证据轨） | `ANSWER`→`ANSWER`→`ANSWER`→`ANSWER`→`ANSWER`→`ANSWER` | `AUTHZ` → `CLASSIFY` → `CONTEXT_LOAD` → `RETRIEVE` → `RISK_GATE` → `EMIT` → `AUDIT` | 7／7 | 同值 | INPUT_VALIDATE→INTENT_CLASSIFY→EVIDENCE_RETRIEVAL→EVIDENCE_RETRIEVAL→ANSWER_GENERATION→ANSWER_GENERATION→GOVERNANCE |
| 越权拒答 | `DENIED` | `AUTHZ` → `AUDIT` | 2／2 | 同值 | INPUT_VALIDATE→GOVERNANCE |
| 意图分类失败 | `ANSWER`→`REFUSE` | `AUTHZ` → `CLASSIFY` → `AUDIT` | 3／3 | 同值 | INPUT_VALIDATE→INTENT_CLASSIFY→GOVERNANCE |
| 补参数澄清 | `ANSWER`→`ANSWER`→`CLARIFY`→`CLARIFY` | `AUTHZ` → `CLASSIFY` → `CONTEXT_LOAD` → `EMIT` → `AUDIT` | 5／5 | 同值 | INPUT_VALIDATE→INTENT_CLASSIFY→EVIDENCE_RETRIEVAL→ANSWER_GENERATION→GOVERNANCE |
| 零命中 | `ANSWER`→`ANSWER`→`ANSWER`→`REFUSE`→`REFUSE` | `AUTHZ` → `CLASSIFY` → `CONTEXT_LOAD` → `RETRIEVE` → `EMIT` → `AUDIT` | 6／6 | 同值 | INPUT_VALIDATE→INTENT_CLASSIFY→EVIDENCE_RETRIEVAL→EVIDENCE_RETRIEVAL→ANSWER_GENERATION→GOVERNANCE |
| 工单草稿 | `ANSWER`→`ANSWER`→`ANSWER`→`ANSWER`→`ANSWER`→`DEFER_TO_HUMAN`→`DEFER_TO_HUMAN` | `AUTHZ` → `CLASSIFY` → `CONTEXT_LOAD` → `RETRIEVE` → `RISK_GATE` → `EMIT` → `APPROVAL` → `AUDIT` | 8／8 | 同值 | INPUT_VALIDATE→INTENT_CLASSIFY→EVIDENCE_RETRIEVAL→EVIDENCE_RETRIEVAL→ANSWER_GENERATION→ANSWER_GENERATION→GOVERNANCE→GOVERNANCE |

行走现算与常量不一致的条数＝0（0＝六形制全部自洽）。
ChainTest 现取字面量（唯一显式列出节点序处，L75）：`AUTHZ → CLASSIFY → CONTEXT_LOAD → RETRIEVE → RISK_GATE → EMIT → AUDIT（7 步）`。

逐步落账列值（与实现同轴）：`step_seq` 自 1 递增、`node_code`／`phase_code` 取上表两列、`stage_code`／`verdict_code` 取该步观测值、`failure_code` 无失败落空串（库默认 `''` 同口径）、`input_chars` 取该步入参字符数、`started_at`／`finished_at` 由 `MainlineClock` 供给；行侧账与内存链、状态轴、文件台账的四轨同轴对账见 `db/boot-mainline-step.md`。
注：`CHAIN_DENIED`＝2 是最短链——越权在第 1 节点即收口，仍必须走 AUDIT（审计不可跳过是本代硬约束）；`CHAIN_DRAFT`＝8 用满拓扑最长路径（含 APPROVAL 节点占位），本代主链不执行审批动作但按拓扑经过该节点，故该臂状态轴不写 `WAITING_APPROVAL`（无自环边）。

## 5. 三类失败注入的时序（需求点覆盖，逐条对应测试件）

| 注入 | 触发点 | 时序表现 | 在册测试 |
|---|---|---|---|
| 分类失败 | N2 `IntentClassificationPort` 抛/返回不可用 | 链在第 3 步收口（前缀 CLASSIFY→AUDIT），状态轴联动 3 笔 | `WorkflowMainlineChainTest`／`WorkflowMainlineStructureTest` |
| 空检索 | N4 零命中（非异常） | 链长 6，结果轴 `REFUSED_NO_EVIDENCE`，HTTP 面仍 200＋固定话术 | `WorkflowMainlineChainTest`（零命中臂）／`WorkflowMainlineDeterminismTest` |
| 模型超时 | N6 预算闸 `stepDeadlineMillis`（实测取 5ms） | 落 `MODEL_TIMEOUT`（本代扩枚 seq18），结果轴 `REFUSED_GENERATION_TIMEOUT` | `WorkflowMainlineChainTest`（超时臂）／`WorkflowMainlineDeterminismTest` |
| 审计不可用 | N8 台账写失败 | `AUDIT_UNAVAILABLE`＋状态轴 `FAILED`（唯一判 FAILED 的业务位） | `WorkflowMainlineLedgerTest`（写失败形制＝父目录位被普通文件占据） |

（注：表中「触发点」列的权威位点与 §1 路由表同源；三类失败均已在 `mvn-27-ml.txt`（58/58）与 `mvn-40-ml78.txt`（15/15）实跑，非纸面设计。）
