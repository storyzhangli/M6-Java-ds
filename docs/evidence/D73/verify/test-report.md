# D73-R1 测试报告（整改轮终轮现算件）

- 代际：`M6-Java-ds/D73`　子模块：`D73_AW_WSAO`　本轮主题：可观测性真实运行接入与安全整改（R1）
- 被测基线 commit：`130c85a0678b35db6fe76af56bb38a041c4da464`（上轮「D73 项目迭代」交付件，116 件）　分支：`master`
- 本轮增量 commit：报告生成时 HEAD＝`e0a7eb6d9e63f125439ed2027918f57d5f7df0bd`；工作区非空改动条目数＝33
  （本轮唯一增量提交在报告落盘之后完成，可现查：`git log -1 --format=%H -- docs/evidence/D73/verify/test-report.md`；禁在此手填未生成的哈希）
- 生成件：`docs/temp_docs/D73/D73TestReport-R1.ps1`（读 `target/surefire-reports` 与盘上交付件现算，零手抄）
- 统计口径：用例数＝`<testcase>` 节点枚数；报告文件数＝`TEST-*.xml` 枚数（含 `@Nested` 内部类独立件，故 ≥ `@Test` 类数）；`Skipped`＝JUnit assumption 中止，按 NOT RUN 计，不计通过也不计失败
- 门控：库面与真链路臂须 `D73_BOOT_RUN=true`；本轮回显批次集合＝``D73-R1-F5-final``（口径：证据件正文自述串去重）

## 1. 总量

| 轴 | 值 | 判定 |
|---|---|---|
| 报告文件数 | 92 | 现算 |
| 用例总数 | 1091 | PASS（Failures=0, Errors=0） |
| 跳过（NOT RUN） | 1 | assumption 中止，逐条见 §6 |
| 测试总耗时 | 90.21s | 现算（各类 time 之和） |

## 2. R1 九族（上轮六族不退化＋本轮三族新增）

| 族 | 类 | 用例 | 失败 | 错误 | 跳过 | 判定 |
|---|---|---|---|---|---|---|
| OS 结构闸族（上轮） | `ObservStructureTest` | 12 | 0 | 0 | 0 | PASS |
| OT 跨轨关联族（上轮） | `ObservCorrelationTest` | 18 | 0 | 0 | 0 | PASS |
| OM 脱敏行为族（上轮） | `ObservMaskingTest` | 14 | 0 | 0 | 0 | PASS |
| OA 审计册族（上轮） | `ObservAuditBookTest` | 14 | 0 | 0 | 0 | PASS |
| OD 轨迹件与当日三件族（上轮） | `ObservDeliverablesTest` | 14 | 0 | 0 | 0 | PASS |
| OB 观测真库臂族（上轮·门控） | `ObBootTest` | 8 | 0 | 0 | 0 | PASS |
| OH 真实 HTTP 出口族（R1 新增） | `ObservHttpOutletTest` | 9 | 0 | 0 | 0 | PASS |
| RI 真链路 boot 族（R1 新增） | `ObservRuntimeBootTest` | 13 | 0 | 0 | 0 | PASS |
| RR 恢复与幂等回归族（R1 新增） | `RecoveryRegressionR1Test` | 10 | 0 | 0 | 0 | PASS |

- 上轮六族合计用例＝80；R1 三族新增合计＝32（口径：上表逐类 Tests 现加，非估算）
- OH 族从零建立的能力：全仓此前 MockMvc／ListAppender 命中 0 件，故本族不得称「前代已覆盖」；其控制器为测试桩，来源记 `MOCK`。
- RI 族为真库＋真 HTTP 链路（`app.ai.mode=mock` 只关模型外呼，库面与过滤器链为真），来源记 `RUNTIME`。
- RR 族为内存镜像假件，逐条镜像在册 `MybatisResumeTaskRepository` 的 CAS 与扫描谓词；真库恢复面由 §4 的 boot 类覆盖。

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
| `workflow.observ.ObservRuntimeBootTest` | 13 | 0 | 0 | PASS |
| `workflow.regress.RegressBootTest` | 8 | 0 | 0 | PASS |
| `workflow.route.entry.RouteEntryBootTest` | 8 | 0 | 0 | PASS |
| `workflow.route.RouteDecisionBootTest` | 10 | 0 | 0 | PASS |
| `workflow.run.WorkflowRunBootTest` | 5 | 0 | 0 | PASS |
| `workflow.state.WorkflowStateBootTest` | 8 | 0 | 0 | PASS |

- 库面类报告件枚数＝14（口径：类名含 `BootTest`／`.boot.`／`DbTest` 现匹配）

