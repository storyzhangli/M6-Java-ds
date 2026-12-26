# D73 RB 族｜幂等回归真库臂证据

- 批次：`D73-R1-F5-final`　门控：`D73_BOOT_RUN=true`
- 夹具租户：`two-fixture-d73-regress`（two-fixture- 打头）　夹具表：`two_workflow_recovery`（零 DDL，只写夹具行，按 chain_id 清理）
- 统计口径：以下数字全部来自 MySQL 现查回读或 {@code MybatisChainAttemptLedger} 返值，非日志文本摘录

## 逐臂实测结论

- RB-0 基线：two_ 表枚数=12（含夹具表），two_workflow_recovery 基线行数=0，容器链＝475 个 bean 定义
- RB-1a chain=WFC-39f68ec5c657ab76e53ed5eb83dea4e4 首写=1 库面行数=1
- RB-1b 重放返值=0 库面行数=1（uk_two_workflow_recovery_attempt 命中，走返零分支而非抛错）
- RB-1c 异结论重放被拒：WF_ATTEMPT_REJECT_REROLL: chain=WFC-39f68ec5c657ab76e53ed5eb83dea4e4 attempt=1 已存在且结论不同——账面上同一次尝试出现两种判定，说明恢复层有隐藏可变态
- RB-2 跨实例读形=1:TOOL_TIMEOUT:RETRY_REDRIVE:RUNNING/（两实例逐字同值）
- RB-3a 空链 attempt=2 → WF_ATTEMPT_REJECT_GAP: chain=WFC-c59c9df27cb15d5942c4fbfba44ccec3 已有 0 行却尝试入账 2（尝试号必须连续，跳号＝伪造进度）
- RB-3a 空链 attempt=4 → WF_LOOP_GUARD_TRIP: chain=WFC-c59c9df27cb15d5942c4fbfba44ccec3 尝试号 4 超过允许 run 数 2，重驱预算已尽仍尝试入账（库臂闸门次序：先上限后跳号；内存臂次序相反，两臂各由本族/FR 族钉住）
- RB-3b cap=1 允许run=2 实写=2，越界尝试被拒：WF_LOOP_GUARD_TRIP: chain=WFC-b18c75b51e155d9b1902d68e03fc5215 尝试号 3 超过允许 run 数 2，重驱预算已尽仍尝试入账
- RB-4 uk_two_workflow_recovery_attempt 列序=[chain_id, attempt_no]，夹具标识形制全过在册 Pattern
- RB-5 two_ 表枚数=12（零新增），two_workflow_recovery 列数=14（口径：information_schema.COLUMNS 现查，含自增 id；本代零改列）
- RB-9 夹具清理 DELETE 影响行数=3（口径：chain_id∈本轮夹具集 且 tenant_id='two-fixture-d73-regress'；夹具链枚数=3）
- RB-9 清理后 two_workflow_recovery 行数=0
- RB-9 其余 two_ 表行数漂移集=空集（必须空集，非空即串表）
- 未验证项：真 JVM 重启（需容器重建门禁位）——本臂以「第二个账册实例重读同链」等价替代，与 D70 EB 族同口径

## 与无库臂的分工

- FR 族证判定（内存臂，恒可跑）；本族证接线（真库臂，门控）。同判据不同射程，互不替身：内存臂全绿不代表 uk 真在库面存在，本臂未跑也不得把内存臂结论写成「库面已验」。
- 清理后行数对账见 RB-9；若夹具链枚数与 DELETE 影响行数不等，本件即自证有残留。
