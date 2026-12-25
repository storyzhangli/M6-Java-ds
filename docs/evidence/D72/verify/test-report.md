# D72 测试报告（本代终轮现算件）

- 代际：`M6-Java-ds/D72`　子模块：`D72_AW_RAIR`　主题：可恢复性与幂等回归
- 生成件：`docs/temp_docs/D72/D72TestReport.ps1`（读 `target/surefire-reports` 现算，零手抄）
- Git HEAD：`71be35dad8652015256bbf0a70ee709ddfbd82e1`　工作区改动条目数（`git status --porcelain` 非空行）：5
- 统计口径：用例数＝`<testcase>` 节点枚数；报告文件数＝`TEST-*.xml` 枚数（含 `@Nested` 内部类独立件，故 ≥ `@Test` 类数）；`Skipped`＝JUnit assumption 中止，按 NOT RUN 计，不计通过也不计失败

## 1. 总量

| 轴 | 值 | 判定 |
|---|---|---|
| 报告文件数 | 83 | 现算 |
| 用例总数 | 979 | PASS（Failures=0, Errors=0） |
| 跳过（NOT RUN） | 1 | assumption 中止，逐条见 §4 |
| 测试总耗时 | 71.36s | 现算（各类 time 之和） |

## 2. 本代六族（regress 包）

| 族 | 类 | 用例 | 失败 | 错误 | 跳过 | 判定 |
|---|---|---|---|---|---|---|
| RS 结构闸族 | `RegressStructureTest` | 8 | 0 | 0 | 0 | PASS |
| RC 可恢复节点目录族 | `RecoverableCatalogRegressionTest` | 6 | 0 | 0 | 0 | PASS |
| IK 幂等键轴族 | `IdempotencyKeyRegressionTest` | 8 | 0 | 0 | 0 | PASS |
| FR 故障回放等价族 | `FailureRegressReplayTest` | 8 | 0 | 0 | 0 | PASS |
| RD 交付物生成族 | `RegressDeliverablesTest` | 5 | 0 | 0 | 0 | PASS |
| RB 真库臂族（门控） | `RegressBootTest` | 8 | 0 | 0 | 0 | PASS |

- 六族合计用例＝43（口径：上表逐类 Tests 现加，非估算）
- RB 族本轮已开门（`D72_BOOT_RUN=true`），故库面臂为 PASS 而非 NOT RUN；其证据件 `docs/evidence/D72/db/boot-regress-replay.md` 内含逐臂实测行与清理对账

## 3. 门控真库臂清单（本轮报告面出现的库面类）

| 类 | 用例 | 失败 | 跳过 | 判定 |
|---|---|---|---|---|
| `mcp.McpV5WriteFaceBootTest` | 7 | 0 | 0 | PASS |
| `workflow.approval.ApprovalFlowBootTest` | 6 | 0 | 0 | PASS |
| `workflow.approval.ApprovalResumeReliabilityBootTest` | 8 | 0 | 0 | PASS |
| `workflow.eval.EvalReplayBootTest` | 9 | 0 | 0 | PASS |
| `workflow.execution.ExecutionRecoveryBootTest` | 11 | 0 | 0 | PASS |
| `workflow.failure.RecoveryBootTest` | 6 | 0 | 0 | PASS |
| `workflow.mainline.WorkflowMainlineBootTest` | 10 | 0 | 0 | PASS |
| `workflow.regress.RegressBootTest` | 8 | 0 | 0 | PASS |
| `workflow.route.entry.RouteEntryBootTest` | 8 | 0 | 0 | PASS |
| `workflow.route.RouteDecisionBootTest` | 10 | 0 | 0 | PASS |
| `workflow.run.WorkflowRunBootTest` | 5 | 0 | 0 | PASS |
| `workflow.state.WorkflowStateBootTest` | 8 | 0 | 0 | PASS |

- 库面类报告件枚数＝12（口径：类名含 `BootTest`／`.boot.`／`DbTest` 现匹配）

## 4. 逐条 NOT RUN（skipped）与原因

- `mcp.McpGenerationHygieneTest` → previousModuleIsUntouched：JUnit `assumeTrue` 中止（本仓无该前代模块目录），按 NOT RUN 登记，不计通过

## 5. 按包分布（现算）

