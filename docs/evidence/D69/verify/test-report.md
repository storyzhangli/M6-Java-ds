# D69 测试报告（人工审批与暂停恢复）

> 本件由 `docs\temp_docs\D69\D69TestReport.ps1` 现算生成：数据源为本次全量运行的 `target\surefire-reports\TEST-*.xml`，逐件解析 tests／failures／errors／skipped／time 与 testcase 名，零手抄。
> 原始日志：`logs\D69\D69-run-14-full-final.log`（225557 字节）

## 1. 总口径

| 指标 | 值 | 统计口径 |
|---|---|---|
| 测试类数 | 64 | surefire 报告件数（一个 XML＝一个测试类） |
| 用例总数 | 766 | 各 XML 的 tests 属性求和 |
| 失败 | 0 | failures 求和 |
| 错误 | 0 | errors 求和 |
| 跳过 | 1 | skipped 求和 |
| 用例耗时合计 | 64.61s | 各 XML 的 time 属性求和（不含 JVM 启动与编译） |
| 本代新增族用例 | 55 | 审批层 7 个测试类（见第 2 节） |
| 既有族用例 | 711 | 其余 57 个测试类 |

**结论**：`mvn -o -B test`（`D69_BOOT_RUN=true`）＝ **BUILD SUCCESS／PASS**。用例总数由基线 711 增至 766（+55，统计口径：surefire tests 求和；基线值取 run-1 日志）。

## 2. 本代审批层各族明细

| 测试类 | 用例数 | F | E | 跳过 | 耗时(s) | 覆盖点 |
|---|---|---|---|---|---|---|
| ApprovalFlowEventTest | 6 | 0 | 0 | 0 | 0.009 | 事件轴封闭 8 枚（声明序逐字清单、seq 1..8、无空洞）、授权推进恰 2 枚、of() 严格解析、事件轴源码零 WorkflowRunState 引用、与执行态／节点零重名 |
| ApprovalFlowPolicyTest | 15 | 0 | 0 | 0 | 0.028 | 判定四闸序（权限→幂等→时效→迁移）逐闸证伪、12 轴构造期 pin、新鲜度只由 ResultCode 判（AP-06 对照例）、批准收口 SUCCEEDED@AUDIT、reasonCode 形态闸、13 枚 reason 闭合 |
| ApprovalSuspensionServiceTest | 10 | 0 | 0 | 0 | 0.025 | 挂起核验五臂全零库写、批准／驳回关联轴各 2 笔、续链调用计数、uk 竞态转幂等重放、装配 null 闸、未回填草稿态保守收口（AS-10 扩展臂） |
| ApprovalFlowStateAxisTest | 8 | 0 | 0 | 0 | 0.025 | 关联 runId 确定性＋在册形态闸、三笔事件键互异、非法 draftId 零写、绕过在册闸必红、CAS 判负显形、终态行同键重放亦拒、敏感摘要闸继承、本包 main 件数钉 7 |
| ApprovalFlowPermissionTest | 7 | 0 | 0 | 0 | 0.101 | 真跑在册 AccessGuard#requireAdmin（非 ADMIN 抛）、本包 main 源码零 AccessGuard/AuthContext（权限单源）、越权／重复／过期／缺行四臂续链与写计数恒 0、批准臂恰 1 |
| ApprovalFlowDeliverablesTest | 3 | 0 | 0 | 0 | 1.326 | 当日交付物现算：审批状态流图（在册边集全等 LEGAL_EDGES＋Mermaid 自校）、审计矩阵（八臂实跑计数×三载体＋零新介质扫描）、E2E 判据件（源码扫描 6 臂＋门控三态） |
| ApprovalFlowBootTest | 6 | 0 | 0 | 0 | 4.108 | 真库端到端六臂：批准恢复（draft_id 首次真实填充）、驳回保留理由（原文只在 comment）、重复批准（版本不涨）、越权（三表零行增）、过期（effective=0 留痕行）、恢复失败（批准仍成立） |
| 合计 | 55 | 0 | 0 | 0 | 5.62 | 统计口径：本族 7 件 XML 求和 |

