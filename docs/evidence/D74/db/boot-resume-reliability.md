# R2｜恢复可靠性真库证据（同事务／唯一键／CAS／租约／真主链／异常收口）

## 批次与环境（P2-01 第 1、2 条）

- 批次 ID：`D74-R1-r2recheck-01`
- 生成方式：`ApprovalResumeReliabilityBootTest`（JUnit，门控 `D74_BOOT_RUN=true`）
- 命令：`pwsh` → 见 `docs/evidence/D74/verify/test-report.md` 的 boot 段
- 执行时刻：2026-12-27T10:01:22.597113700（UTC）／2026-12-27T10:01:22.597113700Z（UTC）
- 环境：JDK 21.0.7；Spring Profile `tool`；`app.ai.mode=mock`；`app.access.enabled=false`；数据库非 Mock（真 ai_db）
- 夹具租户：`two-fixture-d74-r2`（回收与对账的唯一作用域）；跨租户对照：`two-fixture-d74-r2-foreign`
- 涉及表：`two_approval_resume_task`（本代新建）、`two_ticket_draft`、`two_ticket_approval`、`two_workflow_state`、`two_workflow_run`／`two_mainline_step`（仅 E2E-12）
- 容器：上下文 id `D74_SpringAI`；bean 枚数 ApprovalSuspensionService=1，ResumeTaskRepository=1，事务管理器 `JdbcTransactionManager`

## 用例账（口径分离，禁混计）

| 口径 | 数 | 说明 |
| --- | --- | --- |
| 本族 @Test 枚数 | 8 | E2E-07～E2E-14（源码现算，见 DR-03／DR-04） |
| 跑到收尾登记的臂数 | 8 | 臂末登记即该臂全部断言通过；不足 8＝有臂中断 |
| 是否真库 | 是 | 非 Testcontainers、非 H2、非替身 |
| 是否真主链 | 1／8 | 仅 E2E-12；其余臂续链口为计数桩 |
| 是否 Mock | 仅模型面 | `app.ai.mode=mock`；事务与约束为真 |

## 过程留痕

- 前态全部 two_ 表行数基线（枚数=12） = {two_approval_resume_task=0, two_auth_principal=0, two_mainline_step=0, two_route_decision=0, two_spare_part_stock=0, two_ticket_approval=0, two_ticket_draft=0, two_vector_chunk_index=8, two_vector_index_task=3, two_workflow_recovery=0, two_workflow_run=0, two_workflow_state=0}
- 容器事务管理器 = JdbcTransactionManager；恢复任务仓储 = MybatisResumeTaskRepository$$SpringCGLIB$$0
- E2E-07A 同批落盘：审批 +1，任务 +1，taskKey=ART-4039ed04c73720ec15b596e88ee46e13，态=SUCCEEDED
- E2E-07B 原子回滚：审批行增=0 任务行增=0 草稿仍 PENDING_APPROVAL；文件台账行增=1（JSONL 不参与数据库回滚——该边界如实登记在风险清单，不在本代伪造原子承诺）
- E2E-11 并发双请求：两线程返回=[OK|AP-OUT|event=APPROVE_RELEASED|released=true|to=SUCCEEDED|writes=2|resume=true|replay=false|terminal=RESUME_SUCCEEDED|task=ART-e8aa46bf6c04fb2c214d9729ca4ecba1|taskStatus=SUCCEEDED|try=1|reason=AP_FLOW_APPROVED|dispatch=-, OK|AP-OUT|event=DUPLICATE_REPLAYED|released=false|to=-|writes=0|resume=false|replay=false|terminal=DUPLICATE_REPLAYED|task=-|taskStatus=-|try=0|reason=AP_FLOW_IDEMPOTENT_REPLAY|dispatch=-]；审批行增=1 任务行=1 续链调用增=1 任务态=SUCCEEDED attempt_no=1 version=2
- E2E-13 异常收口：code=RS_EX_RUNTIMEEXCEPTION summary 长度=68 下次可试=2026-12-27T10:01:51.275654 审批行仍在册、轴写保留 2 笔
- E2E-13 补做：态=SUCCEEDED attempt_no=2 reason=RS_AXIS_REPLAYED（同一审批未产生第二行任务、未重复恢复）
- E2E-14 五形非法请求：审批行增=1（唯一来自形 5 首次），非法三形的审批行／任务行均为 0、草稿态均未变
- E2E-08 真 uk：预插行 paused=WFS-d2d2d2d2d2d2d2d2d2d2d2d2d2d2d2d2 未被覆盖；同键行数=1；派发起点 attempt_no=1
- 按租户回收删除：[two_approval_resume_task=5, two_ticket_approval=5, two_ticket_draft=10, two_workflow_state=14]
- E2E-12 前回收：本租户主链相关行数 = {two_workflow_run=0, two_mainline_step=0, two_workflow_state=0, two_workflow_recovery=0, two_approval_resume_task=0, two_ticket_approval=0, two_ticket_draft=0}
- E2E-12 真主链产物：续链 run=WFS-48ded5cbf31244ea8e82363a50b10d32，落行数 step=4／state=1／run=0；关联轴写=2；主链行 tenant_id 实测=two-fixture-d74-r2-admin（请求租户=two-fixture-d74-r2；差异来源＝AccessGuard 缺位时主链以 owner 造最小身份视图，登记风险清单）
- E2E-12 按 runId 回收：[two_mainline_step=4, two_workflow_state=3, two_approval_resume_task=1]
- 按租户回收删除：[two_ticket_approval=1, two_ticket_draft=1]
- E2E-12 后回收：本租户主链相关行数 = {two_workflow_run=0, two_mainline_step=0, two_workflow_state=0, two_workflow_recovery=0, two_approval_resume_task=0, two_ticket_approval=0, two_ticket_draft=0}
- 探针行（本臂专用，无草稿无状态轴）已建行 taskKey=ART-b8ecc0e52a27f25f264c151c6dff68f3 status=PENDING version=0
- E2E-09 真 CAS：claim 成功数=1/2，终态 PROCESSING attempt_no=1 version=1
- E2E-10 中断形：关联行 state=RUNNING node=APPROVAL version=1；任务态=FAILED attempt_no=1
- E2E-10 租约回收：reclaimStale=1 → 态=FAILED 原因码=RS_RESUME_LEASE_EXPIRED 下次可试=2026-12-27T10:01:52.465569
- 按租户回收删除：[two_approval_resume_task=2, two_ticket_approval=1, two_ticket_draft=1, two_workflow_state=2]

