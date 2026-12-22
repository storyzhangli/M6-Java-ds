# D69 R2 测试报告（审批前置校验、恢复可靠性与异常收口）

> 本件由 `docs\temp_docs\D69\D69R2TestReport.ps1` 现算生成：数据源为本次全量运行的 `target\surefire-reports\TEST-*.xml` 与 `docs\evidence\D69\**` 证据件，逐件解析，零手抄。
> 批次 ID：**D69-R2-F4**（来源 `$env:D69_BATCH_ID`，未注入即如实标 UNKNOWN，禁默认成上一轮值）
> 原始日志：`logs\D69\D69R2-run-34-full-final.log`（232103 字节，2026-12-22 20:11:56）
> R1 终轮报告（64 类／766 例）已随 commit `f5a112f` 留档，本件为 R2 终轮重算，口径不混用。

## 1. 总口径

| 指标 | 值 | 统计口径 |
|---|---|---|
| 测试类数 | 67 | surefire 报告件数（一个 XML＝一个测试类） |
| 用例总数 | 805 | 各 XML 的 tests 属性求和 |
| 失败 | 0 | failures 求和 |
| 错误 | 0 | errors 求和 |
| 跳过 | 1 | skipped 求和 |
| 用例耗时合计 | 64.05s | 各 XML 的 time 属性求和（不含 JVM 启动与编译） |
| 审批域用例合计 | 94 | R1 七族 65 + R2 三族 29（共 10 个测试类） |
| 既有族用例 | 711 | 其余 57 个测试类（骨架基线 711 例／57 类） |

**结论**：`mvn -o -B test`（`D69_BOOT_RUN=true`／`D69_BATCH_ID=D69-R2-F4`）＝ **BUILD SUCCESS／PASS**。
用例总数轨迹：骨架基线 711 → R1 终轮 766（+55）→ R2 终轮 805（+39，统计口径：surefire tests 求和）。

## 2. 审批层各族明细（R1 七族 + R2 三族）

| 测试类 | 轮次 | 用例数 | F | E | 跳过 | 耗时(s) | 覆盖点 |
|---|---|---|---|---|---|---|---|
| ApprovalFlowEventTest | R1 | 6 | 0 | 0 | 0 | 0.01 | 事件轴封闭 8 枚、授权推进恰 2 枚、of() 严格解析、零 WorkflowRunState 引用（R1 在册，R2 未动） |
| ApprovalFlowPolicyTest | R1 | 21 | 0 | 0 | 0 | 0.034 | 判定四闸 + R2 前置八闸序逐闸证伪、reason 封闭集 16 枚（AP-13 由 13→16）、AP-16～AP-21 为 R2 新增写前闸臂（写前 8 道，过期刻意留写后） |
| ApprovalSuspensionServiceTest | R1 | 11 | 0 | 0 | 0 | 0.022 | 挂起核验零库写、批准／驳回关联轴各 2 笔、uk 竞态转重放、R2 三段序（前置拒→零调用）、AS-09b 非法态零写、AS-10 拆 argsValid 两臂 |
| ApprovalFlowStateAxisTest | R1 | 8 | 0 | 0 | 0 | 0.028 | 关联 runId 确定性、三笔事件键互异、非法 draftId 零写、CAS 判负显形、终态重放亦拒、approval 包件数钉 7（R2 未破） |
| ApprovalFlowPermissionTest | R1 | 10 | 0 | 0 | 0 | 0.108 | 真跑在册 AccessGuard#requireAdmin、越权／重复／过期／缺行四臂审批写调用数恒 0（R2 由「先写后补」改「写前即拒」）、批准臂恰 1 |
| ApprovalFlowDeliverablesTest | R1 | 3 | 0 | 0 | 0 | 0.122 | R1 交付物现算 + DL-03 门控真语义修正（门未开／批次不可归属一律 NOT RUN，取消「证据文件在＝PASS」路径） |
| ApprovalFlowBootTest | R1 | 6 | 0 | 0 | 0 | 3.594 | R1 真库六臂（批准／驳回／重复／越权／过期留痕／终态挂起行写前拒绝），续链口为计数桩，不声称真主链 |
| ApprovalResumeReliabilityTest | R2 | 16 | 0 | 0 | 0 | 0.042 | R2 P1-02 单元族 16 例：任务态封闭 5 枚 7 边、逐态不变量、taskKey 三轴闸、退避阶梯、认领/迁移双 CAS、租约回收、派发四原因、outbox 直通与事务两形 |
| ApprovalResumeReliabilityBootTest | R2 | 8 | 0 | 0 | 0 | 4.729 | R2 真库八臂 E2E-07～E2E-14：同事务落盘与回滚、真唯一键、并发 CAS 1/2、半开中断与租约回收、同键并发续链单次性、真跑 D66 主链、续链异常收口与补做、五形非法请求零审批行 |
| ApprovalResumeDeliverablesTest | R2 | 5 | 0 | 0 | 0 | 0.058 | R2 交付物现算 DR-01～DR-05：前置八闸序自源码抽取、状态机边集/退避/失败种映射现算、9 文件用例账、八臂判据（门控 + 批次归属四档）、风险台账可核对项现算 |
| 合计 | R1+R2 | 94 | 0 | 0 | 0 | 8.75 | 统计口径：10 件 XML 求和 |