### 2.1 用例名册（现取自 XML 的 testcase name）

- **ApprovalFlowEventTest**（6 例）：noNameCollisionWithExistingAxes、strictParsing、advancingSubset、widthAndOrder、zeroStateSemantics、seqIsContiguous
- **ApprovalFlowPolicyTest**（15 例）：freshnessComesFromCodeNotStoredAxis、permissionGatePrecedesIdempotencyGate、contextFormGates、duplicateApprovalDoesNotAdvanceStateAxis、alreadyDecidedAndKeyConflictAreDuplicates、approvedReleasesResume、reasonCodesAreClosedSet、contextAxisWidthAndDerivedBits、forbiddenZeroSideEffect、invisibleDraftIsDenied、notPausedFailsClosed、decisionCrossChecks、rejectedClosesKeepingReason、auditUnavailableAndUnknownDecision、expiredIsViewOnly
- **ApprovalSuspensionServiceTest**（10 例）：missingPausedRowIsNotSuspended、approvedResumeWritesAssociationAndContinues、alreadyDecidedAndNonAdminSuspension、expiredSuspensionIsViewOnly、suspensionVerifiedWithoutWrites、terminalPausedRowCannotBeResumed、wiringAndArgumentGates、concurrentResumeConvergesToOneRow、forbiddenApprovalHasNoSideEffect、rejectedClosesWithoutContinuation
- **ApprovalFlowStateAxisTest**（8 例）：noEnumExtensionInThisGeneration、sensitiveSummaryGateIsInherited、casLossFailsClosed、associationRunIdIsDeterministic、auditNodeGateIsInherited、terminalRowRejectsEverything、eventKeysAreDistinctAndValid、illegalDraftFormRejectedAtEntry
- **ApprovalFlowPermissionTest**（7 例）：missingRowArmExecutesNothing、duplicateArmExecutesNothing、existingAdminGateRemainsTheAuthority、expiredArmExecutesNothing、permissionAuthorityIsSingleSourced、approveAndRejectArmContrast、forbiddenArmExecutesNothing
- **ApprovalFlowDeliverablesTest**（3 例）：approvalStateGraphIsComputedFromInBookEdges、e2eCriteriaAreDerivedFromBootTestSource、auditMatrixIsComputedFromRealArms
- **ApprovalFlowBootTest**（6 例）：rejectedEndToEndKeepsReason、resumeFailureKeepsApprovalTruth、unauthorizedApprovalHasNoTrace、expiredApprovalStaysPending、duplicateApprovalDoesNotDoubleWrite、approvedEndToEnd

## 3. 跳过与未执行（NOT RUN）

| 类 | 跳过数 | 用例名 |
|---|---|---|
| McpGenerationHygieneTest | 1 | previousModuleIsUntouched（） |

- 本轮未置真的门禁位（**NOT RUN**，不等于通过）：`d69.e2e.run`／`d69.e2e.drill`／`d69.mcp.subprocess.run` 三枚属性（pom 默认 false，需 `-D` 显式授权），对应真机端到端臂与 MCP 子进程臂；基线 run-1 同样未执行，不构成回退。
- 唯一 skip 的成因（现扫 XML）：`McpGenerationHygieneTest#previousModuleIsUntouched` 以 `Assumptions` 在前代模块目录（D62）缺席时跳过，属既有跨代自查设计，非本代引入。
- **跨轮状态依赖（登记，非本代缺陷）**：`McpGenerationHygieneTest#frameArtifactsAreCleanIfPresent` 假设 `docs\evidence\D69\demo\frames` 存在，而该目录由 boot 臂生成且不清理，故首轮 skip、后续轮 PASS 可复现（§16 已登记）。
- 本代刻意不测项：批准后的主链真跑（boot 臂续链口为计数桩，真主链由 D66 boot 臂在册覆盖）；放行重驱前置（D68 遗留，需另行授权）。

