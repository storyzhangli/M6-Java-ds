# D73 交付物②｜恢复演示（同批次实测引用件）

- 生成器：`ExecutionDeliverablesTest#EX-02`
- 本轮批次 `D73_BATCH_ID` = `D73-R1-F5-final`
- 证据源：`docs/evidence/D73/db/boot-execution-recovery.md`（批次 = `D73-R1-F5-final`）
- 批次可归属 = true
- 状态：<b>PASS（同轮实测引用，未誊写、未改写）</b>

> 本件不重打任何实测数字：逐臂结论整段引自 EB 证据件原文。数字若与源码不符，EB／EX 两族任一处即红，文档不会安静地撒谎。

## 一、演示叙事（按 @Order 次序）

1. **建线**：经 D65 唯一入口建两行 `CREATED@RETRIEVE` 状态——一行末次推进 `T-2h`（陈旧臂），一行 `T-0`（在途臂）。本代不自取系统钟，时刻由注入时钟派生（否则证据会随日期腐化）。
2. **只读扫描**：`scanOpen` 走在册 `idx_two_workflow_state_tenant` 谓词取未完成集，三轨装配出记录并分桶；此臂断言「扫描前后 version 不变」——读路径不得有任何写副作用。
3. **重启等价恢复（DEC-05 甲）**：另建一枚全新 `MybatisExecutionRecordRepository` 实例（本包零内存态，等价于进程重启后的第一个读者），重扫得到同一未完成集，随后 `recoverStale` 收口 1 行。
4. **库面回读**：被收口行必须 `state=EXPIRED`、`version` 恰好 +1、`step_seq` 恰好 +1、`error_summary` 等于在册摘要原文、`last_event_key` 过 `WS-`＋32 位十六进制形态闸、`error_code` 保持空串（EXPIRED 不借失败码，零扩枚举）。
5. **重复触发（轮次面）**：再跑一轮 `recoverStale`——终态行已被未完成谓词排除，动作计数全 0，version 不变。
6. **重复触发（单行面）**：拿已终态行直接调单行收口，落 `REPLAYED` 桶，既不生效也不抛（并发与重跑的正常结局，不是缺陷）。
7. **并发更新**：两线程在同版本快照上同时收口——恰一枚 `CLOSED`，另一枚 `YIELDED` 或 `REPLAYED`；库面 version 只前移一版。「禁止无限循环」在这里是库面可证的事实：+2 即 CAS 谓词失效。
8. **轮次叠加**：新行首轮生效一次，次轮零变化，两轮叠加与一轮同值。
9. **清理与零串表**：按夹具租户精确 DELETE 并回读行数，其余 `two_` 表行数漂移集必须空集。

## 二、逐臂实测结论（引自 EB 证据件原文）

- EB-0 基线快照表数=12，建行 2 行（陈旧臂末次推进 T-2h，在途臂末次推进 T-0）；本代零 DDL，夹具仅两行
- EB-1a bean：端口=[executionRecordRepository]，服务=[executionRecoveryService]，生效阈值=900000ms
- EB-1b 灰度键现值=true（来源＝本类 @TestPropertySource；主配置缺键即关，见 EG-3a／EG-3c 闸）
- EB-2a scanOpen 行数=2（陈旧=1，在途=1），countOpen=2，只读臂动作合计=0，version 前后=0（未变）
- EB-2b 点读判定=STALE_UNFINISHED，version=0，龄期=7200069ms，漂移清单=0 条
- EB-3a 新实例重扫行数=2，生效收口=1，分桶={IN_FLIGHT=1, STALE_UNFINISHED=1, ASSOCIATION_INCOMPLETE=0, NODE_AXIS_DRIFT=0, TERMINAL_CONSISTENT=0, TERMINAL_WITHOUT_STEPS=0}（本臂即「重启后恢复未完成流程」的等价形态：无调度、无启动钩子、须显式调用）
- EB-3b 库面回读 state=EXPIRED，version=1，step_seq=2，事件键形态＝WS-前缀＋32 位十六进制合规，摘要长度=33，推进与建线跨度=120 分钟
- EB-4a 第二轮 scanned=1，closed=0，version 前后=1（未变）
- EB-4b 终态行单行收口结局=REPLAYED，version 仍=1
- EB-5a 并发结局集=[CLOSED, YIELDED]，baseVersion=0 → 收口后 version=1（增量恰 1）
- EB-5b 首轮 closed=1 scanned=2，次轮 closed=0 scanned=1，version 两轮同值=1
- EB-6a two_ 表枚数=12（与基线同值，零新增），三轨列数=16/14/15，本代零 DDL 零改列
- 夹具清理 DELETE 影响行数=4（口径：tenant_id = 'two-fixture-d73-exec'；本轮夹具 run 枚数=4）
- 清理后 two_workflow_state 行数=0，基线=0
- 其余 two_ 表行数漂移集=空集（必须空集，非空即串表）

## 三、单行结局四类（反射现算，与 EB-5a／EB-4b 对账）

- `ExecutionRecoveryService.CloseResult` 枚数 = 4，取值 = [CLOSED, REPLAYED, YIELDED, NODE_UNAVAILABLE]
- 语义分离纪律：`REPLAYED`＝事已由他人完成；`YIELDED`＝本代没做成任何事。两桶合并会掩盖「恢复到底有没有用」，故本代刻意不合并。
- 每行至多一次写尝试：ES 族以假仓储计数钉死 `casCalls == 1`（含判负臂），EB 族以库面 version 增量钉死「并发叠加仍为 1」——两口径互校。

## 四、测试族账（现扫测试源）

| 族 | 文件 | 裸 `@Test` 枚数 | 是否需真库 |
|---|---|---|---|
| ExecutionDeliverablesTest | `ExecutionDeliverablesTest.java` | 4 | 是（D73_BOOT_RUN 门控） |
| ExecutionRecordTest | `ExecutionRecordTest.java` | 26 | 否 |
| ExecutionRecoveryBootTest | `ExecutionRecoveryBootTest.java` | 11 | 是（D73_BOOT_RUN 门控） |
| ExecutionRecoveryServiceTest | `ExecutionRecoveryServiceTest.java` | 13 | 否 |
| ExecutionStructureTest | `ExecutionStructureTest.java` | 12 | 否 |

## 五、臂索引（现扫 boot 测试源，与证据是否本轮产出无关）

- 臂编号集 = [EB-0, EB-1, EB-1a, EB-1b, EB-2, EB-2a, EB-2b, EB-3, EB-3a, EB-3b, EB-4, EB-4a, EB-4b, EB-5, EB-5a, EB-5b, EB-6, EB-6a, EB-9]（19 枚，现扫去重）
- 门控 = `D73_BOOT_RUN=true`；门未开时本件首节状态为 NOT RUN，臂索引仍如实登记（形制与结论分离）