## 5. R1 整改项与用例映射（逐条给判定，禁以「已实现」代替证据）

| 整改项 | 承接件／臂 | 本轮判定依据 |
|---|---|---|
| P0-1 真实运行接入 | `RuntimeObservationAdapter`／`WorkflowObservationConfiguration`／`WorkflowObservationController` ＋ RI-01～RI-08、RI-13 | 端点经真 HTTP 读到真库记录并标 RUNTIME；缺源走 `ObservationFailureLedger` 三态 |
| P0-2 脱敏修复与真出口验证 | `LogMaskingUtils#normalizeName`／`AccessLogProperties`（头清单现扫）＋ OH-01～OH-09、OM 族 | 凭据原文在出口行零出现、掩码占位与截断标记在场；样本见 `log-masking-report.md` |
| P0-3 真库双租户越权隔离 | `WorkflowObservationQueryService` 逐行 `tenant_id` 比对 ＋ RI-04～RI-07、RI-11、RI-13 ＋ RR-06 | 越权与不存在同码同文案；自报身份键命中即拒；`countByTenant` 双租户对账 |
| P1-1 TraceId 跨请求传播 | `TraceIdFilter`／`EquipmentChatService`／`ToolInvokeService`／`TicketApprovalController` ＋ RI-09～RI-12、OH-04～OH-06 | 同请求多表同 TraceId；新请求独立；三轴互不替代；伪造入站值不污染关联轴 |
| P1-2 九轨来源与真实/夹具分离 | `ObservSource`／`ObservRecord`／`WorkflowObservationLedger#judgeSource` ＋ OS、OT、OD 族 | `SOURCE_SEPARATION` 键与两枚新码在场；样例件 13 列含来源列，混装即 BLOCK |
| P1-3 恢复与并发回归 | `ResumeDispatcher.dispatchDue(三参)` ＋ RR-01～RR-06 | 重启复活、重复事件、库超时退避、审批零回写、工具重放、租户内扫描逐臂断言 |
| P2 文档与提交一致性 | 本件＋两件 proj_docs R1 版＋`scan-01/02` | 报告 HEAD 与工作区状态现扫；证据件字节／行／BOM／CR 见 §7 |

## 6. 逐条 NOT RUN（skipped）与原因

- `mcp.McpGenerationHygieneTest` → previousModuleIsUntouched：JUnit `assumeTrue`／环境门控中止（结构性排除），按 NOT RUN 登记，不计通过

## 7. R1 七件证据与真库臂留痕的盘上回读

| 件 | 字节 | 行 | 编码轴 | 标记段 | 批次串 | 判定 |
|---|---|---|---|---|---|---|
| `docs\evidence\D73\observability\observability-sample.md` | 28856 | 205 | BOM=False／CR=0 | 标记段=1 | `D73-R1-F5-final` | PASS |
| `docs\evidence\D73\trace\event-state-trace.md` | 11039 | 218 | BOM=False／CR=0 | 标记段=1 | `D73-R1-F5-final` | PASS |
| `docs\evidence\D73\audit\security-audit-cases.md` | 9774 | 101 | BOM=False／CR=0 | 标记段=1 | `D73-R1-F5-final` | PASS |
| `docs\evidence\D73\verify\test-report.md` | 22390 | 296 | BOM=False／CR=0 | 标记段=1 | `未声明` | PASS |
| `docs\evidence\D73\observability\runtime-observability-integration.md` | 4664 | 45 | BOM=False／CR=0 | 标记段=0 | `D73-R1-F5-final` | PASS |
| `docs\evidence\D73\audit\cross-tenant-isolation-report.md` | 3601 | 37 | BOM=False／CR=0 | 标记段=0 | `D73-R1-F5-final` | PASS |
| `docs\evidence\D73\observability\log-masking-report.md` | 7516 | 79 | BOM=False／CR=0 | 标记段=0 | `D73-R1-F5-final` | PASS |
| `docs\evidence\D73\db\boot-observ-trace.md` | 4459 | 27 | BOM=False／CR=0 | 标记段=0 | `D73-R1-F5-final` | PASS |

- 口径：本表逐件现读盘上字节流（非引用生成时内存值）；CR 必须为 0（线级口径 LF、UTF-8 无 BOM）；「标记段」＝真实执行段 `<!-- D73-R1-RUNTIME-BEGIN -->` 枚数（同一次运行幂等，禁堆叠）
- `test-report.md` 自身的行与字节为本件落盘前的上一版读数（本件写完即刷新），复跑本脚本即收敛