## 收尾与对账

- 收尾残留（按精确租户 two-fixture-d74-r2） = {two_approval_resume_task=2, two_ticket_approval=1, two_ticket_draft=1, two_workflow_state=2}（除刻意保留的对账行外应为 0；非 0 即本族漏清）
- 按 runId 兜底回收续链产物：[]（续链 run 数=1，其租户轴实测为 owner 串，租户谓词收不到）
- 回收后残留 = {}
- 其余 two_ 表全局行数漂移 = []（口径：本族租户行已回收，漂移只可能来自其它会话；非本族写入）
- 臂收口登记（在末尾登记即断言全部通过） = {E2E-07=true, E2E-11=true, E2E-13=true, E2E-14=true, E2E-08=true, E2E-12=true, E2E-09=true, E2E-10=true}，枚数 = 8/8
- 本代建表事实：仅新增 two_approval_resume_task（由 docs/temp_docs/D74/D74R2SchemaApply.java 一次性执行，零 ALTER 既有表）
- MySQL 版本 = 9.7.0-commercial；库名 = ai_db
- 是否 Mock：app.ai.mode=mock（仅模型面）；数据库与容器事务<b>非</b> Mock；E2E-12 之外的臂续链口为计数桩

## 覆盖边界（避免被读成「全链路已验」）

- 已验：审批与恢复任务的同事务回滚（真 rollback）、恢复任务唯一键、并发认领 CAS、租约过期回收与半开轴补收、并发双请求的续链单次性、真主链批准、续链异常的持久化收口与审计、五形非法请求零审批行。
- 未验：跨进程崩溃（本族以 SQL 回拨 {@code claimed_at} 等价构造，真实 kill -9 不在 CI 射程）；调度器定时轮询（无调度器，回收与重试为显式调用）；JSONL 文件台账的数据库回滚（文件不参与事务，已登记风险清单）。
- UNKNOWN／NOT_VERIFIED：门控未开时整类 NOT RUN，本件不会被生成；R1 历史证据中无法还原的批次一律标 UNKNOWN，禁把 null 改成 true。
