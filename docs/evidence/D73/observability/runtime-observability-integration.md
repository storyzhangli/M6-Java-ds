# D73-R1 真实运行接入证据（RI 族真库臂）

- 生成方式：`ObservRuntimeBootTest` 在 `D73_BOOT_RUN=true` 下真实执行后落盘（门控未开时整类跳过，不产假证据件）。
- 批次：`D73-R1-F5-final`（口径：环境变量 `D73_BATCH_ID` 现读，未注入即显式记为未注入）。
- 数据库：主业务库实测为 MySQL（`application.yml` 现读），非任务书所写 PostgreSQL；差异已登记（DEC-R1-01）。
- 夹具租户：`two-fixture-d73-ri-a`／`two-fixture-d73-ri-b`（`two-fixture-` 前缀），`@AfterAll` 按租户谓词清理并与写前行数对账。
- 关联号：`23c042d1f9b87e49bffac2add0e47f8d`（32 位小写十六进制，与 `TraceIdFilter` 同形制）；链号 `WFC-4f30e1daa2416f21a7aafc2883c9c098`。

## 一、逐臂实测帧

- RI-01｜记录条数=6；出数轨=[运行台账, 主链步骤, 状态机, 路由决策, 恢复尝试]；缺数轨=[工具台账, 审批单, 续跑任务, 工单草稿]；降级=降级 4 条（关联键零行 4）；来源分布={RUNTIME=6, FIXTURE=0, MOCK=0}；TraceId 桶=1；判定={CROSS_TRACK_OWNER=OK, RUN_BINDING=OK, BRIDGE_RESOLUTION=OK, STEP_SEQUENCE=OK, ROUND_CAP=OK, DURATION_AXIS=OK, IDENTITY_TRUST=OK, MASKING=OK, TRACE_COVERAGE=OK, TRACE_FORM=OK(hex=5,prefix=0,loose=0), SOURCE_SEPARATION=OK}；一致性=HELD
- RI-02｜降级台账=降级 5 条（来源缺失 5）；run 行数前后=1/1；step 行数前后=2/2
- RI-03｜HTTP=200；体长度=2009
- RI-04｜越权码=4001；不存在码=4001；同型=true
- RI-05｜自报身份键枚数=8；全部显式拒绝=PASS
- RI-06｜匿名码串=AUTH_REQUIRED；未知凭据串=AUTH_INVALID；均无数据回显=PASS
- RI-07｜countByTenant A=1／B=0；B 越权读=0 行
- RI-08｜RESUME 轨缺数原因＝降级 4 条（关联键零行 3、契约字段缺失 1）
- RI-09｜入站 TraceId=c090256a565cf7972df8ee33bc46a9fb；库面关联轴行增量=7；逐表=workflow_run=0 mainline_step=5 workflow_state=1 route_decision=1 approval_resume_task=0；同轴 run 数=1（反查轴=two_mainline_step）；路由入账枚数=1；主链候选明细=「3号机主轴过热告警，顺便帮我看下工单状态」码=200、步行=5；；run 表同轴行数=0（实测生产链路不写 run 表，属在册登记边界 DEC-R1-16，非本轮修复项）
- RI-10｜两次自铸轴=0df3603a…／d2282490…；互不相同=PASS；形制=32hex
- RI-11｜伪造原文入库行数=0；清洗后轴=294cd020…；落库租户集合=零行（受控拒答未入账）；业务码=4001
- RI-12｜真链路 run=WFS-868182e3…；同轴 run 数=1；步骤标识枚数=5；步行归桶 trace 数=1；状态轴同值=PASS；三轴互不替代=PASS
- RI-13｜真链路 run 的 run 表行数=0；A 侧端点=200；B 侧越权=4001；可见性判据改为任一带租户比对的生产轨出数

## 二、写前行数基线（统计口径：两枚夹具租户合计行数）

| 表名 | 写前行数 |
| --- | --- |
| `two_workflow_run` | 0 |
| `two_mainline_step` | 0 |
| `two_workflow_state` | 0 |
| `two_route_decision` | 0 |
| `two_ticket_draft` | 0 |
| `two_ticket_approval` | 0 |
| `two_approval_resume_task` | 0 |
| `two_workflow_recovery` | 0 |
| `two_auth_principal` | 0 |

## 三、在册边界（未验证项，禁读成通过）

- `two_workflow_recovery` 读侧端口只开 `findByChainId`（链轴），库面无 `run_id→chain_id` 反查；未传 chainId 时恢复轨落 `WF_OBS_DEGRADED_SOURCE_ABSENT`，属**待授权的端口扩法**。
- `two_ticket_draft` 无 `trace_id` 列，走 `draft_id` 二跳；`ResumeTaskRepository.reclaimStale` 无租户谓词，本轮未改端口，只新增派发侧租户收敛重载 `dispatchDue(limit, operator, trustedTenantId)`。
- 工具轨需两份 JSONL 同 traceId 成行才出数；本臂未驱动真实工具调用，故 TOOL 轨为缺数（有降级原因），不是零命中即通过。
- 会话侧 `chat_session`／`chat_message` 无 `tenant_id` 列（在册隔离轴为 `owner_id`）；RI-09～RI-13 经真 HTTP 对话链写入后按 owner 谓词归零并对账，残留非零即在 `@AfterAll` 显形打印。
- **DEC-R1-16（本轮现扫新发现）**：`src/main` 内 `WorkflowRunRepository` 零调用方，`two_workflow_run` 在产线链路无写入方——`WorkflowContracts.AUDIT` 的在册表述亦称该表为「台账的观测副本，不是判定权威」。故本族对真链路的跨请求关联以 `two_mainline_step`／`two_workflow_state`／`two_route_decision` 三张<b>确有生产写入方</b>的表取证；补 run 轨写入属<b>改生产写路径</b>，未在本轮授权范围内（DEC-R1-04 零签名变更），列待授权项。