## 8. 按包分布（现算）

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
| `com.zl.d73.workflow.observ` | 8 | 102 | 0 | 0 | 0 |
| `com.zl.d73.workflow.regress` | 6 | 43 | 0 | 0 | 0 |
| `com.zl.d73.workflow.resume` | 1 | 10 | 0 | 0 | 0 |
| `com.zl.d73.workflow.route` | 9 | 92 | 0 | 0 | 0 |
| `com.zl.d73.workflow.route.entry` | 5 | 80 | 0 | 0 | 0 |
| `com.zl.d73.workflow.run` | 2 | 11 | 0 | 0 | 0 |
| `com.zl.d73.workflow.state` | 8 | 71 | 0 | 0 | 0 |

## 9. 批次与日志登记（现扫证据件与日志，禁手写）

### 9.1 证据件自述批次（口径：文件正文首个「批次：`D73-…`」串）

- docs\evidence\D73\audit\cross-tenant-isolation-report.md -> D73-R1-F5-final
- docs\evidence\D73\audit\security-audit-cases.md -> D73-R1-F5-final
- docs\evidence\D73\db\boot-execution-recovery.md -> D73-R1-F5-final
- docs\evidence\D73\db\boot-observ-trace.md -> D73-R1-F5-final
- docs\evidence\D73\db\boot-regress-replay.md -> D73-R1-F5-final
- docs\evidence\D73\fault\fault-handling-checklist.md -> D73-R1-F5-final
- docs\evidence\D73\idempotency\idempotency-regression.md -> D73-R1-F5-final
- docs\evidence\D73\observability\log-masking-report.md -> D73-R1-F5-final
- docs\evidence\D73\observability\observability-sample.md -> D73-R1-F5-final
- docs\evidence\D73\observability\runtime-observability-integration.md -> D73-R1-F5-final
- docs\evidence\D73\recover\recovery-test.md -> D73-R1-F5-final
- docs\evidence\D73\trace\event-state-trace.md -> D73-R1-F5-final

