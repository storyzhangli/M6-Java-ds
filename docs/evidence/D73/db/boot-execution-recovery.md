# D73 EB 族｜执行记录与持久化状态真容器臂证据

- 批次：D73-R1-F5-final
- 夹具租户：`two-fixture-d73-exec`（本轮夹具 run 枚数=4）
- 灰度键：`app.workflow.execution.enabled=true`（来源＝本类属性源注入；主配置缺键即关）
- 陈旧阈值：`ResumeTaskPolicy.CLAIM_LEASE_MILLIS`=900000ms（单源，本包零时间字面量）
- 零 DDL：本代未增表未改列（DEC-01 甲）；三轨列数 16/14/15
- 统计口径：以下逐臂数字全部来自 MySQL 现查回读或 {@code ExecutionScanOutcome} 现算，非日志文本摘录

## 逐臂实测结论

- EB-0 基线快照表数=12，建行 2 行（陈旧臂末次推进 T-2h，在途臂末次推进 T-0）；本代零 DDL，夹具仅两行
- EB-1a bean：端口=[executionRecordRepository]，服务=[executionRecoveryService]，生效阈值=900000ms
- EB-1b 灰度键现值=true（来源＝本类 @TestPropertySource；主配置缺键即关，见 EG-3a／EG-3c 闸）
- EB-2a scanOpen 行数=2（陈旧=1，在途=1），countOpen=2，只读臂动作合计=0，version 前后=0（未变）
- EB-2b 点读判定=STALE_UNFINISHED，version=0，龄期=7200071ms，漂移清单=0 条
- EB-3a 新实例重扫行数=2，生效收口=1，分桶={IN_FLIGHT=1, STALE_UNFINISHED=1, ASSOCIATION_INCOMPLETE=0, NODE_AXIS_DRIFT=0, TERMINAL_CONSISTENT=0, TERMINAL_WITHOUT_STEPS=0}（本臂即「重启后恢复未完成流程」的等价形态：无调度、无启动钩子、须显式调用）
- EB-3b 库面回读 state=EXPIRED，version=1，step_seq=2，事件键形态＝WS-前缀＋32 位十六进制合规，摘要长度=33，推进与建线跨度=120 分钟
- EB-4a 第二轮 scanned=1，closed=0，version 前后=1（未变）
- EB-4b 终态行单行收口结局=REPLAYED，version 仍=1
- EB-5a 并发结局集=[YIELDED, CLOSED]，baseVersion=0 → 收口后 version=1（增量恰 1）
- EB-5b 首轮 closed=1 scanned=2，次轮 closed=0 scanned=1，version 两轮同值=1
- EB-6a two_ 表枚数=12（与基线同值，零新增），三轨列数=16/14/15，本代零 DDL 零改列
- 夹具清理 DELETE 影响行数=4（口径：tenant_id = 'two-fixture-d73-exec'；本轮夹具 run 枚数=4）
- 清理后 two_workflow_state 行数=0，基线=0
- 其余 two_ 表行数漂移集=空集（必须空集，非空即串表）
- 未验证项①：真 JVM 重启臂（需容器重建门禁位，本轮以新仓储实例重扫等价，DEC-05 甲 已锁口径）
- 未验证项②：队列化恢复与定时扫描（DEC 未授权，本代零引入，故无对应臂）
- 同轮次序声明：本类 11 臂按 @Order 单线程顺序执行，EB-3a 的写动作先于 EB-3b／EB-4a／EB-4b 的读断言，证据内数字即该次序下的实测值
