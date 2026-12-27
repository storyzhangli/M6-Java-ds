# Workflow v6 里程碑 · 阶段验收（D74）

日期：2026-12-27　基线 HEAD：`ef735a2`　模块：`M6-Java-ds\D74\D74_AW_SA`（包根 `com.zl.d74`）

> **编号口径申报**：「Workflow v6」系本代（D74）**新立里程碑口径**——仓内既有的「v5」锚指 MCP 冻结面（`McpV5FreezeGuardTest`），与 Workflow 演进序列无对应关系；仓内不存在「Workflow v5」正式锚件。本件即 v6 的定义性登记，后续代际引用以此为准。

## 1. v6 定义

Workflow 体系自本代具备**阶段验收（Stage Acceptance）**能力：在既有主线（`workflowMainline`，8 阶段图）之上以旁路投影层回答「这条链每一段实际发生了什么、是否满足阶段合同」，并固化为一套**七场景 × 六阶段**的可重放验收族。

## 2. 六阶段权威真件（零伪造）

| 阶段 | 真件（`com.zl.d74.workflow.acceptance.DemoStage`） | 权威实现 |
| --- | --- | --- |
| S1 问设备故障 | CHAT_INTAKE | `EquipmentChatService.chat`（入口归一/幂等） |
| S2 检索证据 | EVIDENCE_RETRIEVAL | `RagRetrievalService` + `EvidencePackAssembler`（topK/相关性/引用） |
| S3 查询设备/工单 | TOOL_QUERY | 设备/MCP 只读面（`LocalStatusTool`/`McpClientBridge`）＋工单详情真读 |
| S4 创建草稿 | DRAFT_CREATE | `TicketDraftService.createDraft`（`DR-` 前缀/幂等/租户） |
| S5 人工审批 | APPROVAL_DECISION | `TicketApprovalService.decide`（REJECT 带意见/决策字面量） |
| S6 完成/驳回收口 | OUTCOME_RECONCILE | 草稿态对账＋状态/审计轴投影核对 |

## 3. 七场景族与结论（mvn-run-08/09 + boot/demo 臂）

| 场景 | 用例带 | 验收期望（对账口径） | 结果 |
| --- | --- | --- | --- |
| 正常 | AC-H01..09 | verdict=PASS／决策 APPROVED／草稿 APPROVED／S6 全轴对账 | 绿 |
| 无证据 | AC-N01..05 | BLOCKED（RETRIEVAL_EMPTY）／S3..S6 未触达／S4 零写 | 绿 |
| 越权 | AC-U01..05 | 跨租户读=APPROVAL_DRAFT_NOT_FOUND、跨租户批准零漂移、身份缺失 DENIED；副作用轴恒零 | 绿 |
| 工具失败 | AC-F01..06 | BLOCKED（TOOL_EXECUTION_FAILED）／ANSWERED 收口／S4 零写 | 绿 |
| 超时 | AC-T01..04 | BLOCKED（TOOL_TIMEOUT）／预算 3000ms 生效（注入 3200ms） | 绿 |
| 重复执行 | AC-D01..04 | 同键=REPLAY 零漂移；异键=ALREADY_DECIDED 仅 non-effective 留痕 | 绿 |
| 审批拒绝 | AC-R01..05 | 决策 REJECTED／终态不翻转；缺意见 ARGS_INVALID | 绿 |

配套：契约族 AC-C01..18 全绿；boot 臂（裸 @SpringBootTest＋三垫块）1/1 绿；演示臂七场景机读行 `docs\evidence\D74\demo\stage-acceptance-demo.jsonl` 7/7 对位。

## 4. 门与开关（默认关）

- 生产侧：`AcceptanceConfiguration` `@ConditionalOnProperty(app.workflow.acceptance.enabled, matchIfMissing=false)`——主 yml **零键段预置**（EG 守卫契约），Bean 不存在即零开销；
- 测试侧：pom `d74.acceptance.boot=false` → surefire 桥 `D74_ACCEPTANCE_BOOT`；演示臂 `d74.acceptance.demo=false` → `D74_ACCEPTANCE_DEMO`；
- 权威关断单点在配置类，yml 仅注释登记（防「缺键即关」守卫冲突，D56 先例同款）。

## 5. 机读合同（v6 资产）

`AcceptanceRunReport.renderMachineLine()` 一行一 JSON：scenario/verdict/blockReason/decision/stageOutcome/approvalCode/finalDraftStatus/stateRows/auditRows/counts——零原文零凭据；人读层单行化零 CR。演示脚本：`docs\proj_docs\D74\stage-acceptance-demo.md`（重放命令+七场景实录+状态核对总表）。

## 6. v6 边界（明确不做）

不改主线/恢复/观测语义（纯加法旁路）；不接真 pgvector/真模型/真浏览器；不建第二套状态机；`create_ticket_draft` 在 MCP 面维持结构性不可达（写面只走受控 DB 轨）；验收服务非生产必经件。

## 7. 遗留与下代候选

DISABLED 真臂（R14 族遗留同款）、装配位（one/two 线共同候选）、`app.workflow.acceptance.enabled` 开闸态的长跑 soak、七场景对 DB 种子数据的依赖收敛为夹具自足。