| 包 | 类数 | 用例 | 失败 | 错误 | 跳过 |
|---|---|---|---|---|---|
| `com.zl.d72.mcp` | 10 | 177 | 0 | 0 | 1 |
| `com.zl.d72.tool.callback` | 1 | 25 | 0 | 0 | 0 |
| `com.zl.d72.workflow` | 2 | 33 | 0 | 0 | 0 |
| `com.zl.d72.workflow.approval` | 10 | 94 | 0 | 0 | 0 |
| `com.zl.d72.workflow.contract` | 1 | 9 | 0 | 0 | 0 |
| `com.zl.d72.workflow.eval` | 5 | 65 | 0 | 0 | 0 |
| `com.zl.d72.workflow.execution` | 5 | 66 | 0 | 0 | 0 |
| `com.zl.d72.workflow.failure` | 8 | 111 | 0 | 0 | 0 |
| `com.zl.d72.workflow.mainline` | 10 | 99 | 0 | 0 | 0 |
| `com.zl.d72.workflow.model` | 1 | 3 | 0 | 0 | 0 |
| `com.zl.d72.workflow.regress` | 6 | 43 | 0 | 0 | 0 |
| `com.zl.d72.workflow.route` | 9 | 92 | 0 | 0 | 0 |
| `com.zl.d72.workflow.route.entry` | 5 | 80 | 0 | 0 | 0 |
| `com.zl.d72.workflow.run` | 2 | 11 | 0 | 0 | 0 |
| `com.zl.d72.workflow.state` | 8 | 71 | 0 | 0 | 0 |

## 6. 批次登记（现扫证据件与日志，禁手写）

### 6.1 证据件自述批次（口径：文件正文首个「批次：`D72-…`」串）

- docs\evidence\D72\db\boot-execution-recovery.md -> D72-F5-final
- docs\evidence\D72\db\boot-regress-replay.md -> D72-F5-final
- docs\evidence\D72\fault\fault-handling-checklist.md -> D72-F5-final
- docs\evidence\D72\idempotency\idempotency-regression.md -> D72-F5-final
- docs\evidence\D72\recover\recovery-test.md -> D72-F5-final

### 6.2 日志件登记（枚数=16，落笔时间即该批次执行时刻）

- [任务书落点(仓库级)] D72-freeze-manifest.log  193B  2026-12-25 13:37:55
- [任务书落点(仓库级)] D72-run-1-baseline-full.log  253177B  2026-12-25 13:33:13
- [任务书落点(仓库级)] D72-run-2-redfix-probe.log  2939B  2026-12-25 13:39:11
- [任务书落点(仓库级)] D72-run-3-regress-unit.log  6366B  2026-12-25 14:20:44
- [任务书落点(仓库级)] D72-run-3b-regress-unit.log  6602B  2026-12-25 14:29:51
- [任务书落点(仓库级)] D72-run-4-regress-boot.log  4779B  2026-12-25 14:33:19
- [任务书落点(仓库级)] D72-run-5-final-r1.log  246192B  2026-12-25 14:36:53
- [任务书落点(仓库级)] D72-run-5-final-r2.log  244439B  2026-12-25 14:39:20
- [任务书落点(仓库级)] D72-run-6-final-r1.log  246178B  2026-12-25 14:53:08
- [任务书落点(仓库级)] D72-run-6-final-r2.log  244430B  2026-12-25 14:55:01
- [模块级(mvn 工作目录)] D72-run-3-regress-unit.log  6602B  2026-12-25 14:29:51
- [模块级(mvn 工作目录)] D72-run-4-regress-boot.log  4779B  2026-12-25 14:33:19
- [模块级(mvn 工作目录)] D72-run-5-final-r1.log  246192B  2026-12-25 14:36:53
- [模块级(mvn 工作目录)] D72-run-5-final-r2.log  244439B  2026-12-25 14:39:20
- [模块级(mvn 工作目录)] D72-run-6-final-r1.log  246178B  2026-12-25 14:53:08
- [模块级(mvn 工作目录)] D72-run-6-final-r2.log  244430B  2026-12-25 14:55:01

## 7. 结论三态

- PASS：全量 979 例，Failures=0、Errors=0（BUILD SUCCESS）；本代六族 43 例含真库臂在内全绿。
- FAIL：0 例。
- NOT RUN：1 例（§4 逐条登记）；另有「真 JVM 重启（容器重建）」臂未做，以 RB-2 第二装配实例等价替代，属遗留边界而非本轮通过项。

## 8. 复现命令（PowerShell 7）

```powershell
Set-Location -LiteralPath 'E:\AI\project\AI-Learning-two-lp\M6-Java-ds\D72\D72_AW_RAIR'
$env:JAVA_HOME='D:\SoftwareInstall\JDK\JDK21'
$env:MYSQL_PASSWORD = (Get-ItemProperty -LiteralPath 'HKCU:\Environment' -Name MYSQL_PASSWORD).MYSQL_PASSWORD
$env:D72_BOOT_RUN = 'true'
$env:D72_BATCH_ID = 'D72-F5-final'
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B test
Get-ChildItem -LiteralPath 'target\surefire-reports' -Filter 'TEST-*.xml' | Measure-Object
```

> 口令只从注册表环境变量读取，禁写入任何文件、日志或本件。