### 2.1 用例名册（现取自 XML 的 testcase name）

- **ApprovalFlowEventTest**（6 例）：noNameCollisionWithExistingAxes、strictParsing、advancingSubset、widthAndOrder、zeroStateSemantics、seqIsContiguous
- **ApprovalFlowPolicyTest**（21 例）：freshnessComesFromCodeNotStoredAxis、permissionGatePrecedesIdempotencyGate、contextFormGates、duplicateApprovalDoesNotAdvanceStateAxis、alreadyDecidedAndKeyConflictAreDuplicates、priorDecisionPrecedesExpiryGate、approvedReleasesResume、reasonCodesAreClosedSet、contextAxisWidthAndDerivedBits、forbiddenZeroSideEffect、everyPreflightGateIsReachableWithOwnReason、preflightFormGates、invisibleDraftIsDenied、blankDraftAxisFallsBackToOtherAxes、preflightGateOrderIsFixed、notPausedFailsClosed、decisionCrossChecks、rejectedClosesKeepingReason、preflightPassesOnlyWhenEveryGateHolds、auditUnavailableAndUnknownDecision、expiredIsViewOnly
- **ApprovalSuspensionServiceTest**（11 例）：missingPausedRowIsNotSuspended、approvedResumeWritesAssociationAndContinues、terminalAssociationRowIsTrueReplay、alreadyDecidedAndNonAdminSuspension、expiredSuspensionIsViewOnly、suspensionVerifiedWithoutWrites、terminalPausedRowCannotBeResumed、wiringAndArgumentGates、concurrentResumeConvergesToOneRow、forbiddenApprovalHasNoSideEffect、rejectedClosesWithoutContinuation
- **ApprovalFlowStateAxisTest**（8 例）：noEnumExtensionInThisGeneration、sensitiveSummaryGateIsInherited、casLossFailsClosed、associationRunIdIsDeterministic、auditNodeGateIsInherited、terminalRowRejectsEverything、eventKeysAreDistinctAndValid、illegalDraftFormRejectedAtEntry
- **ApprovalFlowPermissionTest**（10 例）：missingRowArmExecutesNothing、duplicateArmExecutesNothing、mismatchedDraftAxisIsRejectedBeforeWrite、existingAdminGateRemainsTheAuthority、terminalPausedRowsAreRejectedBeforeWrite、expiredArmExecutesNothing、permissionAuthorityIsSingleSourced、approveAndRejectArmContrast、foreignTenantRowIsRejectedBeforeWrite、forbiddenArmExecutesNothing
- **ApprovalFlowDeliverablesTest**（3 例）：approvalStateGraphIsComputedFromInBookEdges、e2eCriteriaAreDerivedFromBootTestSource、auditMatrixIsComputedFromRealArms
- **ApprovalFlowBootTest**（6 例）：rejectedEndToEndKeepsReason、terminalPausedRowIsRejectedBeforeAnyApprovalWrite、unauthorizedApprovalHasNoTrace、expiredApprovalStaysPending、duplicateApprovalDoesNotDoubleWrite、approvedEndToEnd
- **ApprovalResumeReliabilityTest**（16 例）：foreignTenantTaskRowIsRefused、approvePersistsQueryableResumeTask、claimLossYieldsToConcurrentConsumer、interruptedProcessingRowIsReclaimedAndRetried、dueScanIgnoresNotYetDueAndSettledRows、taskKeyIsDeterministicAndInsertIdempotent、wiringGateRefusesHalfWiring、runtimeFailureIsRetriedWithBackoff、missingTaskRowIsVisible、blankContinuationBecomesPersistedFailure、illegalTaskTransitionsAreRefused、retryPolicyLadderIsMonotonicAndClosed、rejectClosesAxisWithoutResumeTask、priorDecisionBlocksBeforeWrite、repeatedConsumptionDoesNotReApprove、exhaustedAttemptsTerminateTask
- **ApprovalResumeReliabilityBootTest**（8 例）：approvalAndResumeTaskShareOneTransaction、concurrentDuplicateApprovalResumesExactlyOnce、continuationFailureIsRecordedWithoutRollingBackApproval、illegalRequestsLeaveNoApprovalRowAtAll、realUniqueKeyMakesDuplicateCommitIdempotent、containerBeanApprovesAndRunsRealMainline、concurrentClaimLetsExactlyOneWinnerThrough、staleLeaseIsReclaimedAndHalfOpenAxisGetsClosed
- **ApprovalResumeDeliverablesTest**（5 例）：preflightSequenceIsComputedFromSource、caseInventoryIsComputedPerFile、endToEndCriteriaRespectGateAndBatch、resumeReliabilityFlowIsComputed、riskRegisterIsPartlyComputed

