# D73 测试报告（本代终轮现算件）

- 代际：`M6-Java-ds/D73`　子模块：`D73_AW_WSAO`　主题：工作流安全与可观测性
- 生成件：`docs/temp_docs/D73/D73TestReport.ps1`（读 `target/surefire-reports` 与盘上交付件现算，零手抄）
- Git HEAD：`c4784cd321673add546612382c43bffe03ac6548`　工作区改动条目数（`git status --porcelain` 非空行）：5
- 统计口径：用例数＝`<testcase>` 节点枚数；报告文件数＝`TEST-*.xml` 枚数（含 `@Nested` 内部类独立件，故 ≥ `@Test` 类数）；`Skipped`＝JUnit assumption 中止，按 NOT RUN 计，不计通过也不计失败
- 本轮回显批次集合＝`D73-F5-final`（口径：证据件正文自述串去重，非环境变量推断）

## 1. 总量

| 轴 | 值 | 判定 |
|---|---|---|
| 报告文件数 | 89 | 现算 |
| 用例总数 | 1059 | PASS（Failures=0, Errors=0） |
| 跳过（NOT RUN） | 1 | assumption 中止，逐条见 §5 |
| 测试总耗时 | 84.38s | 现算（各类 time 之和） |

## 2. 本代六族（observ 包）

| 族 | 类 | 用例 | 失败 | 错误 | 跳过 | 判定 |
|---|---|---|---|---|---|---|
| OS 结构闸族 | `ObservStructureTest` | 12 | 0 | 0 | 0 | PASS |
| OT 跨轨关联族 | `ObservCorrelationTest` | 18 | 0 | 0 | 0 | PASS |
| OM 脱敏行为族 | `ObservMaskingTest` | 14 | 0 | 0 | 0 | PASS |
| OA 审计册族 | `ObservAuditBookTest` | 14 | 0 | 0 | 0 | PASS |
| OD 轨迹件与当日三件族 | `ObservDeliverablesTest` | 14 | 0 | 0 | 0 | PASS |
| OB 真库臂族（门控） | `ObBootTest` | 8 | 0 | 0 | 0 | PASS |

- 六族合计用例＝80（口径：上表逐类 Tests 现加，非估算）
- OB 族本轮已开门（`D73_BOOT_RUN=true`），故库面臂为 PASS 而非 NOT RUN；其证据件 `docs/evidence/D73/db/boot-observ-trace.md` 内含逐臂实测行、写面清单与清理对账

## 3. F1 收口的前代红项（现算复核，禁引用历史数字）

| 闸 | 类 | 用例 | 失败 | 错误 | 判定 |
|---|---|---|---|---|---|
| 跨代残留闸 | `McpGenerationHygieneTest` | 9 | 0 | 0 | PASS |
| 冻结契约闸 | `McpV5FreezeGuardTest` | 13 | 0 | 0 | PASS |

## 4. 门控真库臂清单（本轮报告面出现的库面类）

| 类 | 用例 | 失败 | 跳过 | 判定 |
|---|---|---|---|---|
| `mcp.McpV5WriteFaceBootTest` | 7 | 0 | 0 | PASS |
| `workflow.approval.ApprovalFlowBootTest` | 6 | 0 | 0 | PASS |
| `workflow.approval.ApprovalResumeReliabilityBootTest` | 8 | 0 | 0 | PASS |
| `workflow.eval.EvalReplayBootTest` | 9 | 0 | 0 | PASS |
| `workflow.execution.ExecutionRecoveryBootTest` | 11 | 0 | 0 | PASS |
| `workflow.failure.RecoveryBootTest` | 6 | 0 | 0 | PASS |
| `workflow.mainline.WorkflowMainlineBootTest` | 10 | 0 | 0 | PASS |
| `workflow.observ.ObBootTest` | 8 | 0 | 0 | PASS |
| `workflow.regress.RegressBootTest` | 8 | 0 | 0 | PASS |
| `workflow.route.entry.RouteEntryBootTest` | 8 | 0 | 0 | PASS |
| `workflow.route.RouteDecisionBootTest` | 10 | 0 | 0 | PASS |
| `workflow.run.WorkflowRunBootTest` | 5 | 0 | 0 | PASS |
| `workflow.state.WorkflowStateBootTest` | 8 | 0 | 0 | PASS |

- 库面类报告件枚数＝13（口径：类名含 `BootTest`／`.boot.`／`DbTest` 现匹配）

## 5. 逐条 NOT RUN（skipped）与原因

- `mcp.McpGenerationHygieneTest` → previousModuleIsUntouched：JUnit `assumeTrue` 中止（结构性排除），按 NOT RUN 登记，不计通过

## 6. 当日三件与真库臂件的盘上回读

