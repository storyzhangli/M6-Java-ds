# D74-R1 技术指南 · Workflow 阶段验收实践

适用：`M6-Java-ds\D74\D74_AW_SA`（包根 `com.zl.d74`）　版本基线：JDK21 / Spring Boot（模块 POM 现算）　日期：2026-12-27

## 1. 阶段验收层是什么（定位）

在既有 Workflow 主线（`com.zl.d74.workflow.core/mainline/execution/observability`）之上的**只读旁路投影层**：把一次对话链在六个业务阶段（S1 问设备故障→S2 检索证据→S3 查询设备/工单→S4 创建草稿→S5 人工审批→S6 完成/驳回）的实际运行证据，投影为 `StageEvidence`×6 + `AcceptanceRunReport` 合同结构并给 PASS/BLOCKED 判定。**不改任何前代语义**：主线状态机、恢复配置、观测族零接触；生产默认不装配（键 `app.workflow.acceptance.enabled` 缺省关，全键前缀 `app.` 沿本仓 yml 惯例）。

## 2. 六阶段↔主线八阶段映射

| DemoStage | 主线段 | 权威证据源 |
| --- | --- | --- |
| CHAT_INTAKE | 主线入口归一/幂等 | `EquipmentChatService.chat` 返回 + CHAT_* 码面 |
| EVIDENCE_RETRIEVAL | 检索阶段 | `RagRetrievalService` 命中数/`EvidencePackAssembler` 引用数/相关性阈值 |
| TOOL_QUERY | 工具调用阶段 | 设备/MCP 只读面返回 + `McpToolAuditRecorder` 审计码 |
| DRAFT_CREATE | R4 写面（受控 DB 轨） | `TicketDraftService.createDraft` 的 `DR-` 草稿号 |
| APPROVAL_DECISION | 审批链 | `TicketApprovalService.decide` 九行映射码 |
| OUTCOME_RECONCILE | 收口对账 | 草稿终态 + 状态/审计轴行数 |

`DemoStage.fromStage` 对主线八阶段全射（AC-C02 锁死）——新增主线阶段必须先扩验收映射，防验收层悄悄漏段。

## 3. 核心机制（为什么这样写）

- **推导层纯函数化**：`blockedReasonOf/outcomeCodeOf/finalDraftStatus` 是无 Spring 依赖的静态纯函数——七场景判定逻辑可在单元层穷举（AC-C 族），编排层只做证据收集，职责切分防止测试基建绑架业务逻辑。
- **门控双保险**：`AcceptanceConfiguration` `@ConditionalOnProperty(app.workflow.acceptance.enabled, matchIfMissing=false)` + `ObjectProvider` 缺件降级；**主 yml 禁止预置该键段**——EG 守卫（`ExecutionStructureTest.mainConfigLeavesSwitchAbsent`）把「缺键即关」定为契约，yml 只允许注释登记（L520-526）。开闸形态仅两条：测试 profile/TestPropertySource 显式 true，或命令行 `--app.workflow.acceptance.enabled=true`。
- **机读行合同**：`renderMachineLine()` 一行一 JSON 固定字段集（零原文零凭据），演示臂 jsonl 即验收数据资产；`renderReadable()` 单行化零 CR——两者由 AC-C 族 JSON 合法性+泄漏扫描守卫。
- **状态轴形制联动**：主线 `WorkflowStateEventPolicy.RUN_ID_PATTERN=^WFS-[0-9a-f]{32}$` 是状态/审计投影的**入闸形制**，不合形制的 runId 链路照跑但状态轴零行（静默不报错）——夹具用 `runIdOf(tag)=WFS-+sha256(tag) 前 32 hex` 确定性生成，H08 反证臂锁死该语义。

## 4. 关键形制速查（写测试前必读权威件，勿凭直觉）

| 形制 | 权威值 | 出处 |
| --- | --- | --- |
| runId | `WFS-`+32hex | WorkflowStateEventPolicy L52-61 |
| eventKey/draftId | `WS-`/`DR-`+32hex | 同上 |
| decision 字面量 | 仅 `APPROVED`/`REJECTED`（APPROVE/REJECT 被拒） | decide 的 decisionOf |
| query_ticket 参数 | schema v10 `oneOf`：deviceIdentifier/faultCode **恰一**，双传=ARGS_INVALID | schema 在册 |
| REJECT 约束 | 必填非空 comment（0..512） | 同上 |
| 九行映射码 | SUCCESS / APPROVAL_IDEMPOTENT_REPLAY（同键重放）/ APPROVAL_ALREADY_DECIDED（异键 CAS 负/终态后，**可追加 non-effective 留痕行**）/ APPROVAL_DRAFT_NOT_FOUND（无稿=跨租户同型）/ APPROVAL_ARGS_INVALID（值域） | TicketApprovalService L106-198 |
| 幂等键 | 建议 `{runId}:{decision}`（`TicketApprovalIdempotencyPolicy`，包 `com.zl.d74.tool.draft`）；同键异决策=ALREADY_DECIDED | 夹具同款 |
| DENIED 臂 | 状态轴落 SUCCEEDED＝链完成≠业务成功（在册语义，副作用轴恒零才是验收尺） | 主链在册 |

