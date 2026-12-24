# D71 测试报告（工作流评测集与业务成功标准）

> 本件由 `docs\temp_docs\D71\D71TestReport.ps1` 现算生成：数据源为本次全量运行的 `target\surefire-reports\TEST-*.xml` 与 `docs\evidence\D71\**` 证据件，逐件解析，零手抄。
> 批次 ID：**D71-F5-final**（来源 `$env:D71_BATCH_ID`，未注入即如实标 UNKNOWN，禁默认成上一轮值）
> 原始日志：`logs\D71\D71-run-12-f5-round3.log`（244674 字节，2026-12-24 18:09:06）
> 门控：`D71_BOOT_RUN=true

## 1. 总口径

| 指标 | 值 | 统计口径 |
|---|---|---|
| 测试类数 | 77 | surefire 报告件数（一个 XML＝一个测试类） |
| 用例总数 | 936 | 各 XML 的 tests 属性求和 |
| 失败 | 0 | failures 求和 |
| 错误 | 0 | errors 求和 |
| 跳过 | 1 | skipped 求和 |
| 用例耗时合计 | 82.68s | 各 XML 的 time 属性求和（不含 JVM 启动与编译） |
| 本代 workflow/eval 五族 | 65 | 5 个测试类（EV／EP／ES 无库，ED 交付物，EB 真库） |
| 本轮涉及的在册族 | 27 | 3 个测试类（MCP hygiene／freeze／DR 族） |
| 其余既有族用例 | 844 | 69 个测试类（骨架基线 871 例／72 类） |

**结论**：`mvn -o -B test`（`D71_BOOT_RUN=true`／`D71_BATCH_ID=D71-F5-final`）＝ **BUILD SUCCESS／PASS**。
用例总数轨迹：骨架基线 871 例／72 类 → 本轮 936 例／77 类（+65 例／+5 类）。统计口径：surefire XML 的 tests 求和与件数，基线值取自 `logs\D71\D71-run-2-baseline-probe.log`

## 2. 族明细（本代五族 + 本轮涉及的在册族）

| 测试类 | 归属 | 用例数 | F | E | 跳过 | 耗时(s) | 覆盖点 |
|---|---|---|---|---|---|---|---|
| EvalCaseContractTest | 本代新增 | 17 | 0 | 0 | 0 | 0.15 | EV 族（无库）：单源装载与行数对账、装载幂等、标识封闭集、strict 负向（真数据集首行＋单点变异→生产解析器拒绝，覆盖未知字段／缺必填／未知枚举／越界数值／自相矛盾证据／空匹配词／标识形态／空话术／坏 JSON／路由轴三处内在矛盾／类别-轴必需与多余约束／判据缺核心与重复与错配）、自校数字现算（分桶合计＝例数、判据合计＝逐例求和）、不可变性 |
| EvalReplayRunnerTest | 本代新增 | 20 | 0 | 0 | 0 | 0.175 | EP 族（无库）：整轮口径（已执行＝例数、零阻塞、断言数不吞、无 FAIL）、六类分臂各证一件事（正常支四分支齐且证据真命中、澄清支零派发零命中、无证据支受控 SUCCEEDED 且禁重驱、权限支四道闸各有拒绝码落点且一律 FAILED、工具错误支首轮可重驱→第二轮上限终止、审批支驳回落 CANCELLED 且理由码前缀在册）、边界臂（同话术不同主体、draftRequested 强制草稿支、恢复源取值全在册）、覆盖臂（声明终态集＝观测终态集、四分支×放行/拒绝矩阵、轴键单源）、否证臂 EP-5a..5e（预期逐处改错→判据必红→整例 FAIL→结果自校抛 WF_EVAL_RESULT_INCOHERENT） |
| EvalStructureTest | 本代新增 | 12 | 0 | 0 | 0 | 0.228 | ES 族（形制闸，读文件＋反射）：包件与在册清单全等、零第四枚判定枚举、零打分阈值复刻且反向要求五面在册判定件真被引用、零模型零桩、数据集副本数＝1 且路径字面全仓仅 1 次、文件形制（无 BOM／无替换字符／LF／行数＝例数）、零 DDL 零裸表名、零新失败码、零新依据码、零裸散列、零 e2e 引用与枚数未变、零 pom／零新增 yml、零启动钩子零调度 |
| EvalDeliverablesTest | 本代新增 | 7 | 0 | 0 | 0 | 0.064 | ED 族（当日两件交付物现算＋回读自校，@Order 强制先生成后回读同件）：数据集件（规模口径／路由表／样例册／判据册／覆盖度分桶／复算命令）与首轮结果件（逐例观测轴／误分类清单／否证臂／与在册判定面对账／未验证项）两件互相对账、章节齐备、跨代禁写（路径必须含 D71，禁出现前代目录） |
| EvalReplayBootTest | 本代新增 | 9 | 0 | 0 | 0 | 4.283 | EB 族（真容器真库，D71_BOOT_RUN 门控）：bean 装配与数据集 24 例声明终态 7 个、基线表集合、逐声明终态 insert＋advanceCas 真达并回读（寻路全部走 WorkflowStateTransitions／WorkflowDefinition 在册邻接，禁自建边表）、终态行再推进被拒、两笔异目标／同目标并发各恰一笔生效、表集合与其余表行数对账、零新表、按 run 精确清理且残留 0 |
| McpGenerationHygieneTest | 在册（本轮改动或收口） | 9 | 0 | 0 | 1 | 1.391 | 在册件，本轮按 DEC-09 甲 最小改动：臂 2 注释段代际口径与期望代际集（R-1 收口），断言消息改本代现算口径 |
| McpV5FreezeGuardTest | 在册（本轮改动或收口） | 13 | 0 | 0 | 0 | 0.091 | 在册件，零改动；本轮由现算重建 docs/evidence/D71/freeze/freeze-manifest.json 收口 R-2／R-3（DEC-10 甲） |
| ApprovalResumeDeliverablesTest | 在册（本轮改动或收口） | 5 | 0 | 0 | 0 | 0.067 | 在册件，零改动；DR-04（R-4）需同批次连跑两轮自洽，本轮终轮即按 D71-F5-final 连跑两遍 |
| 合计 | — | 92 | 0 | 0 | 1 | 6.45 | 统计口径：8 件 XML 求和 |

### 2.1 本代五族用例名册（现取自 XML 的 testcase name）

- **EvalCaseContractTest**（17 例，报告写入时刻 2026-12-24 18:08:02）：finalStatesAreRegisteredAndReachable、auditNumbersAreComputedNotDeclared、datasetIsSingleSourceAndFullyLoadable、missingRequiredFieldRejected、evidenceAxisBoundsRejected、criterionCoverageIsReal、routeAxisInternalContradictionRejected、loadedObjectsAreImmutable、criteriaAxisGuardsFire、categoryAxisConstraintsFire、idsAreClosedAndUnique、blankMessageAndNullAxesAreLegal、fiveReplayScenariosAreCovered、identityAndSyntaxGuardsFire、unknownEnumValuesRejected、unknownTopFieldRejected、loadingIsIdempotent
- **EvalReplayRunnerTest**（20 例，报告写入时刻 2026-12-24 18:08:07）：finalStateCoverageIsTwoWayEqual、assertionCountMatchesDatasetDeclarations、wrongRouteExpectationFails、wrongEvidenceAndFinalStateFail、branchVerdictMatrixIsCovered、wholeRoundExecutedWithoutBlocking、permissionDeniedArmIsIntercepted、axisKeysAreSingleSourced、failureSourceMappingIsInRegister、sameUtteranceDifferentPrincipalChangesVerdict、firstRoundHasNoFailure、normalArmRoutesAndHitsEvidence、judgeFaceThrowBecomesBlocked、lowConfidenceArmNeverDispatches、approvalArmKeepsReasonAndAxis、draftFlagDrivesBranch、wrongFailureAxisFails、noEvidenceArmClosesControlled、wrongDispatchAndRationaleFail、toolErrorArmIsBounded
- **EvalStructureTest**（12 例，报告写入时刻 2026-12-24 18:08:07）：noNewCodes、zeroSchemaTouch、noSecondAuthorityEnum、noBareDigestLiterals、noModelOrStubWiring、datasetFileShape、packageFilesMatchRegister、noBuildOrConfigChange、e2eFrozenSurfaceUntouched、datasetIsSingleCopyAndConstantPath、noStartupHookOrScheduling、noReimplementedScoring
- **EvalDeliverablesTest**（7 例，报告写入时刻 2026-12-24 18:08:03）：writeDatasetArtifact、readBackDataset、writeVerifyArtifact、readBackVerify、twoArtifactsReconcile、deliverablesComplete、noCrossGenerationWrite
- **EvalReplayBootTest**（9 例，报告写入时刻 2026-12-24 18:08:07）：contextWiresSingleStatePort、snapshotTables、declaredStatesAreTrulyReachable、terminalRowRejectsFurtherAdvance、casConflictAdmitsExactlyOne、concurrentSameStateAdmitsExactlyOne、datasetStatesMatchReachableStates、corpusAuthorityIsSameSource、noNewTableAppears

### 2.2 同轮次序对账（自指项如实标注）

- 本类内完成时刻：ED 族 2026-12-24 18:08:03，EB 族 2026-12-24 18:08:07 → ED 族先于 EB 族完成；ED 只读数据集与回放面（不依赖 EB 证据件），批次互不覆盖
- DR 族完成时刻 2026-12-24 18:07:56，EB 族 2026-12-24 18:08:07（DR 与 EB 无判据依赖，仅列作同轮次序留痕）
- 口径：surefire 报告时间戳取 XML 文件写入时刻，属同一 JVM 批次内的类完成次序；跨批次比较一律无效。

## 3. 证据件批次对账

| 证据件 | 字节 | 行数 | 件内批次标识 | 与本轮批次一致 |
|---|---|---|---|---|
| `verify/test-report.md` | 13466 | 125 | `本件自身（写入时刻取本轮批次 D71-F5-final；表体扫描在此之前，显示的是上一版值）` | 自指（禁自评通过） |
| `verify/workflow-eval-first-round.md` | 7240 | 78 | `D71-F5-final` | 是 |
| `verify/case-inventory.md` | 3782 | 59 | `D71-F5-final` | 是 |
| `verify/e2e-approval.md` | 3035 | 43 | `D71-F5-final` | 是 |
| `dataset/workflow-eval-dataset.md` | 12840 | 150 | `D71-F5-final` | 是 |
| `db/boot-eval-replay.md` | 2486 | 31 | `D71-F5-final` | 是 |
| `db/boot-execution-recovery.md` | 2736 | 29 | `D71-F5-final` | 是 |
| `db/boot-resume-reliability.md` | 6703 | 62 | `D71-F5-final` | 是 |
| `db/boot-mainline-step.md` | 4355 | 43 | `UNKNOWN（件内无批次标识）` | 否（不可归属） |
| `db/boot-route-decision.md` | 3877 | 37 | `UNKNOWN（件内无批次标识）` | 否（不可归属） |
| `db/migration-config.md` | 5689 | 50 | `D71-F5-final` | 是 |
| `freeze/freeze-manifest.json` | 6169 | 46 | `UNKNOWN（件内无批次标识）` | 否（不可归属） |

- 口径：本代让现算证据件（EB／ED 两件产物 + 在册 DR/DL 族产物）都带批次标识；未注入即写 UNKNOWN，禁回填。

## 4. 跳过与未执行（NOT RUN）

| 类 | 跳过数 | 用例名 |
|---|---|---|
| McpGenerationHygieneTest | 1 | previousModuleIsUntouched（） |

- 真模型链路评测（LLM 参与的路由与收口）= **NOT RUN**（DEC-04 甲：本代评测面为静态判定复算，零 LLM 调用，故不存在模型波动臂）。
- 跨进程重启后的评测重放 = **NOT RUN**（本代评测面为无状态纯函数，重启等价性在 D70 已证；本轮仅证容器内装配与真库终态可达）。
- `d71.e2e.run`／`d71.e2e.drill`／`d71.mcp.subprocess.run` 三枚在册属性 = 本轮未置真（pom 默认 false，需 `-D` 显式授权）。
- Git 侧：本轮 **不 commit、不 push**（DEC-12 甲）⇒ 提交号与跨代 compare 链接 = NOT RUN，不产出、不推演。

## 5. 本轮基线红项收口与实测纠偏

| 项 | 起点口径 | 本轮实测结论 | 依据 |
|---|---|---|---|
| R-1 `McpGenerationHygieneTest` 期望代际集 | 缺 D70／D71（骨架自 D70 迁移未回改） | 补入本代口径后 PASS | run-2 FAIL → 本轮 PASS（见 §2 族明细） |
| R-2／R-3 `McpV5FreezeGuardTest:73/:147` | 缺 `docs/evidence/D71/freeze/freeze-manifest.json` | 由 D70 件重锚现算重建 | `freeze/freeze-manifest.json`；run-2 报 `缺清单文件` |
| R-4 `ApprovalResumeDeliverablesTest:476` DR-04 | 首轮门开但 boot 证据批次不可归属 → NOT RUN | 同批次连跑两轮后自洽 | 本轮 §2.2 同轮次序对账 |
| 收口态预期怎么定 | 直觉按「路由结论→唯一终态」单映射 | 否证：工具错误→FAILED 与路由 ANSWER 会成假矛盾；在册权威是分级允许域（恢复轴＝`RecoveryDisposition` 四值并集∪EXPIRED，审批轴＝`stateFrom`∪`legalSuccessors`，无轴＝路由映射集） | `EvalReplayRunner#expectedClosingStates` 注释 + 取地探针实测 |
| `expectedClosingState == disposition.closingState()` 自检 | 直觉应当相等 | 否证：在册 `RecoveryPolicy` 在预算闸给 `TERMINATE`+`EXPIRED`，与路由侧 FAILED 不等 ⇒ 自检被诱导判错，已删该条，只保留「重驱位」对账 | `WorkflowEvalSuite.audit()` 在册注释 |
| 观测终态取唯一值 | 直觉 `Set.iterator().next()` 够用 | 否证：同一输入跨进程顺序不稳会随机误判 ⇒ 改确定性 `routePrimaryState()`（按在册枚举声明序取首元素） | `EvalReplayRunner#routePrimaryState` 注释 |
| 数据集要不要多份（测试资源＋证据目录各一份） | 直觉方便对照 | 否证：双源必然漂移，"改了一处另一处仍绿"是最隐蔽的失效模式 ⇒ 全仓仅 1 份，`parseLines(String)` 为唯一解析入口，ES 族按路径字面出现次数钉死 | ES 族数据集副本数断言 |