### 9.2 日志件登记（枚数=126，落笔时间即该轮执行时刻）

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
- [任务书落点(仓库级)] R1-F2-observ-01.log  8024B  2026-12-26 22:15:15
- [任务书落点(仓库级)] R1-F2-observ-02.log  8414B  2026-12-26 22:16:33
- [任务书落点(仓库级)] R1-F2-observ-03.log  5297B  2026-12-26 22:17:54
- [任务书落点(仓库级)] R1-F2-oh-01.log  18342B  2026-12-26 22:20:52
- [任务书落点(仓库级)] R1-F2-oh-02.log  17309B  2026-12-26 22:22:44
- [任务书落点(仓库级)] R1-F2-oh-03.log  24118B  2026-12-26 23:16:05
- [任务书落点(仓库级)] R1-F2-oh-04.log  22200B  2026-12-26 23:16:52
- [任务书落点(仓库级)] R1-F2-testcompile-01.log  5197B  2026-12-26 22:14:53
- [任务书落点(仓库级)] R1-F3-obs-01.log  46753B  2026-12-26 23:20:30
- [任务书落点(仓库级)] R1-F3-obs-02.log  46492B  2026-12-26 23:22:28
- [任务书落点(仓库级)] R1-F3-rr-01.log  5147B  2026-12-26 23:12:54
- [任务书落点(仓库级)] R1-F3-rr-02.log  5799B  2026-12-26 23:43:19
- [任务书落点(仓库级)] R1-F3-rrobs-01.log  7213B  2026-12-26 23:08:54
- [任务书落点(仓库级)] R1-F3-rrobs-02.log  48731B  2026-12-26 23:10:29
- [任务书落点(仓库级)] R1-F5-evidence-refresh.log  47628B  2026-12-26 23:36:42
- [任务书落点(仓库级)] R1-F5-final-round1.log  311730B  2026-12-26 23:46:27
- [任务书落点(仓库级)] R1-F5-final-round2.log  311727B  2026-12-26 23:48:41
- [任务书落点(仓库级)] R1-F5-testcompile.log  1633B  2026-12-26 23:44:14
- [任务书落点(仓库级)] R1-RI-boot-01.log  168291B  2026-12-26 22:29:23
- [任务书落点(仓库级)] R1-RI-boot-02.log  27158B  2026-12-26 22:32:54
- [任务书落点(仓库级)] R1-RI-boot-03.log  4649B  2026-12-26 22:34:47
- [任务书落点(仓库级)] R1-RI-boot-04.log  24970B  2026-12-26 22:36:20
- [任务书落点(仓库级)] R1-RI-boot-05.log  6503B  2026-12-26 22:38:38
- [任务书落点(仓库级)] R1-RI-boot-06.log  22501B  2026-12-26 22:40:07
- [任务书落点(仓库级)] R1-RI-boot-07.log  28236B  2026-12-26 22:41:27
- [任务书落点(仓库级)] R1-RI-boot-08.log  20426B  2026-12-26 22:43:35
- [任务书落点(仓库级)] R1-RI-boot-09.log  26607B  2026-12-26 22:49:15
- [任务书落点(仓库级)] R1-RI-boot-10.log  25849B  2026-12-26 22:50:30
- [任务书落点(仓库级)] R1-RI-boot-11.log  27123B  2026-12-26 22:55:37
- [任务书落点(仓库级)] R1-RI-boot-12.log  25532B  2026-12-26 22:57:02
- [任务书落点(仓库级)] R1-RI-boot-13.log  25536B  2026-12-26 22:58:19
- [任务书落点(仓库级)] R1-RI-boot-14.log  27949B  2026-12-26 22:59:59
- [任务书落点(仓库级)] R1-RI-boot-15.log  25681B  2026-12-26 23:01:34
- [任务书落点(仓库级)] R1-RI-boot-16.log  28443B  2026-12-26 23:03:00
- [任务书落点(仓库级)] R1-RI-boot-17.log  26921B  2026-12-26 23:05:09
- [任务书落点(仓库级)] R1-RI-testcompile-01.log  7318B  2026-12-26 22:26:58
- [任务书落点(仓库级)] R1-RI-testcompile-02.log  4595B  2026-12-26 22:28:09
- [任务书落点(仓库级)] R1-RI-testcompile-03.log  3272B  2026-12-26 22:32:11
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
- [模块级(mvn 工作目录)] R1-F2-observ-01.log  8024B  2026-12-26 22:15:15
- [模块级(mvn 工作目录)] R1-F2-observ-02.log  8414B  2026-12-26 22:16:33
- [模块级(mvn 工作目录)] R1-F2-observ-03.log  5297B  2026-12-26 22:17:54
- [模块级(mvn 工作目录)] R1-F2-oh-01.log  18342B  2026-12-26 22:20:52
- [模块级(mvn 工作目录)] R1-F2-oh-02.log  17309B  2026-12-26 22:22:44
- [模块级(mvn 工作目录)] R1-F2-oh-03.log  24118B  2026-12-26 23:16:05
- [模块级(mvn 工作目录)] R1-F2-oh-04.log  22200B  2026-12-26 23:16:52
- [模块级(mvn 工作目录)] R1-F2-testcompile-01.log  5197B  2026-12-26 22:14:53
- [模块级(mvn 工作目录)] R1-F3-obs-01.log  46753B  2026-12-26 23:20:30
- [模块级(mvn 工作目录)] R1-F3-obs-02.log  46492B  2026-12-26 23:22:28
- [模块级(mvn 工作目录)] R1-F3-rr-01.log  5147B  2026-12-26 23:12:54
- [模块级(mvn 工作目录)] R1-F3-rr-02.log  5799B  2026-12-26 23:43:19
- [模块级(mvn 工作目录)] R1-F3-rrobs-01.log  7213B  2026-12-26 23:08:54
- [模块级(mvn 工作目录)] R1-F3-rrobs-02.log  48731B  2026-12-26 23:10:29
- [模块级(mvn 工作目录)] R1-F5-evidence-refresh.log  47628B  2026-12-26 23:36:42
- [模块级(mvn 工作目录)] R1-F5-final-round1.log  311730B  2026-12-26 23:46:27
- [模块级(mvn 工作目录)] R1-F5-final-round2.log  311727B  2026-12-26 23:48:41
- [模块级(mvn 工作目录)] R1-F5-testcompile.log  1633B  2026-12-26 23:44:14
- [模块级(mvn 工作目录)] R1-RI-boot-01.log  168291B  2026-12-26 22:29:23
- [模块级(mvn 工作目录)] R1-RI-boot-02.log  27158B  2026-12-26 22:32:54
- [模块级(mvn 工作目录)] R1-RI-boot-03.log  4649B  2026-12-26 22:34:47
- [模块级(mvn 工作目录)] R1-RI-boot-04.log  24970B  2026-12-26 22:36:20
- [模块级(mvn 工作目录)] R1-RI-boot-05.log  6503B  2026-12-26 22:38:38
- [模块级(mvn 工作目录)] R1-RI-boot-06.log  22501B  2026-12-26 22:40:07
- [模块级(mvn 工作目录)] R1-RI-boot-07.log  28236B  2026-12-26 22:41:27
- [模块级(mvn 工作目录)] R1-RI-boot-08.log  20426B  2026-12-26 22:43:35
- [模块级(mvn 工作目录)] R1-RI-boot-09.log  26607B  2026-12-26 22:49:15
- [模块级(mvn 工作目录)] R1-RI-boot-10.log  25849B  2026-12-26 22:50:30
- [模块级(mvn 工作目录)] R1-RI-boot-11.log  27123B  2026-12-26 22:55:37
- [模块级(mvn 工作目录)] R1-RI-boot-12.log  25532B  2026-12-26 22:57:02
- [模块级(mvn 工作目录)] R1-RI-boot-13.log  25536B  2026-12-26 22:58:19
- [模块级(mvn 工作目录)] R1-RI-boot-14.log  27949B  2026-12-26 22:59:59
- [模块级(mvn 工作目录)] R1-RI-boot-15.log  25681B  2026-12-26 23:01:34
- [模块级(mvn 工作目录)] R1-RI-boot-16.log  28443B  2026-12-26 23:03:00
- [模块级(mvn 工作目录)] R1-RI-boot-17.log  26921B  2026-12-26 23:05:09
- [模块级(mvn 工作目录)] R1-RI-testcompile-01.log  7318B  2026-12-26 22:26:58
- [模块级(mvn 工作目录)] R1-RI-testcompile-02.log  4595B  2026-12-26 22:28:09
- [模块级(mvn 工作目录)] R1-RI-testcompile-03.log  3272B  2026-12-26 22:32:11

