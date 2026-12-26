# D73 交付物③｜迁移与配置说明（现扫）

- 生成器：`ExecutionDeliverablesTest#EX-03`
- 批次 ID：`D73-R1-F5-final`
- 一句话结论：**本代零 DDL、零迁移脚本、零队列、零启动钩子**；执行记录全部复用既有三轨表与既有数据源，唯一新增运行期开关是一个默认关的属性键。

## 一、数据库面：需要执行什么？

**什么都不用执行。** 本代未新增表、未增列、未建索引、未写迁移脚本（DEC-01 甲）。`resources/db` 现扫在册 SQL 文件 15 枚，其中与本代相关的三轨表 DDL 全部属前代：

| 表 | 在册 DDL 文件 | 归属代（文件头现扫） | 列数（现扫） | 本代动作 |
|---|---|---|---|---|
| `two_mainline_step` | `schema-two-mainline-step.sql` | D66 | 14 | 只读＋既有 CAS |
| `two_workflow_state` | `schema-two-workflow-state.sql` | D65 | 16 | 只读＋既有 CAS |
| `two_workflow_run` | `schema-two-workflow-run.sql` | D64 | 15 | 只读＋既有 CAS |

- 为什么不需要新表（现扫依据）：当日需求四项「工作流实例／步骤状态／关联业务 ID／错误摘要」在 `two_workflow_state` 的 16 列上已逐一有槽位；`idx_two_workflow_state_tenant (tenant_id, state)` 已被本代只读探针 EXPLAIN 实测为 `Index range scan`（见 `docs/temp_docs/D73/D73-scan-03-db-raw.txt`），未完成扫描不需要第二张待办表。
- 为什么不复用 `two_workflow_recovery`：该表在册为**只追加判定台账**（无 `status`／无 `version`／无 `next_attempt_at`），不能充当可推进的待办位；再写一份即造出「哪张是真的」的第二权威（D69 R2 实测结论，本代沿引用）。

## 二、配置面：新增了什么键

| 键 | 类型 | 缺省行为 | 打开方式 | 现扫声明位 |
|---|---|---|---|---|
| `app.workflow.execution.enabled` | 布尔 | **缺键即关**（`matchIfMissing = false`） | `-Dapp.workflow.execution.enabled=true` 或环境变量注入 | `ExecutionRecoveryConfiguration`（两处 `@ConditionalOnProperty`） |

- 主配置 `application.yml` **未预置**该键（EG-3c 闸现扫：主资源目录无 `workflow:`／`execution:` 键位），开态目前只由测试属性源注入。
- 打开后新增两枚 bean：`executionRecordRepository`（只读端口）、`executionRecoveryService`（编排件）。二者依赖既有三枚 Mapper （`state.mapper.TwoWorkflowStateMapper`／`mainline.mapper.MainlineStepMapper`／`run.mapper.TwoWorkflowRunMapper`，均带在册 `@Mapper`，本代零 `@MapperScan`）与既有 `MainlineClock` bean，**零新增数据源**。
- 阈值：`ResumeTaskPolicy.CLAIM_LEASE_MILLIS` = 900000ms（在册 15 分钟认领租约，单源复用，本包零时间字面量）。
- 批量：`SCAN_LIMIT_MAX` = 1000，与在册 `findDue` 的 `1..1000` 同口径；扫描走 `.last("LIMIT " + limit)`（册内既有单通道，非本代新语法）。
- 无调度：本包不使用 `@Scheduled`。依据在册事实（`RecoveryConfiguration` L32-L36 与 `RecoveryBootTest` 类注释）：本仓 `@EnableScheduling` 相关键实值为关，把恢复寄托在调度上会**静默失效**并制造假绿；故恢复必须显式调用（或由外部定时器在授权后接入）。

## 三、上线与回滚

1. **上线**：无需任何库面动作，直接带 `app.workflow.execution.enabled=true` 启动即可；关态下本包两枚 bean 不存在，既有链路行为与 D69 完全一致（零侵入）。
2. **验证开态**：启动日志出现「执行记录读仓储装配完成：阈值=900000ms」与「执行记录恢复服务装配完成：批量上限=1000」两行；随后显式调用 `scanOnly(tenant, limit)` 看分桶，再决定是否 `recoverStale`。
3. **回滚**：置 `app.workflow.execution.enabled=false` 或直接删键并重启即回到关态；**无 schema 回滚**（本代零 DDL）。
4. **回滚后的既成事实**：已被收口的行停留在 `EXPIRED` 终态——终态不可逆是 D65 状态机既有纪律（终态行出边为空），本代不新增反向迁移，也不提供「复活」入口；如需继续该业务，由上层重新建线。

## 四、数据面纪律与敏感面

- 合成数据 `tenant_id` 一律 `two-fixture-` 打头，清理按租户精确 DELETE 并留痕（EB 族 `@AfterAll` 实测：影响 4 行，清理后本表回到基线 0 行，其余 `two_` 表漂移集为空集）。
- 收口写入的 `error_summary` 是固定在册串（长度 33，远低于列宽 512），不含标识轴、不含原文、不含凭据字面，且过 `requireNoSensitive` 闸。
- 三轨差异清单（`driftNotes()`）只报不修，且元素为「轴名＋数值」，结构上不含 `WFS-`／`two-fixture-` 等标识轴原文（ER-3b 断言）。

## 五、已知边界与待裁决

- 真 JVM 重启臂：本轮以「新仓储实例重扫」等价（DEC-05 甲）。若需真实容器重建取证，须另行授权重启门禁位（超出本轮范围）。
- 陈旧阈值语义复用租约常量：`CLAIM_LEASE_MILLIS` 原义是「认领者失联」，本代把它当作「末次推进过久即视为进程已消失」的依据，二者是同一事实的两个视角，但这是**借用语义**，已按任务书要求作为可复核项进入结项汇报，未擅自新增第二个阈值常量。
- 主配置未开态：`app.workflow.execution.enabled` 目前仅测试属性源开态，生产是否开、按哪个租户开，属业务裁决项，未替用户决定。
- 不重跑主链：本代只把陈旧行收口到 `EXPIRED`，不做「重放业务执行」（DEC-04 甲）——重放等于伪造执行历史，与在册 `two_workflow_run` 表注释的纪律冲突。