| 件 | 字节 | 行 | 编码轴 | 批次串 | 判定 |
|---|---|---|---|---|---|
| `docs\evidence\D73\observability\observability-sample.md` | 21928 | 168 | BOM=False／CR=0 | `D73-F5-final` | PASS |
| `docs\evidence\D73\trace\event-state-trace.md` | 8425 | 183 | BOM=False／CR=0 | `D73-F5-final` | PASS |
| `docs\evidence\D73\audit\security-audit-cases.md` | 6890 | 74 | BOM=False／CR=0 | `D73-F5-final` | PASS |
| `docs\evidence\D73\db\boot-observ-trace.md` | 4397 | 27 | BOM=False／CR=0 | `D73-F5-final` | PASS |

- 口径：本表逐件现读盘上字节流（非引用生成时的内存值），CR 必须为 0（线级换行口径 LF、UTF-8 无 BOM）

## 7. 按包分布（现算）

| 包 | 类数 | 用例 | 失败 | 错误 | 跳过 |
|---|---|---|---|---|---|
| `com.zl.d73.mcp` | 10 | 177 | 0 | 0 | 1 |
| `com.zl.d73.tool.callback` | 1 | 25 | 0 | 0 | 0 |
| `com.zl.d73.workflow` | 2 | 33 | 0 | 0 | 0 |
| `com.zl.d73.workflow.approval` | 10 | 94 | 0 | 0 | 0 |
| `com.zl.d73.workflow.contract` | 1 | 9 | 0 | 0 | 0 |
| `com.zl.d73.workflow.eval` | 5 | 65 | 0 | 0 | 0 |
| `com.zl.d73.workflow.execution` | 5 | 66 | 0 | 0 | 0 |
| `com.zl.d73.workflow.failure` | 8 | 111 | 0 | 0 | 0 |
| `com.zl.d73.workflow.mainline` | 10 | 99 | 0 | 0 | 0 |
| `com.zl.d73.workflow.model` | 1 | 3 | 0 | 0 | 0 |
| `com.zl.d73.workflow.observ` | 6 | 80 | 0 | 0 | 0 |
| `com.zl.d73.workflow.regress` | 6 | 43 | 0 | 0 | 0 |
| `com.zl.d73.workflow.route` | 9 | 92 | 0 | 0 | 0 |
| `com.zl.d73.workflow.route.entry` | 5 | 80 | 0 | 0 | 0 |
| `com.zl.d73.workflow.run` | 2 | 11 | 0 | 0 | 0 |
| `com.zl.d73.workflow.state` | 8 | 71 | 0 | 0 | 0 |

## 8. 批次登记（现扫证据件与日志，禁手写）

### 8.1 证据件自述批次（口径：文件正文首个「批次：`D73-…`」串）

- docs\evidence\D73\audit\security-audit-cases.md -> D73-F5-final
- docs\evidence\D73\db\boot-execution-recovery.md -> D73-F5-final
- docs\evidence\D73\db\boot-observ-trace.md -> D73-F5-final
- docs\evidence\D73\db\boot-regress-replay.md -> D73-F5-final
- docs\evidence\D73\fault\fault-handling-checklist.md -> D73-F5-final
- docs\evidence\D73\idempotency\idempotency-regression.md -> D73-F5-final
- docs\evidence\D73\observability\observability-sample.md -> D73-F5-final
- docs\evidence\D73\recover\recovery-test.md -> D73-F5-final
- docs\evidence\D73\trace\event-state-trace.md -> D73-F5-final

### 8.2 日志件登记（枚数=50，落笔时间即该轮执行时刻）

