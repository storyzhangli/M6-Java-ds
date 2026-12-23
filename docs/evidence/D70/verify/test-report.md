# D70 测试报告（执行记录与持久化状态）

> 本件由 `docs\temp_docs\D70\D70TestReport.ps1` 现算生成：数据源为本次全量运行的 `target\surefire-reports\TEST-*.xml` 与 `docs\evidence\D70\**` 证据件，逐件解析，零手抄。
> 批次 ID：**D70-F5-final**（来源 `$env:D70_BATCH_ID`，未注入即如实标 UNKNOWN，禁默认成上一轮值）
> 原始日志：`logs\D70\D70-run-10-f5-full-2.log`（241108 字节，2026-12-23 18:47:32）
> 门控：`D70_BOOT_RUN=true

## 1. 总口径

| 指标 | 值 | 统计口径 |
|---|---|---|
| 测试类数 | 72 | surefire 报告件数（一个 XML＝一个测试类） |
| 用例总数 | 871 | 各 XML 的 tests 属性求和 |
| 失败 | 0 | failures 求和 |
| 错误 | 0 | errors 求和 |
| 跳过 | 1 | skipped 求和 |
| 用例耗时合计 | 71.82s | 各 XML 的 time 属性求和（不含 JVM 启动与编译） |
| 本代 execution 五族 | 66 | 5 个测试类（ER／ES／EG 无库，EB 真库，EX 交付物） |
| 本轮涉及的在册族 | 27 | 3 个测试类（MCP  hygiene／freeze／DR 族） |
| 其余既有族用例 | 778 | 64 个测试类（骨架基线 805 例／67 类） |

**结论**：`mvn -o -B test`（`D70_BOOT_RUN=true`／`D70_BATCH_ID=D70-F5-final`）＝ **BUILD SUCCESS／PASS**。
用例总数轨迹：骨架基线 805 例／67 类 → 本轮 871 例／72 类（+66 例／+5 类）。统计口径：surefire XML 的 tests 求和与件数，基线值取自 `logs\D70\D70-run-1-baseline-boot.log`

## 2. 族明细（本代五族 + 本轮涉及的在册族）

| 测试类 | 归属 | 用例数 | F | E | 跳过 | 耗时(s) | 覆盖点 |
|---|---|---|---|---|---|---|---|
| ExecutionRecordTest | 本代新增 | 26 | 0 | 0 | 0 | 0.035 | ER 族：记录轴反射现算、不可变性（零 setter／私有构造／单一 of 入口）、判定序六格逐格证（含 1ms 边界与阈值归零臂）、末行现算（乱序入参）、三轨差异五类命中且不含标识轴、四组负向闸、两次装配同值 |
| ExecutionRecoveryServiceTest | 本代新增 | 13 | 0 | 0 | 0 | 0.019 | ES 族（内存假端口）：单行四类结局各一臂、CAS 判负不重试、版本前置闸让位、裸读缺行让位、终态行重放、节点不可解析跳过、非陈旧行零写、只读臂零写、库面故障原样上抛、脏数据装配期即拒、入参上下界与三处 null 构造拒绝 |
| ExecutionStructureTest | 本代新增 | 12 | 0 | 0 | 0 | 0.049 | EG 族（形制闸，读文件＋反射）：包件与在册清单全等、零 DDL／零裸表名、触达对象恰三轨 PO、零第二套正则、阈值单源（复用在册常量）、端口＝实现公开面、灰度缺键即关、代码体零启动钩子、主配置未预置键、结论件快照脱钩 |
| ExecutionRecoveryBootTest | 本代新增 | 11 | 0 | 0 | 0 | 3.624 | EB 族（真容器真库，D70_BOOT_RUN 门控）：bean 各恰 1 枚且阈值回读在册值、只读扫描前后 version 不变、两读径同判、新仓储实例重扫等价重启并收口、库面 EXPIRED＋version/step_seq 各 +1＋事件键过形态闸、第二轮零写、终态行单行重放零副作用、两线程同版本并发恰一枚生效且 version 只前移一版、两轮叠加等价一轮、零新表与三轨列数 16/14/15、夹具按租户精确清理且其余 two_ 表零漂移 |
| ExecutionDeliverablesTest | 本代新增 | 4 | 0 | 0 | 0 | 0.075 | EX 族（交付物现算＋自校）：①记录结构件（包件清单／轴→列映射含在册列注释／判定集）②恢复演示件（逐臂数字整段引自 EB 证据，跨批次即标 NOT RUN）③迁移配置件（零 DDL 现扫、灰度键、上线回滚、遗留项）④三件回读自校（字节、行数、无 CR、无 BOM、关键数字与反射同值） |
| McpGenerationHygieneTest | 在册（本轮改动或收口） | 9 | 0 | 0 | 1 | 1.192 | 在册件，本轮按 DEC-09 甲 最小改动：臂 2 注释段代际口径更新，期望代际集补 D69，两条断言消息改本代现算口径并修正引用件路径（F1 基线红 R-1） |
| McpV5FreezeGuardTest | 在册（本轮改动或收口） | 13 | 0 | 0 | 0 | 0.085 | 在册件，零改动；本轮由现算重建 docs/evidence/D70/freeze/freeze-manifest.json 收口 R-2／R-3（DEC-10 甲） |
| ApprovalResumeDeliverablesTest | 在册（本轮改动或收口） | 5 | 0 | 0 | 0 | 0.065 | 在册件，零改动；DR-04 首轮在门开但证据批次不可归属时判 NOT RUN（禁借历史绿灯），同批次连跑两轮后自洽 |
| 合计 | — | 93 | 0 | 0 | 1 | 5.14 | 统计口径：8 件 XML 求和 |

### 2.1 本代五族用例名册（现取自 XML 的 testcase name）

- **ExecutionRecordTest**（26 例，报告写入时刻 2026-12-23 18:46:35）：summaryAxisIsReadBack、driftWinsOverStale、driftNotesEmptyOnConsistentTriple、portSurfaceIsClosedAndReadOnly、rejectsBadIdentityAxes、everyAxisIsReadable、inFlightShape、lastStepIsMaxSeqNotLastInput、associationIncomplete、terminalWithoutSteps、nullStepListIsTreatedAsZeroRows、closureSummaryIsPolicyClean、clockAdvanceOnlyAffectsOpenRows、verdictSetIsClosed、terminalBeatsDrift、assemblyIsDeterministic、expiredEdgeExistsFromEveryOpenState、staleBoundary、outcomeCountsAreSelfConsistent、zeroThresholdDisablesStale、driftNotesCoverFiveAxes、outcomeRejectsIdentifierLeak、eventKeyIsSingleSourced、rejectsBrokenCasHandle、aggregateIsImmutable、rejectsBadInputs
- **ExecutionRecoveryServiceTest**（13 例，报告写入时刻 2026-12-23 18:46:39）：yieldedOnCasLossDoesNotRetry、terminalRowCountsAsReplay、rejectsBadScanArguments、versionPreGateYieldsInsteadOfForcing、closeResultIsClosedSet、brokenDataIsRefusedNotCounted、unknownDefectPropagates、observedAtComesFromInjectedClock、freshRowIsNeverWritten、absentRowYields、scanOnlyNeverWrites、unparsableNodeIsSkipped、closedPathWritesExactlyOnce
- **ExecutionStructureTest**（12 例，报告写入时刻 2026-12-23 18:46:39）：limitBoundsMatchRegisteredSurface、implSurfaceEqualsPort、verdictIsClosedSixValueSet、noStartupHookAnywhereInPackage、implNeverCallsWritePath、noSecondPatternAuthority、packageFilesMatchRegister、mainConfigLeavesSwitchAbsent、zeroNewTableAndOnlyRegisteredTables、outcomeSnapshotIsDetached、staleThresholdIsSingleSourced、graySwitchDefaultsToOff
- **ExecutionRecoveryBootTest**（11 例，报告写入时刻 2026-12-23 18:46:39）：beansAreWired、switchOriginIsTraceable、scanIsReadOnlyAndBucketsAreCorrect、pointReadMatchesScan、freshInstancesSeeSameUnfinishedSet、closedRowIsMachineCheckable、secondRoundIsNoOp、terminalRowReplayIsSideEffectFree、concurrentCloseWritesExactlyOnce、repeatedScanRoundIsSideEffectFree、noNewTableAndColumnAxesMatch
- **ExecutionDeliverablesTest**（4 例，报告写入时刻 2026-12-23 18:46:35）：generatesRecordStructure、generatesRecoveryDemonstration、generatesMigrationConfigNote、selfChecksThreeDeliverables

### 2.2 同轮次序对账（自指项如实标注）

- 本类内完成时刻：EX 族 2026-12-23 18:46:35，EB 族 2026-12-23 18:46:39 → EX 读取的 boot 证据件由上一轮同批次 EB 族写出（跨轮次仍同批次，可归属）
- 依据：交付物②首节自陈「证据源＝`db/boot-execution-recovery.md`／批次可归属＝true」，本表不另判，避免以时间戳推断覆盖件内自陈。
- DR 族完成时刻 2026-12-23 18:46:30，EB 族 2026-12-23 18:46:39（DR 与 EB 无判据依赖，仅列作同轮次序留痕）
- 口径：surefire 报告时间戳取 XML 文件写入时刻，属同一 JVM 批次内的类完成次序；跨批次比较一律无效。

## 3. 证据件批次对账

| 证据件 | 字节 | 行数 | 件内批次标识 | 与本轮批次一致 |
|---|---|---|---|---|
| `verify/test-report.md` | 12242 | 97 | `本件自身（写入时刻取本轮批次 D70-F5-final；表体扫描在此之前，显示的是上一版值）` | 自指（禁自评通过） |
| `verify/case-inventory.md` | 3782 | 59 | `D70-F5-final` | 是 |
| `verify/e2e-resume.md` | 2774 | 37 | `D70-F5-final` | 是 |
| `db/boot-execution-recovery.md` | 2736 | 29 | `D70-F5-final` | 是 |
| `db/boot-resume-reliability.md` | 6703 | 62 | `D70-F5-final` | 是 |
| `db/migration-config.md` | 5689 | 50 | `D70-F5-final` | 是 |
| `architecture/workflow-record-structure.md` | 9182 | 103 | `D70-F5-final` | 是 |
| `demo/recovery-demonstration.md` | 5599 | 60 | `D70-F5-final` | 是 |
| `contracts/recovery-strategy.md` | 19983 | 220 | `UNKNOWN（件内无批次标识）` | 否（不可归属） |
| `risk/r2-risk-register.md` | 4434 | 37 | `D70-F5-final` | 是 |
| `freeze/freeze-manifest.json` | 5649 | 46 | `UNKNOWN（件内无批次标识）` | 否（不可归属） |

- 口径：本代让现算证据件（EB／EX 两件 + freeze 清单 + 在册 DR/DL 族产物）都带批次标识；未注入即写 UNKNOWN，禁回填。`demo/frames/` 下在册帧件属 D69 链路演示，本代不重打批次，故不入本表。
- `docs/evidence/D70/` 全目录件数与字节（现扫，含在册帧件）：见 §6。

## 4. 跳过与未执行（NOT RUN）

| 类 | 跳过数 | 用例名 |
|---|---|---|
| McpGenerationHygieneTest | 1 | previousModuleIsUntouched（） |

- 真 JVM 重启臂 = **NOT RUN**（需容器重建门禁位，超出本轮 DEC-05 甲 授权范围；本轮以「新仓储实例重扫」等价，见 EB-3a）。
- 队列化恢复／定时扫描臂 = **NOT RUN**（DEC 未授权，本代零引入，结构上不存在该臂）。
- `d70.e2e.run`／`d70.e2e.drill`／`d70.mcp.subprocess.run` 三枚在册属性 = 本轮未置真（pom 默认 false，需 `-D` 显式授权）。
- Git 侧：本轮 **不 commit、不 push**（DEC-12 甲）⇒ 提交号与跨代 compare 链接 = NOT RUN，不产出、不推演。

## 5. 本轮基线红项收口与实测纠偏

| 项 | 起点口径 | 本轮实测结论 | 依据 |
|---|---|---|---|
| R-1 `McpGenerationHygieneTest:304` 期望代际集 | 缺 D69（骨架自 D69 迁移未回改） | 补入 `D69` 后 PASS；臂 2 注释段与断言消息同步改本代现算口径 | run-1 FAIL → run-2 PASS（22 例） |
| R-2／R-3 `McpV5FreezeGuardTest:73/:147` | 缺 `docs/evidence/D70/freeze/freeze-manifest.json` | 由 D69 件重锚现算重建（15 件六轴，pomDiffRows=3＝`<module>` 两侧各 1＋空行位移 1） | run-2 PASS；清单见 `freeze/freeze-manifest.json` |
| R-4 `ApprovalResumeDeliverablesTest:476` DR-04 | 首轮门开但 boot 证据批次不可归属 → NOT RUN | 同批次连跑两轮后自洽（第二轮读到第一轮 boot 件） | 本轮 §2.2 同轮次序对账 |
| 任务书「保存工作流实例／步骤状态／关联业务 ID／错误摘要」 | 直觉需新建执行记录表 | 否证：四项在 `two_workflow_state` 16 列上已逐轴有槽位，且 `idx_two_workflow_state_tenant` 已被只读探针 EXPLAIN 实测为 `Index range scan` ⇒ **零新表** | `docs/temp_docs/D70/D70-scan-02/03` 与 D70ExecutionSchemaProbe.java |
| 真缺的是什么 | 「没有持久化」 | 否证：缺的是**未完成扫描＋跨轨装配＋重启后的恢复编排**——`WorkflowStateRepository` 仅 4 法无扫描入口，main 树 17 处启动钩子无一在 `workflow/*` | 扫描轮源码实查 |
| 收口目标态选择 | 直觉 FAILED | 改 **EXPIRED**。硬依据：进 FAILED 必须携带 error_code（Recorder R5 闸），而 18 枚在册失败码无一可归因「陈旧未完成」；四枚非终态均有 EXPIRED 出边 | ER-6a 现扫矩阵边集 + WorkflowStateRecorder 在册闸 |
| `@ConditionalOnBean` 用于普通配置类 | 直觉可用 | 否证：装配顺序导致假阴性（`RecoveryConfiguration:32-36` 在册死路记录）⇒ 本代改 `ObjectProvider`＋`@ConditionalOnProperty` | EG-3a 代码体断言钉死不得复现 |
| `@Scheduled` 承载重启恢复 | 直觉自动重扫 | 否证：本仓相关键实值为 false，静默失效并制造假绿 ⇒ 恢复必须显式调用 | EG-3b 代码体零钩子断言 |
| 交付物里的 `verdict` 轴 | 与 `two_workflow_run.verdict` 同义 | 否证：本代 `ExecutionRecord.verdict` 是六值判定，与 D64 对外结论轴同名不同义 ⇒ 映射表已显式排除，禁互推 | EX-01 现扫映射 |

## 6. 证据目录与本轮改动面（现扫，禁手抄）

docs/evidence/D70 件数 85（其中 demo/frames 在册帧件 61），字节合计 150333；非帧件 24 件／122740 字节。
本代 main 件 7 个／61544 字节，test 件 5 个／145164 字节（统计口径：目录内文件实扫，不含在册件改动 1 个）

| 件 | 字节 | 行数 |
|---|---|---|
| `ExecutionRecord.java` | 18254 | 431 |
| `ExecutionRecordRepository.java` | 3677 | 73 |
| `ExecutionRecoveryConfiguration.java` | 6251 | 108 |
| `ExecutionRecoveryService.java` | 12132 | 232 |
| `ExecutionScanOutcome.java` | 7282 | 146 |
| `ExecutionVerdict.java` | 4797 | 87 |
| `MybatisExecutionRecordRepository.java` | 9151 | 188 |
| `ExecutionDeliverablesTest.java` | 43587 | 720 |
| `ExecutionRecordTest.java` | 29116 | 549 |
| `ExecutionRecoveryBootTest.java` | 33727 | 651 |
| `ExecutionRecoveryServiceTest.java` | 23933 | 503 |
| `ExecutionStructureTest.java` | 14801 | 292 |
| `McpGenerationHygieneTest.java`（在册件，本轮最小改动） | 19649 | 337 |

- 未提交（DEC-12 甲）：以上均为工作区状态，`git status` 差异面见结项汇报 §2。