## 6. 证据目录与本轮改动面（现扫，禁手抄）

docs/evidence/D71 件数 88，字节合计 174646。
本代 main 件 14 个／119849 字节，test 件 5 个／125098 字节，数据集 27138 字节（统计口径：目录内文件实扫；在册件改动另列）

| 件 | 字节 | 行数 |
|---|---|---|
| `EvalApprovalStep.java` | 6718 | 130 |
| `EvalCategory.java` | 5799 | 137 |
| `EvalCorpus.java` | 4736 | 119 |
| `EvalCriterion.java` | 5896 | 142 |
| `EvalEvidenceSpec.java` | 5465 | 115 |
| `EvalIds.java` | 3735 | 90 |
| `EvalRecoveryStep.java` | 6920 | 131 |
| `EvalReplayResult.java` | 5872 | 141 |
| `EvalReplayRunner.java` | 23864 | 422 |
| `EvalTurnInput.java` | 2515 | 54 |
| `EvalVerdict.java` | 2132 | 55 |
| `WorkflowEvalCase.java` | 9769 | 180 |
| `WorkflowEvalRound.java` | 9717 | 227 |
| `WorkflowEvalSuite.java` | 26711 | 565 |
| `EvalCaseContractTest.java` | 18318 | 342 |
| `EvalDeliverablesTest.java` | 32931 | 503 |
| `EvalReplayBootTest.java` | 31760 | 636 |
| `EvalReplayRunnerTest.java` | 25647 | 482 |
| `EvalStructureTest.java` | 16442 | 334 |
| `McpGenerationHygieneTest.java`（在册件） | 19823 | 338 |
| `ApprovalResumeDeliverablesTest.java`（在册件） | 50728 | 743 |

- 未提交（DEC-12 甲）：以上均为工作区状态，`git status` 差异面见结项汇报 §2。