## 10. 结论三态

- PASS：全量 1091 例，Failures=0、Errors=0；其中 R1 三族 32 例、上轮六族 80 例不退化。
- FAIL：0 例（本轮无）。
- NOT RUN：门控未开时的库面臂（本件生成时 `D73_BOOT_RUN=true`，故 RI／OB 等为 PASS 而非 NOT RUN）；另有在册边界按 §11 登记，不得读成通过。

## 11. 已知边界与待授权（R1 现扫事实）

1. **数据库与任务书不符**：任务书写 PostgreSQL 18.7，`application.yml` 现读主业务库为 MySQL（PG 仅向量库）；本轮按实测验证，不改配置（DEC-R1-01）。
2. **`two_workflow_run` 生产零写入方**：`src/main` 内 `WorkflowRunRepository` 零调用方，RUN 轨在真链路为缺数（DEC-R1-16）；补写入方属改生产写路径，列待授权。
3. **`reclaimStale` 无库级租户谓词**：本轮只在派发侧新增 `dispatchDue(limit, operator, trustedTenantId)` 做 Java 侧收敛（RR-06 取证）；改端口谓词逐项待授权（DEC-R1-15）。
4. **观测锚轴解绑 run 轨**：`RuntimeObservationAdapter` 按 run→step→state 顺序取首个同租户非空 `trace_id` 为锚（DEC-R1-17），故 RUN 缺数不影响其余轨关联。
5. **TOOL 轨依赖两份 JSONL**：无同 traceId 成行即落 `WF_OBS_DEGRADED_SOURCE_ABSENT`，本臂未驱动真实工具调用，属缺数而非零命中即通过。
6. **会话表隔离轴为 `owner_id`**（无 `tenant_id` 列），`chat_session`／`chat_message` 按 owner 谓词清理并对账。
7. **真实分布式追踪未启用**：本轮为本地 correlation ID（`TraceIdFilter`＋MDC），未引入 Micrometer Tracing／收集器（零新依赖）。
8. **`docs/evidence/D73/demo/` 62 件历史留痕未改动**（DEC-R1-14 禁覆盖），本表 §7 不含该目录。

## 12. 复现命令（PowerShell 7）

```powershell
Set-Location -LiteralPath 'E:\AI\project\AI-Learning-two-lp\M6-Java-ds\D73\D73_AW_WSAO'
$env:JAVA_HOME='D:\SoftwareInstall\JDK\JDK21'
$env:MYSQL_PASSWORD = (Get-ItemProperty -LiteralPath 'HKCU:\Environment' -Name MYSQL_PASSWORD).MYSQL_PASSWORD
$env:D73_BOOT_RUN = 'true'
$env:D73_BATCH_ID = 'D73-R1-F5-final'
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B test-compile
& 'D:\SoftwareInstall\Apache\Maven\apache-maven-3.9.16\bin\mvn.cmd' -o -B test   # 同批次连跑两轮
pwsh -NoProfile -File 'docs\temp_docs\D73\D73TestReport-R1.ps1'
```

> 口令只从注册表环境变量读取，禁写入任何文件、日志或本件。