## 5. boot 臂正确形制（S147 教训复用）

裸 `@SpringBootTest` + `@ActiveProfiles("tool")` + `@EnabledIfSystemProperty(D74_ACCEPTANCE_BOOT)`（pom `d74.acceptance.boot=false` surefire 桥），**禁止自造扫描根 MinimalBootApp**；全 app 容器需三垫块（`@TestConfiguration`+`@Primary` Mockito：`SimilarityRetrievalService`/`VectorReconciliationService`/`DocumentVectorIndexService`，移植自 `WorkflowMainlineBootTest.MlBootTestFixture` 的 PgvectorShim）——失败链 `equipmentChatController→…→similarityRetrievalService` 缺件即同代 S147 原形。

## 6. 守卫三族操作手册（跨代回归炸红时）

1. **McpGenerationHygiene**：白名单册随每代 commit 滚动更新（本代补 D73）；判改前先 `git ls/log` 核既有红 vs 本代造红。
2. **McpV5FreezeGuard**：`docs\evidence\D74\freeze\freeze-manifest.json` 六轴=package/fileCount/files[{file,sha256,bytes,lines,cr,bom}]/exposedTools；lines 口径 `text.split("\n").length`（对齐 .NET ReadAllLines，去尾空段）；cr=0、bom=false 硬尺；件名序=FROZEN_FILES 清单序；exposedTools=工厂常量九名（search_fault_manual/get_device_status/query_ticket/get_ticket_detail/query_spare_part/get_spare_part_stock/assess_request_risk/query_workflow_mainline/query_route_decision；`create_ticket_draft` 结构性不可达）。
3. **ExecutionStructure**：主 resources 任何 yml/properties 行 trim 后等于 `workflow:`/`execution:` 或 GRAY_FULL_KEY 前缀即红——**新增 workflow 系开关一律走注释登记，键位只进测试 profile**。

## 7. 重放命令

```powershell
$env:JAVA_HOME='D:\SoftwareInstall\JDK\JDK21'
$env:MYSQL_PASSWORD=(Get-ItemProperty 'HKCU:\Environment' -Name MYSQL_PASSWORD).MYSQL_PASSWORD  # 禁入文件
Set-Location 'E:\AI\project\AI-Learning-two-lp\M6-Java-ds\D74\D74_AW_SA'
# 验收族（默认门，57 例）
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B '-Dtest=*Acceptance*' -DfailIfNoSpecifiedTests=false test
# boot 开闸（1 例，~20s）
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B '-Dtest=AcceptanceBootTest' '-Dd74.acceptance.boot=true' -DfailIfNoSpecifiedTests=false test
# 演示臂开闸（jsonl 重生成：docs\temp_docs\D74\demo\，收口件另拷 evidence\D74\demo\）
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B '-Dtest=DemoSixStageWalkthroughTest' '-Dd74.acceptance.boot=true' '-Dd74.acceptance.demo=true' '-Ddemo.out=E:/AI/project/AI-Learning-two-lp/M6-Java-ds/docs/temp_docs/D74/demo/stage-acceptance-demo.jsonl' -DfailIfNoSpecifiedTests=false test
```

## 8. 常见坑（本代实证清单）

- 夹具 tag 直当 runId → 状态轴恒 0 假红（形制闸静默）；改 `runIdOf(tag)` 并补反证臂。
- 期望值与主链在册判定打架（如 draftTrack=false 却期望 APPROVAL_PENDING）→ 修期望前先读 `WorkflowStageAcceptanceService.buildMainlineRequest` 注释与主链语义。
- 「ALREADY_DECIDED 行数零增」误断 → 该码追加 non-effective 留痕行，尺=生效行零漂移+终态不翻转。
- 同目录既有红误判本代造红 → `git log --all -- <path>` 定性后再动手（freeze-manifest=既有缺口、hygiene=既有 stale 两例皆如此判定）。
- 真凭据入文件/入日志 → MYSQL_PASSWORD 只 env/注册表；机读行泄漏扫描（剥注释）兜底。