## 3. 证据件批次对账（P2-01）

| 证据件 | 字节 | 行数 | 件内批次标识 | 与本轮批次一致 |
|---|---|---|---|---|
| `verify/test-report.md` | 12180 | 98 | `本件自身（写入时刻取本轮批次 D69-R2-F4；表体扫描发生在此之前，故显示上一版值 ）` | 自指（禁自评通过） |
| `verify/e2e-approval.md` | 3026 | 43 | `D69-R2-F4` | 是 |
| `verify/e2e-resume.md` | 2766 | 37 | `D69-R2-F4` | 是 |
| `verify/case-inventory.md` | 3783 | 59 | `D69-R2-F4` | 是 |
| `db/boot-approval-flow.md` | 4243 | 36 | `D69-R2-F4` | 是 |
| `db/boot-resume-reliability.md` | 6704 | 62 | `D69-R2-F4` | 是 |
| `architecture/approval-state-graph.md` | 3337 | 66 | `D69-R2-F4` | 是 |
| `architecture/preflight-sequence.md` | 3929 | 56 | `D69-R2-F4` | 是 |
| `architecture/resume-reliability.md` | 4608 | 86 | `D69-R2-F4` | 是 |
| `audit/approval-audit.md` | 3021 | 28 | `D69-R2-F4` | 是 |
| `risk/r2-risk-register.md` | 4435 | 37 | `D69-R2-F4` | 是 |
| `freeze/freeze-manifest.json` | 5386 | 46 | `UNKNOWN（件内无批次标识）` | 否（不可归属） |

