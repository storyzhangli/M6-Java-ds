# R2｜新增与修改用例清单（源码现算）

- 生成器：`ApprovalResumeDeliverablesTest#DR-03`
- 批次 ID：`UNKNOWN（未注入 D74_BATCH_ID）`（P2-01 第 4 条）
- 扫描根：`src/test/java/com/zl/d74/workflow/approval`
- 统计口径：裸 `@Test` = 独占一行的注解行（排除 `@TestInstance`／`@TestPropertySource`）；`@DisplayName` = 类级 + 方法级合计，故恒等于 裸 @Test 枚数 + 文件数（本代 9 个文件各 1 枚类级名）
- 汇总：9 个测试文件共 <b>89</b> 枚方法级 `@Test`、98</b> 枚 `@DisplayName`
- main 侧：`workflow/resume` 新族 14 件（另 mapper 1 件）；`workflow/approval` 仍 7 件（FS-08 未破）

## 一、按文件计数

| 测试文件 | 裸 @Test | @DisplayName | 源码含「R2」处数 | R2 定位 |
|---|---|---|---|---|
| `ApprovalResumeReliabilityTest.java` | 16 | 17 | 3 | <b>R2 新增族</b> |
| `ApprovalResumeReliabilityBootTest.java` | 8 | 9 | 55 | <b>R2 新增族</b> |
| `ApprovalFlowPolicyTest.java` | 21 | 22 | 3 | R2 改动在册件 |
| `ApprovalFlowPermissionTest.java` | 10 | 11 | 9 | R2 改动在册件 |
| `ApprovalSuspensionServiceTest.java` | 11 | 12 | 4 | R2 改动在册件 |
| `ApprovalFlowStateAxisTest.java` | 8 | 9 | 0 | R1 在册未动 |
| `ApprovalFlowEventTest.java` | 6 | 7 | 0 | R1 在册未动 |
| `ApprovalFlowDeliverablesTest.java` | 3 | 4 | 4 | R2 改动在册件 |
| `ApprovalFlowBootTest.java` | 6 | 7 | 7 | R2 改动在册件 |

## 二、R2 相对 R1 的断言翻转项（逐条登记，防「静默改口径」）

| 用例 | R1 口径 | R2 口径 | 变更原因 |
|---|---|---|---|
| AB-03 无权限 | 允许「先写后拒」的补收形态 | 审批写调用数必须为 0 | P1-01 前置校验前移 |
| AB-06 恢复失败 | 只断审批成立 | 追加任务态 FAILED 且审批行不回滚 | P1-02／P1-03 |
| AS-09 重复批准 | 依赖唯一键回补 | 写前历史裁决闸即拒 | R2 八闸之「闸 8」，唯一键退为并发兜底 |
| AS-09b（新增） | — | 非法态下 outbox／审批写调用均为 0 | P1-01 直接验收项 |
| AS-10 入参非法 | 视图调用次数不作要求 | 仅 `argsValid` 才调视图 | 省一次无谓读，且与闸 1 语义一致 |
| AP-13 reason 枚数 | 13 枚 | 16 枚（新增 PREFLIGHT_ARGS／TENANT_MISMATCH／DRAFT_MISMATCH） | P1-01 三枚新码 |
| DL-02 事件覆盖 | 8/8 且矩阵行=8 | 维持 8/8（新增臂不改事件轴） | 形制闸联动 |
| DL-03 判据 | 证据件存在即 PASS（缺陷） | 门开 + 批次可归属才 PASS，否则 NOT RUN | R2 修正 null→true 形制 |
| E2E-06（R1 boot 真库） | 挂起行已终态时「批准仍成立」：审批行 1／草稿 APPROVED | 写前即拒：审批行 0／草稿态仍 PENDING_APPROVAL | 任务书 P1-01 验收第 2、3 条与 T02／T06（本轮唯一的行为收紧项，非放宽） |
| 前置闸数 | 9 道（含时效闸） | 8 道（时效退回写后判定） | R2 全量首轮真库跑红暴露：写前拒过期会抹掉在册 D-03 的 effective=0 审计行（E2E-05） |

## 三、R2 新增 main 件清单（现算文件名）

- `ApprovalPreflightReader.java`
- `ApprovalResumeOutbox.java`
- `AssociationAxisExecutor.java`
- `MybatisResumeTaskRepository.java`
- `ResumeDispatcher.java`
- `ResumeExecution.java`
- `ResumeFailureKind.java`
- `ResumeJob.java`
- `ResumeTaskPO.java`
- `ResumeTaskPolicy.java`
- `ResumeTaskRecord.java`
- `ResumeTaskRepository.java`
- `ResumeTaskStatus.java`
- `TicketApprovalPreflightReader.java`

## 四、口径分离说明

- 「方法级 @Test 枚数」≠「surefire 实际执行数」：boot 族受 `D74_BOOT_RUN` 门控，门未开时以跳过计；实际执行数见 `verify/test-report.md` 的批次账。
- 「R2 提及处数」是源码可核对的改动密度指标，不作为质量结论。
