# D68 测试报告（失败分支、重试与终止）

> 本件由 `docs\temp_docs\D68\D68TestReport.ps1` 现算生成：数据源为本次全量运行的 `target\surefire-reports\TEST-*.xml`，逐件解析 tests／failures／errors／skipped／time 与 testcase 名，零手抄。
> 原始日志：`logs\D68\D68-run-16-full-final.log`（221420 字节，Total time 01:40 min）

## 1. 总口径

| 指标 | 值 | 统计口径 |
|---|---|---|
| 测试类数 | 57 | surefire 报告件数（一个 XML＝一个测试类） |
| 用例总数 | 711 | 各 XML 的 tests 属性求和 |
| 失败 | 0 | failures 求和 |
| 错误 | 0 | errors 求和 |
| 跳过 | 1 | skipped 求和 |
| 用例耗时合计 | 59.9s | 各 XML 的 time 属性求和（不含 JVM 启动与编译） |
| 本代新增族用例 | 111 | 恢复层 8 个测试类（见第 2 节） |
| 既有族用例 | 600 | 其余 49 个测试类 |

**结论**：`mvn -o -B test`（`D68_BOOT_RUN=true`）＝ **BUILD SUCCESS／PASS**。用例总数由基线 598 增至 711（+113，统计口径：surefire tests 求和；基线值取 run-1 日志）。

## 2. 本代恢复层各族明细

| 测试类 | 用例数 | F | E | 跳过 | 耗时(s) | 覆盖点 |
|---|---|---|---|---|---|---|
| FailureSourceMappingTest | 27 | 0 | 0 | 0 | 0.04 | 四源分区闭合（18 枚码无重叠全覆盖）、码到失败种类映射 3 枚、assertPartitioned 自证 |
| LoopGuardTest | 11 | 0 | 0 | 0 | 0.022 | 链上界乘算口径、允许 run 数与越限判据差一格、WFC-＋32hex 形态、天花板 64 与 cap 域、maxSteps 假旋钮外显 |
| RecoveryPolicyTableTest | 32 | 0 | 0 | 0 | 0.047 | 五闸逐闸证伪＋在册 8×18＝144 格全量（RETRY_REDRIVE 命中 0 格的本代实现结论） |
| FaultInjectionMatrixTest | 10 | 0 | 0 | 0 | 0.031 | 注入四类故障后的重驱次数、入账行数、终止理由与达上限即终止（无无限循环） |
| ChainAttemptLedgerTest | 12 | 0 | 0 | 0 | 0.039 | 入账闸（越限／跳号／改写）、同号同结论幂等返 0、内存臂与库臂判据逐条同构 |
| RecoveryStructureTest | 11 | 0 | 0 | 0 | 0.064 | 新增面收口、既有枚举零扩枚、零原文落库、对外响应零泄漏、入口唯一接线与装配面 |
| RecoveryDeliverablesTest | 2 | 0 | 0 | 0 | 0.015 | 当日交付物现算：恢复策略表（144 格）与故障分支图（graph TD）＋图形自校 |
| RecoveryBootTest | 6 | 0 | 0 | 0 | 4.427 | 真容器：Mapper 装配、14 列列轴三口径、唯一键真冲突幂等、越限不落库、入口私字段接线、夹具清理与零串表 |

### 2.1 用例名册（现取自 XML 的 testcase name）