- [任务书落点(仓库级)] D73-run-1-baseline-full.log  254796B  2026-12-26 12:18:21
- [任务书落点(仓库级)] D73-run-10-ob.log  5200B  2026-12-26 13:10:27
- [任务书落点(仓库级)] D73-run-11-compile.log  3387B  2026-12-26 13:11:41
- [任务书落点(仓库级)] D73-run-12-ob.log  10898B  2026-12-26 13:12:20
- [任务书落点(仓库级)] D73-run-13-compile.log  3387B  2026-12-26 13:21:12
- [任务书落点(仓库级)] D73-run-14-ob.log  6276B  2026-12-26 13:21:55
- [任务书落点(仓库级)] D73-run-15-ob.log  4867B  2026-12-26 13:23:52
- [任务书落点(仓库级)] D73-run-16-f5-full-a.log  248360B  2026-12-26 13:27:53
- [任务书落点(仓库级)] D73-run-17-f5-full-b.log  246607B  2026-12-26 13:30:09
- [任务书落点(仓库级)] D73-run-2-f1-freeze-hygiene.log  4693B  2026-12-26 12:29:08
- [任务书落点(仓库级)] D73-run-3-f2-compile.log  5197B  2026-12-26 12:36:51
- [任务书落点(仓库级)] D73-run-4-f3-compile.log  5197B  2026-12-26 12:42:57
- [任务书落点(仓库级)] D73-run-5-os.log  8805B  2026-12-26 12:43:22
- [任务书落点(仓库级)] D73-run-5b-os.log  5815B  2026-12-26 12:45:08
- [任务书落点(仓库级)] D73-run-6-ot.log  6712B  2026-12-26 12:51:45
- [任务书落点(仓库级)] D73-run-6b-ot.log  6132B  2026-12-26 12:52:28
- [任务书落点(仓库级)] D73-run-6c-ot.log  4149B  2026-12-26 12:53:18
- [任务书落点(仓库级)] D73-run-7-om.log  9810B  2026-12-26 12:56:21
- [任务书落点(仓库级)] D73-run-7b-om.log  5949B  2026-12-26 12:58:16
- [任务书落点(仓库级)] D73-run-8-oa.log  5389B  2026-12-26 13:00:57
- [任务书落点(仓库级)] D73-run-8b-oa.log  17797B  2026-12-26 13:01:43
- [任务书落点(仓库级)] D73-run-8c-oa.log  8090B  2026-12-26 13:02:59
- [任务书落点(仓库级)] D73-run-8d-oa.log  2347B  2026-12-26 13:24:21
- [任务书落点(仓库级)] D73-run-9-od.log  7399B  2026-12-26 13:05:58
- [任务书落点(仓库级)] D73-run-9b-od.log  4175B  2026-12-26 13:06:45
- [模块级(mvn 工作目录)] D73-run-1-baseline-full.log  254796B  2026-12-26 12:18:21
- [模块级(mvn 工作目录)] D73-run-10-ob.log  5200B  2026-12-26 13:10:27
- [模块级(mvn 工作目录)] D73-run-11-compile.log  3387B  2026-12-26 13:11:41
- [模块级(mvn 工作目录)] D73-run-12-ob.log  10898B  2026-12-26 13:12:20
- [模块级(mvn 工作目录)] D73-run-13-compile.log  3387B  2026-12-26 13:21:12
- [模块级(mvn 工作目录)] D73-run-14-ob.log  6276B  2026-12-26 13:21:55
- [模块级(mvn 工作目录)] D73-run-15-ob.log  4867B  2026-12-26 13:23:52
- [模块级(mvn 工作目录)] D73-run-16-f5-full-a.log  248360B  2026-12-26 13:27:53
- [模块级(mvn 工作目录)] D73-run-17-f5-full-b.log  246607B  2026-12-26 13:30:09
- [模块级(mvn 工作目录)] D73-run-2-f1-freeze-hygiene.log  4693B  2026-12-26 12:29:08
- [模块级(mvn 工作目录)] D73-run-3-f2-compile.log  5197B  2026-12-26 12:36:51
- [模块级(mvn 工作目录)] D73-run-4-f3-compile.log  5197B  2026-12-26 12:42:57
- [模块级(mvn 工作目录)] D73-run-5-os.log  8805B  2026-12-26 12:43:22
- [模块级(mvn 工作目录)] D73-run-5b-os.log  5815B  2026-12-26 12:45:08
- [模块级(mvn 工作目录)] D73-run-6-ot.log  6712B  2026-12-26 12:51:45
- [模块级(mvn 工作目录)] D73-run-6b-ot.log  6132B  2026-12-26 12:52:28
- [模块级(mvn 工作目录)] D73-run-6c-ot.log  4149B  2026-12-26 12:53:18
- [模块级(mvn 工作目录)] D73-run-7-om.log  9810B  2026-12-26 12:56:21
- [模块级(mvn 工作目录)] D73-run-7b-om.log  5949B  2026-12-26 12:58:16
- [模块级(mvn 工作目录)] D73-run-8-oa.log  5389B  2026-12-26 13:00:57
- [模块级(mvn 工作目录)] D73-run-8b-oa.log  17797B  2026-12-26 13:01:43
- [模块级(mvn 工作目录)] D73-run-8c-oa.log  8090B  2026-12-26 13:02:59
- [模块级(mvn 工作目录)] D73-run-8d-oa.log  2347B  2026-12-26 13:24:21
- [模块级(mvn 工作目录)] D73-run-9-od.log  7399B  2026-12-26 13:05:58
- [模块级(mvn 工作目录)] D73-run-9b-od.log  4175B  2026-12-26 13:06:45

## 9. 结论三态

- PASS：全量 1059 例，Failures=0、Errors=0；本代六族 80 例（含门控真库臂）。
- FAIL：0 例（本轮无）。
- NOT RUN：1 例（§5 逐条登记）；另有两处射程外边界按已知边界登记：	wo_workflow_run 等库表在册数据为空时，真库形态取样仅能以合成夹具承载；真实分布式链路追踪（Micrometer Tracing）未启用，本代只做本地 correlation ID。

## 10. 复现命令（PowerShell 7）

```powershell
Set-Location -LiteralPath 'E:\AI\project\AI-Learning-two-lp\M6-Java-ds\D73\D73_AW_WSAO'
$env:JAVA_HOME='D:\SoftwareInstall\JDK\JDK21'
$env:MYSQL_PASSWORD = (Get-ItemProperty -LiteralPath 'HKCU:\Environment' -Name MYSQL_PASSWORD).MYSQL_PASSWORD
$env:D73_BOOT_RUN = 'true'
$env:D73_BATCH_ID = 'D73-F5-final'
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B test
pwsh -NoProfile -File 'docs\temp_docs\D73\D73TestReport.ps1'
```

> 口令只从注册表环境变量读取，禁写入任何文件、日志或本件。
