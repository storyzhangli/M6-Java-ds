# D73 OB 族｜可观测与安全真库臂证据

- 本代模块：`D73_AW_WSAO`　批次：`D73-R1-F5-final`　门控：`D73_BOOT_RUN=true`
- 夹具租户：`two-fixture-d73-observ`（two-fixture- 打头）　夹具用户：`u-d73-observ-01`　夹具链：`WFC-77f117dc080c16edf72ec669826f1bc3`
- 夹具 TraceId：本代自生 `337e1e7f375e7def449ea71f7a14ddc9`（32 位小写十六进制）／上游透传 `WFT-8E1A939538C60E3EEEF5E81864B88516`（带前缀）
- 库面动作范围：零 DDL、零新表；只在 [two_workflow_run, two_workflow_state, two_mainline_step, two_ticket_draft, two_workflow_recovery] 写夹具行，其余表只读；清理按 tenant_id 显式 DELETE 并与行数基线对账
- 统计口径：以下数字全部来自本次 MySQL 现查回读（information_schema 与业务表），非建表文本摘录、非日志摘录；账本记录一律由回读值重建，禁复用写入内存串
- 本臂总结论：`HELD`

## 逐臂实测结论

- OB-1｜库面 two_ 表 12 枚；本代建表文件在册 10 枚逐表列数与库面全等；库面另有的前代表＝[two_vector_chunk_index, two_vector_index_task]（本代零建表，不参与列数对账）；写面基线行数={two_workflow_run=0, two_mainline_step=0, two_workflow_state=0, two_route_decision=0, two_ticket_approval=0, two_approval_resume_task=0, two_ticket_draft=0, two_workflow_recovery=0}，容器 bean=475
- OB-2｜TOOL 落点为台账文件（非库表），列面对账由 OS／OD 族覆盖
- OB-2｜九轨逐列对账通过：直轴库表 6 张＝[two_workflow_run, two_mainline_step, two_workflow_state, two_route_decision, two_ticket_approval, two_approval_resume_task]；无 trace_id 的二跳库表 2 张＝[two_ticket_draft, two_workflow_recovery]（桥接列 draft_id／run_id 在册）；带 user_id 列的库表＝[two_workflow_run, two_workflow_state]
- OB-3｜写库 4 张主表共 7 行夹具；run 表回读 TraceId 2 枚，形态分布＝{HEX32=1, PREFIXED=1}，两枚均逐字相等（utf8mb4 与 VARCHAR(64) 往返无失真）
- OB-4｜由库面回读重建记录 5 条（RUN 1／STATE 1／STEP 3），十字键全 OK＝{CROSS_TRACK_OWNER=OK, RUN_BINDING=OK, BRIDGE_RESOLUTION=OK, STEP_SEQUENCE=OK, ROUND_CAP=OK, DURATION_AXIS=OK, IDENTITY_TRUST=OK, MASKING=OK, TRACE_COVERAGE=OK, TRACE_FORM=OK(hex=5,prefix=0,loose=0), SOURCE_SEPARATION=OK}；记录 5 条／TraceId 桶 1 个（含二跳未解析桶）／发现 0 条（阻断 0、告警 0、事实 0）／来源 真实 0、桩 0、夹具 5；一致性=HELD
- OB-5｜二跳实测：恢复轨 attempt_no＝1、草稿轨 draft_id＝TKT-6b2424f959c22c48ef8dce69a8f755bc 均由库面回读，经 run_id＝WFR-55335e87b9c112859cf5f4991b04623d 解析并入桶 337e1e7f375e7def449ea71f7a14ddc9（桶内记录 7 条），BRIDGE_RESOLUTION=OK
- OB-5｜带前缀 TraceId 单独建账的形态分栏＝OK(hex=0,prefix=1,loose=0)（该桶只覆盖 RUN 单轨，TRACE_COVERAGE 记 WARN 属事实非缺陷，不参与全 OK 断言）
- OB-6｜uk_two_workflow_recovery_attempt 实测拦截同尝试号重复写（SQLState=23000），跨尝试号可并存 2 行；轮数轴账本判定 ROUND_CAP=OK，在册上界 cap＋1＝2 恰好等于实测枚数
- OB-7｜非空摘要 1 枚：入列串与回读串逐字相等（列宽 512，实测长度 75），含在册掩码占位「*****」、零凭据原文；同载荷未过口的原文含该哨兵串，证明差异确由在册脱敏口产生
- OB-8｜清理影响 9 行；五张写面表的本代夹具租户零残留；8 张轨册库表行数全部复原至写夹具前实测值（逐项＝{two_workflow_run=0, two_mainline_step=0, two_workflow_state=0, two_route_decision=0, two_ticket_approval=0, two_approval_resume_task=0, two_ticket_draft=0, two_workflow_recovery=0}）

## 与内存臂的分工

- OS／OT／OM／OA／OD 五族证判定语义与交付物形制（恒可跑、无库依赖）；本臂证轨册归纳未跑偏（库面列面三方对账、uk 承载、真库往返后判定链仍成立）。同判据不同射程，互不替身。
- 本臂写面全部为合成夹具，未触碰任何非夹具租户行；清理影响行数与前后行数基线均已入帧，可独立复核。
- 在册偏差登记项（本臂只登记不擅改）：`two_ticket_draft`／`two_workflow_recovery` 无 `trace_id` 列，故本代走 run_id 二跳解析；`TraceIdFilter.REQUEST_ATTRIBUTE` 仍为 `com.zl.d01.springai.logging.REQUEST_ID`（跨代遗留串）。