- 口径：本代让<b>全部</b>现算证据件（boot 两件 + DL／DR 交付物件）都写一行「批次 ID」，值取自 `$env:D69_BATCH_ID`；未注入即写 UNKNOWN，禁回填为 true 或沿用上一轮值。本件（测试报告）自指行标注为「自指」，不让脚本给自己发绿灯。
- 计数桩与真主链分开统计：R1 六臂续链口为计数桩（真主链 0/6）；R2 八臂中仅 E2E-12 真跑 D66 主链（真主链 1/8），其余七臂仍为桩或只读注入。

## 4. 跳过与未执行（NOT RUN）

| 类 | 跳过数 | 用例名 |
|---|---|---|
| McpGenerationHygieneTest | 1 | previousModuleIsUntouched（） |

- 本轮未置真的门禁位（**NOT RUN**，不等于通过）：`d69.e2e.run`／`d69.e2e.drill`／`d69.mcp.subprocess.run` 三枚属性（pom 默认 false，需 `-D` 显式授权）。
- Git 侧（用户裁决 Q2＝丙，本轮不提交）：R2 commit SHA 与 R1→R2 compare 链接 = **NOT RUN**，不产出、不推演。
- 新表启动期初始化 = **NOT RUN**（`two_approval_resume_task` 由一次性执行器建出，未接入 sql.init；见风险台账 R2-RISK-04）。
- 跨进程 kill -9 恢复 = **NOT_VERIFIED**（以 SQL 回拨 `claimed_at` 等价构造）。

## 5. R2 实测纠偏与基线红项对账

| 项 | 起点口径 | R2 实测结论 | 依据 |
|---|---|---|---|
| 任务书「优先复用现有恢复机制」 | 假定 `two_workflow_recovery` 可承载待办任务 | 否证：该表 14 列、只追加、无 status／version／claim，无法承载五态任务 | 扫描轮库面实查；改为 Q1＝甲 新建 `two_approval_resume_task`（零 ALTER 既有表） |
| `ApprovalResumeOutbox` 的 `@Transactional` | 假定声明式事务生效 | 否证：该件由 `new` 构造、非 Spring bean、无代理，事务根本不生效 | 改为显式注入 `TransactionOperations`（E2E-07B 真回滚为证） |
| 撞 `uk_two_workflow_state_run` 一律当重放 | R1 形制 | 改为读回分流：终态＝真重放（仍补跑续链）／CREATED、RUNNING＝半开补写／读不到＝抛可重试瞬时冲突 | E2E-10 半开形留痕、AR 族在册断言 |
| 前置校验与写入的次序 | R1「先写后靠唯一键补」 | R2 八道写前闸，非法态／越权／重复／关联不匹配四形审批写调用数 = 0 | AP-16～AP-21、AS-09b、E2E-14（非法三形审批行／任务行均 0） |
| 续链行的租户归属 | 预期＝请求租户 | 实测＝owner 串（`AccessGuard` 缺位时 `WorkflowMainline` 以 owner 构造最小身份视图） | E2E-12 留痕；本族改按 runId 精确回收；不改 D66 行为，登记 R2-RISK-03 |
| DL-03 门控语义 | 证据文件存在即 PASS（缺陷） | 门未开／批次不可归属一律 NOT RUN | R2 源码改造 + DR-04 四档判据 |
| `ResumeTaskStatus.EDGE_WIDTH` | 6 | 7（合法边实为 7 条） | `edges()` 现算 + 封闭集自证 |
| 「最后一次尝试正在跑」的不变量 | `attemptNo >= max` 即抛 | 改 `attemptNo > max` 抛溢出，仅 `FAILED && attemptNo >= max` 抛无界重试 | AR 族重跑验证（原形制误杀 PROCESSING） |
| McpGenerationHygieneTest 代际期望集 | 缺 D68 | PASS（沿用 R1 修正） | 期望集 6 枚代次 D64..D69 |
| previousModuleIsUntouched | SKIP | SKIP（NOT RUN） | D62 目录缺席，既有跨代自查设计 |

