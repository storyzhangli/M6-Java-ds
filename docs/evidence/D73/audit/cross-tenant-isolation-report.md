# D73-R1 跨租户隔离与身份边界报告（真库臂）

身份链路为真实过滤器链（`app.access.enabled=true` ＋ `AuthContextFilter` ＋ `AccessGuard`），凭据表 `two_auth_principal` 现插两枚合成 principal，token 明文只在测试进程内存，库面存 SHA-256，本报告零凭据明文与零摘要。

- 批次：`D73-R1-F5-final`　门控：`D73_BOOT_RUN=true`　生成件：`ObservRuntimeBootTest#writeEvidence`

## 一、越权回归臂（逐臂结果）

| 臂号 | 场景 | 结论 |
| --- | --- | --- |
| RI-04 | B 租户读 A 租户 run | 与「不存在」同码同文案，零数据回显 |
| RI-05 | 查询参数自报身份（8 枚键名逐一） | 显式拒绝＋机读码 OBS_IDENTITY_FORBIDDEN |
| RI-06 | 匿名／未知凭据 | `AUTH_REQUIRED`／`AUTH_INVALID`，fail-closed |
| RI-07 | `countByTenant` 双租户对账 | A=1／B=0，无缺谓词串读 |
| RI-11 | 伪造 TraceId（含 SQL 元字符与他租户字面） | 清洗后重铸、库面零原文行、落库租户不出凭据租户 |
| RI-13 | 可见性判据放宽到任一带租户比对的生产轨后 | 属主 200／越权仍 4001 同码，不泄露存在性 |

## 二、逐臂实测帧（与本臂同源）

- RI-01｜记录条数=6；出数轨=[运行台账, 主链步骤, 状态机, 路由决策, 恢复尝试]；缺数轨=[工具台账, 审批单, 续跑任务, 工单草稿]；降级=降级 4 条（关联键零行 4）；来源分布={RUNTIME=6, FIXTURE=0, MOCK=0}；TraceId 桶=1；判定={CROSS_TRACK_OWNER=OK, RUN_BINDING=OK, BRIDGE_RESOLUTION=OK, STEP_SEQUENCE=OK, ROUND_CAP=OK, DURATION_AXIS=OK, IDENTITY_TRUST=OK, MASKING=OK, TRACE_COVERAGE=OK, TRACE_FORM=OK(hex=5,prefix=0,loose=0), SOURCE_SEPARATION=OK}；一致性=HELD
- RI-02｜降级台账=降级 5 条（来源缺失 5）；run 行数前后=1/1；step 行数前后=2/2
- RI-03｜HTTP=200；体长度=2009
- RI-04｜越权码=4001；不存在码=4001；同型=true
- RI-05｜自报身份键枚数=8；全部显式拒绝=PASS
- RI-06｜匿名码串=AUTH_REQUIRED；未知凭据串=AUTH_INVALID；均无数据回显=PASS
- RI-07｜countByTenant A=1／B=0；B 越权读=0 行
- RI-08｜RESUME 轨缺数原因＝降级 4 条（关联键零行 3、契约字段缺失 1）
- RI-09｜入站 TraceId=c090256a565cf7972df8ee33bc46a9fb；库面关联轴行增量=7；逐表=workflow_run=0 mainline_step=5 workflow_state=1 route_decision=1 approval_resume_task=0；同轴 run 数=1（反查轴=two_mainline_step）；路由入账枚数=1；主链候选明细=「3号机主轴过热告警，顺便帮我看下工单状态」码=200、步行=5；；run 表同轴行数=0（实测生产链路不写 run 表，属在册登记边界 DEC-R1-16，非本轮修复项）
- RI-10｜两次自铸轴=237e108e…／c36095cc…；互不相同=PASS；形制=32hex
- RI-11｜伪造原文入库行数=0；清洗后轴=9e326ef4…；落库租户集合=零行（受控拒答未入账）；业务码=4001
- RI-12｜真链路 run=WFS-6840510d…；同轴 run 数=1；步骤标识枚数=5；步行归桶 trace 数=1；状态轴同值=PASS；三轴互不替代=PASS
- RI-13｜真链路 run 的 run 表行数=0；A 侧端点=200；B 侧越权=4001；可见性判据改为任一带租户比对的生产轨出数

## 三、边界与待授权

- 九轨仓储的 `findBy*` 多数**不带租户谓词**（现扫事实），本轮把边界强制在新查询口与适配器（逐行 `tenant_id` 比对＋拒读计数），未改端口签名——改端口属逐项授权范围。
- 后台扫描的库级租户谓词（`reclaimStale`）本轮未做，列待授权。
