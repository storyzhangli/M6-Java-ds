# R2｜风险与未验证清单

- 生成器：`ApprovalResumeDeliverablesTest#DR-05`（可现算项已现算，登记项注明来源为「本轮实测」或「在册 javadoc」）
- 批次 ID：`UNKNOWN（未注入 D74_BATCH_ID）`（P2-01 第 4 条）
- 统计口径：`workflow/resume` main 件数 = 14；`workflow/approval` main 件数 = 7；启动期初始化引用新表的配置文件枚数 = 0（扫描范围 `src/main/resources` 的 .yml/.yaml，不含 DDL 自身；现算非手写）

## 一、本轮实测暴露的风险（每条附证据位）

| 编号 | 风险 | 实测依据 | 影响与处置建议 |
|---|---|---|---|
| R2-RISK-01 | 审批台账 JSONL 与数据库<b>不同原子</b>：事务回滚时文件行留在册 | `boot-resume-reliability.md` E2E-07B（审批行增=0 而台账行增=1） | 审计口径需以库行为权威、台账为辅助；如需真原子须引入 outbox 表化台账（未授权，登记） |
| R2-RISK-02 | 同键并发下后到者收 `UnexpectedRollbackException` | E2E-11 两线程返回形（一 OK 一 THROW） | 库面无损、事实唯一；调用方需按「可重试冲突」处理该异常，本代不改公共契约 |
| R2-RISK-03 | 真主链续链行的 `tenant_id` 实测为 <b>owner 串</b>而非请求租户 | E2E-12 留痕（tenant_id=two-fixture-d74-r2-admin，请求租户 two-fixture-d74-r2） | 根因在 D66 在册行为：`AccessGuard` 缺位时 `WorkflowMainline` 以入口 owner 构造最小身份视图（tenantId:=owner）。后果是按租户检索/回收会漏主链行，故本族改为<b>按 runId 精确回收</b>。生产开启鉴权后不适用；<b>不在本代擅改 D66 行为</b> |
| R2-RISK-04 | 新表未纳入启动期 schema 初始化 | 本件现算引用枚数 = 0 | 环境重建需手工跑 `docs/temp_docs/D74/D74R2SchemaApply.java`；接入 sql.init 属配置迁移，需授权 |
| R2-RISK-05 | 前置校验读侧多一次挂起行读取与两次只读探询（性能） | `decidePreflight` 八闸结构＋服务段 1 的 `view`／`findVisibleDraft`／`findApprovalByKey` | 以读换写隔离，符合 P1-01；如需削减可合批视图，未做（避免改在册端口） |
| R2-RISK-06 | `findDue`／`reclaimStale` 无租户谓词（全局扫描） | `MybatisResumeTaskRepository` 源码 | 与 D65 冻结端口形制一致；多租户共库时需按实例分表或加谓词，属架构议题 |
| R2-RISK-07 | 续链<b>无自动重驱</b>：本代只提供 `dispatch`（提交后单次）与 `dispatchDue`／`reclaimStale`（外部调用），无内置调度器 | `ApprovalSuspensionService` 段 3 与 `ResumeDispatcher` 公开方法面（源码现算） | 失败形留在 FAILED 行等外部捞取；与 D68 遗留的放行重驱前置同族，接调度器属新增基础设施，未授权，登记 |

## 二、未验证项（NOT RUN／NOT_VERIFIED）

| 项 | 状态 | 说明 |
|---|---|---|
| 跨进程崩溃恢复 | NOT_VERIFIED | 以 SQL 回拨 `claimed_at` 等价构造，真实 kill 不在射程 |
| Git commit／push 与 R1→R2 compare | NOT RUN | 用户裁决本轮不提交，交付物内 SHA 一律标 NOT RUN |
| R1 历史证据批次归属 | UNKNOWN | R1 件内无批次标识，<b>不回填</b>为 true 或当前批次 |
| PostgreSQL 分支 | NOT RUN | 本机仅有 MySQL 9.7.0 在册实例 |
| 启动期自动建表 | NOT RUN | 见 R2-RISK-04 |
| 容器 bean 声明式事务的中途失败回滚 | NOT RUN | E2E-07B 的回滚证据出自注入 `TransactionTemplate` 的编程式事务；E2E-12 只走容器 bean 的<b>正向</b>形，未在 `approve` 内部注入异常验证声明式代理回滚 |
| 恢复任务的到期批量捞取（`dispatchDue`） | NOT RUN | 本代无调度器（R2-RISK-07），该方法仅单元形覆盖，未做长时轮转演练 |

## 三、待用户裁决事项

- 是否把 `schema-two-approval-resume-task.sql` 接入启动期初始化（配置迁移，需授权）。
- 是否修 D74 侧续链的身份构造方式以规避 R2-RISK-03（涉及 D66 在册行为，本轮未动）。
- `docs/temp_docs/D74/*` 与 `logs/D74/*` 的删除时机（本轮全部保留）。
- 是否为恢复任务接一批外调度（周期调 `dispatchDue`／`reclaimStale`），或改由放行事件同步重驱（后者需 D68 引擎 I1 扩契约，R1 已在册悬置）。
- `freeze/freeze-manifest.json` 是否补批次字段（改 JSON 轴形制可能触 `McpV5FreezeGuardTest`，故本轮保持无标识并如实记 UNKNOWN）。
