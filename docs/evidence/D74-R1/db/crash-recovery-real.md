# D74-R1 证据 ｜ P2-2 真实进程崩溃恢复（跨 JVM，kill -9 等价）

- 批次：D74-R1-r3c-run-03（2026-12-27，本地 MySQL 127.0.0.1:3306/ai_db；凭据经环境变量注入，不入本件）
- 工具：`docs/temp_docs/D74/D74R1CrashDriver.java`（两阶段 driver，javac -proc:none 编译至 temp classes；classpath 见 r3c-cp.txt）
- 夹具租户：two-fixture-d74-r3c（独立于 boot 族四租户）

## 1. 形制

真两进程方案（非线程模拟）：

1. **phase1**：`Start-Process java.exe @r3c-p1-args.txt` 起真 Spring Boot 上下文 → 真 approve 建恢复线（outbox→task）→ 续链桩把**关联轴行**（executor 注入的 associationRunId，本轮实测 WFS-b6c186a7…）真推进一格至 RUNNING 半开位 → sleep 停留。
2. 轮询到 `half-open axis set` 行后 600ms，`Stop-Process -Id <pid> -Force`（= kill -9 等价，无 shutdown hook、无事务收尾）；确认 `ALIVE=False`。
3. **phase2**：全新 JVM 按 r3c-p2-args.txt 起上下文，按租户查库定位残行，走在册恢复三件套收口。

## 2. 实测账（logs/D74/r3c-p1c.out.log ＋ r3c-p2c.out.log，UTC）

| 步 | 证据行 | 判定 |
| --- | --- | --- |
| 崩溃点 | phase1 pid=18444；half-open axis assoc=WFS-b6c1…（10:09:18Z） | 半开位成立 |
| 截断 | KILLED pid=18444；ALIVE=False（10:09:19~21Z） | 进程真死 |
| 残局 | phase2 pid=4176：residual=RS PROCESSING try=1/3 ver=1 | 崩溃残行跨进程可见 |
| 租约过期 | lease-backdated rows=1（拨前 claimed_at，等价形在册） | 租约判据可扫 |
| 回收 | **reclaimStale=1** | 跨进程接管成立 |
| 退避到期 | backoff-backdated rows=1（拨前 next_attempt_at，回收行初值=+30s） | 复派可扫 |
| 复派收口 | **dispatchDue=1；finalTask=RS SUCCEEDED try=2/3 ver=4** | 恢复派发成功 |
| 业务轴 | **finalAxis=SUCCEEDED@NAUDIT**（关联轴由恢复链补收口） | 链完成且轴账闭合 |
| 总判定 | **VERIFY=PASS** | P2-2 真跑成立 |

## 3. 清理对账

- phase2 尾部 ctx.close + 夹具自清；随后独立复核四夹具租户（r2/r3/r3-b/r3c）×4 表 residual=**0/0/0/0**（Q.java 直连现算）。

## 4. 过程留痕（迭代教训）

- run-01 崩溃点做在**挂起轴**（pausedRun）上→phase2 finalAxis 读到 RUNNING@NEMIT FAIL：在册半开面是**关联轴（task.resume_run_id）**，挂起轴不由恢复链 executor 收口。run-03 改桩后 PASS。
- 关联轴建行 DuplicateKeyException 容忍路径已被真实触发（上一轮残行复用同推导键）→ 幂等建行形正确。
- dispatchDue 返回值口径=收口 SUCCEEDED 数（非取走数），断言按在册口径写。

## 5. 边界

- 桩替身仅在「业务续链」面（与 boot 族同口径：DB/事务/状态机/派发全真实）；真实应用中该位置为六步链续跑。
- lease/backoff 拨前为在册等价形（避免 15min/30s 墙钟等待），不改变判据语义；如需墙钟版可复跑（driver 支持）。