- **FailureSourceMappingTest**（27 例）：seqIsContiguousInDeclarationOrder、selfProofDoesNotThrow、unionCoversEveryCode、nonTransientFamiliesStayOutsideTransientKindTable、declaredStagesAreTerminal、partitionsArePairwiseDisjoint、nullCodeHasNoSource、perSourceCountsMatchAuthorityFamilies、widthIsFour、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[1]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[2]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[3]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[4]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[5]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[6]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[7]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[8]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[9]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[10]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[11]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[12]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[13]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[14]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[15]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[16]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[17]、everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode)[18]
- **LoopGuardTest**（11 例）：maxStepsDoesNotDriveChainBound、chainStepUpperBoundIsDerived、nodeCountComesFromGraph、exhaustedPredicateAgreesWithAssertion、capRangeIsClosed、attemptCeilingTripsExactlyPastTheLimit、chainIdFormIsEnforced、pathProjectionIsNamesOnly、engineCapIsGraphNotConfig、guardIsPureFunctionShape、chainDeadlineIsMultipleOfRunDeadline
- **RecoveryPolicyTableTest**（32 例）：chainBudgetTerminatesAsExpired、matrixProjectionOnlyTightens、emptyEvidenceClosesWithAnswer、productionContractsNeverAuthorizeRedrive、policyAssemblyGuards、noFailureClosesWithoutRedrive、unmappedCodeBlocks、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[1]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[2]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[3]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[4]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[5]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[6]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[7]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[8]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[9]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[10]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[11]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[12]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[13]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[14]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[15]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[16]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[17]、everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode)[18]、attemptCapTerminates、syntheticContractAllowsRedrive、missingContractRowThrows、writePrefixBlocks、businessConflictDefersToHuman、declarationGatePrecedesCapGate、nonReplayableNodeBlocks
- **FaultInjectionMatrixTest**（10 例）：nullResultIsRejected、outcomeGuardsAreLive、emptyEvidenceIsNotRetried、ledgerRowsEqualRunCount、controllerAssemblyGuards、businessConflictDefers、healthyChainRunsOnce、chainBudgetExhaustedExpires、persistentFailureStopsAtCap、redriveOnTransientFailure
- **ChainAttemptLedgerTest**（12 例）：identicalReplayIsIdempotent、runCapIsEnforcedOnAppend、noFailureRowUsesEmptyPlaceholder、mybatisArmValidatesBeforeReachingDatabase、appendAcceptsWellFormedRow、readSideOnEmptyAndOrdering、gapIsRejected、numericAndTimeGates、sameAttemptDifferentConclusionIsRejected、bothArmsAgreeOnAcceptance、identityAndShapeGates、unknownCodesAreRejected
- **RecoveryStructureTest**（11 例）：engineAndMainlineCarryNoRecoveryWiring、entryWiringIsSinglePointAndFallbackSafe、newEnumsAreSelfConsistent、recoveryVocabularyStaysOutOfExternalSurface、noCrossGenerationResidue、configurationWiringHasNoSecondKnob、mapperIsZeroMethodButAnnotated、existingEnumsCarryNoNewConstants、ddlIsSingleIdempotentCreate、newSurfaceIsConfinedToFailurePackage、poShapeIsLocked
- **RecoveryDeliverablesTest**（2 例）：recoveryStrategyTable、faultBranchGraph
- **RecoveryBootTest**（6 例）：rb04_unique_key_replay_is_idempotent、rb06_entry_wiring_is_live_in_container、rb01_container_wiring、rb03_append_two_attempts_and_read_back、rb02_column_axis_three_calibers、rb05_over_cap_row_never_reaches_database

## 3. 跳过与未执行（NOT RUN）

| 类 | 跳过数 | 用例名 |
|---|---|---|
| McpGenerationHygieneTest | 1 | previousModuleIsUntouched（） |

- 本轮未置真的门禁位（**NOT RUN**，不等于通过）：`d68.e2e.run`／`d68.e2e.drill`／`d68.mcp.subprocess.run` 三枚系统属性，对应真机端到端臂与 MCP 子进程臂；基线 run-1 同样未执行，不构成回退。
- 「生产放行重驱」是 NOT RUN 的一个特例：机制可达性已由合成契约穷举证明（`RecoveryDeliverablesTest` 第 4 节），在册契约下 144 格零重驱（`RecoveryPolicyTableTest#RP-05`），因此本轮不存在可执行的生产放行用例，也不得以合成结果冒充生产结论。
- 唯一 skip 的成因（现扫 XML）：`previousModuleIsUntouched` 以 `Assumptions` 在前代模块目录缺席时跳过，属既有跨代自查设计，非本代引入。
- **跨轮状态依赖（登记，非本代缺陷）**：`McpGenerationHygieneTest#frameArtifactsAreCleanIfPresent`（G7）在基线 run-1 为 skip、本轮为 PASS——它假设 `docs\evidence\D68\demo\frames` 存在，而该目录由 boot 臂在上一轮运行中生成且不清理。首轮 skip、后续轮 PASS 是可复现现象，§16 已登记。

## 4. 基线红项与本轮改闸对账

| 项 | 基线（run-1） | 本轮 | 依据 |
|---|---|---|---|
| McpGenerationHygieneTest 代际期望集缺 D67 | FAIL | PASS | 期望集改为 5 枚代次，差异计数改现算（639 全共有／67 差异＝19 纯注释＋29 仅导入面＋14 含真代码） |
| McpV5FreezeGuardTest 两枚缺 freeze-manifest | FAIL | PASS | 由 `D68FreezeManifest.ps1` 现算生成 `evidence\D68\freeze\freeze-manifest.json`（六轴全现算） |
| ML-10-01／RES-06 入口字段闸 | 未触发（基线无恢复位） | PASS（口径变更） | F8 接线新增第五枚协作者，上限 4→5 并钉住新增位类型；属本代授权改动，§16 偏差登记 |
| DEC-16 乙 L2（派发投影行零原文） | NOT RUN（R2 无该断言） | PASS | 新增 `RouteEntryDispatcherTest#RE-5-04`：投影 14 列逐列不含请求文本片段，长度以 `input_chars` 整数承载 |
| DEC-16 乙 L3（EntryResult 结论位非空） | NOT RUN（R2 无负向用例） | PASS | 新增 `RouteEntryDispatcherTest#RE-6-07`：decision／outcome 缺失必抛 NPE 且消息可定位，调用数 2／-1 必抛 `RT_ENTRY_CALLS_ARITHMETIC` |