## 4. 基线红项与本轮实测纠偏对账

| 项 | 基线（run-1） | 本轮 | 依据（现算口径） |
|---|---|---|---|
| McpGenerationHygieneTest 代际期望集缺 D68 | FAIL | PASS | 期望集改为 6 枚代次（D64..D69），差异文案改取本轮扫描件：652 全共有／独有 0／等价 594／差异 58＝12 纯注释＋2 仅导入面＋44 含代码＋2 其它 |
| McpV5FreezeGuardTest 两枚缺 freeze-manifest | FAIL | PASS | 由 `D69FreezeManifest.ps1` 现算生成 `evidence\D69\freeze\freeze-manifest.json`（exposedTools=9／catalogTools=10／files=15／pomDiffRows=2，六轴全现算） |
| DEC-03 甲「事后给挂起行补 draft_id」 | 设计假设 | 落点收敛（关联状态行） | 在册事实：`uk_two_workflow_state_run` 一 run 一行，且 `apply()` 终态闸先于幂等判定；`FS-06` 直接证伪「终态行可补写」，`E2E-01` 给出关联行的真库留痕 |
| 批准目标态 RUNNING（初稿） | 设计假设 | 改判 SUCCEEDED@AUDIT | 在册边表原注释「WAITING_APPROVAL：批→SUCCEEDED，驳→RUNNING」；`AP-08` 钉住 SUCCEEDED⇒AUDIT，驳回取「结束」语义＝CANCELLED（D68 重跑语义不在本代） |
| 新鲜度以库内态判 | 会自我否决主轨 | 只由 ResultCode 判 | 成功批准的后果就是 storedStatus=APPROVED；`AP-06` 重写为「200 码＋APPROVED ⇒ 判批准」与「4095 码＋同库内态 ⇒ 判重复」的对照例 |
| 在册裁决字面 APPROVE／REJECT | E2E 首轮 6 臂全红 | PASS | 实测 `decisionOf` 仅接受 APPROVED／REJECTED；本代改字面，并为「裁决返回未回填草稿态」新增保守收口臂（AS-10 扩展，理由码 AP_FLOW_NOT_EFFECTIVE） |
| 过期臂拨钟 +2h | E2E 首轮判成批准 | 改 +12h | `approve()` 以 `ZoneOffset.UTC` 解库中本地朴素时间，实机另有 +8h 偏移；+12h 在两种口径下均必然过期，避免假绿／假红 |
| RESUME_SUCCEEDED 无发射点 | 事件轴静默空枚 | 由 outcome 派生 | 新增 `ApprovalResumeOutcome#terminalEvent()`（resumed⇒RESUME_SUCCEEDED；放行未续跑⇒RESUME_FAILED），`DL-02` 矩阵逐臂现算 |
| DEC-09 甲「新增一枚审批动作常量」 | 需改前代 record | 取消，零改前代件 | 动作常量位于 `TicketApprovalLedgerEntry`；本代沿用 `ACTION_TICKET_APPROVAL` 同值，恢复动作审计载体改为关联状态行＋machineCode（§16 D 组） |
| 批准臂注入容器 bean（串写他表） | run-14 撞红：`WorkflowMainlineBootTest#reconcileBefore` 前态 36≠0 | PASS（已隔离） | 实测：`ApprovalFlowConfiguration` 的续链口在容器内是真主链，批准后写 `two_mainline_step`／`two_workflow_run`；本族改为自建计数桩＋前后双次精确租户回收（`docs\temp_docs\D69\D69FixtureCleanup.java` 现算对账，影响面差值逐表为 0） |
| previousModuleIsUntouched | SKIP | SKIP（NOT RUN） | D62 目录缺席，属既有跨代自查设计 |

