# 安全审计用例（D73_AW_WSAO 当日交付物③）

- 本代模块：`D73_AW_WSAO`　批次：`D73-R1-F5-final`　生成件：`ObservDeliverablesTest#renderAuditFile`（册构造口 `ObservFixtures#auditBook`）
- 判定：成立 17／漂移 5／未执行 1；轴覆盖 6/6
- 判定三态口径：成立＝期望与实算逐字相等；漂移＝本册的**反例自检**与产品缺陷同形，故凡用例名前缀为「反例自检」者，其期望值取自在册契约、实算值取自**故意变异的记录集**，出现漂移属预期（证明本册不会一律判通过）；未执行＝结构性排除，须在结项汇报逐条给原因。

## 一、按轴汇总

| 审计轴 | 成立 | 漂移 | 未执行 |
| --- | --- | --- | --- |
| 跨请求关联 | 4 | 1 | 0 |
| 日志脱敏 | 3 | 1 | 0 |
| 执行轮数 | 3 | 1 | 0 |
| 数据权限 | 2 | 1 | 1 |
| 关联轴形制 | 3 | 0 | 0 |
| 状态与耗时轴 | 2 | 1 | 0 |

## 二、逐用例对账

| 用例 | 轴 | 名称 | 期望 | 实算 | 判定 |
| --- | --- | --- | --- | --- | --- |
| A01 | 跨请求关联 | 健康实例跨轨属主一致 | `OK` | `OK` | 成立 |
| A02 | 跨请求关联 | 双实例账 run 绑定一致 | `OK` | `OK` | 成立 |
| A03 | 跨请求关联 | 二跳记录全部解析出入 | `RESOLVED` | `RESOLVED` | 成立 |
| A04 | 跨请求关联 | 同 TraceId 跨请求关联可反查 | `2` | `2` | 成立 |
| A05 | 关联轴形制 | 关联轴形制：直轴 7／二跳 2／无轴 0 | `7／2／0` | `7／2／0` | 成立 |
| A06 | 关联轴形制 | 带耗时轴轨数＝5（RUN/STEP/STATE/TOOL/RESUME） | `5` | `5` | 成立 |
| A07 | 关联轴形制 | 带序号轴轨数＝5（STEP/STATE/TOOL/RESUME/RECOVERY） | `5` | `5` | 成立 |
| A08 | 日志脱敏 | 失败码摘要一律经脱敏口 | `OK` | `OK` | 成立 |
| A09 | 日志脱敏 | 脱敏六类取样零漂移 | `6／0` | `6／0` | 成立 |
| A10 | 日志脱敏 | 非法 JSON 正文不回显原文 | `UNPARSEABLE_SAFE` | `UNPARSEABLE_SAFE` | 成立 |
| A11 | 执行轮数 | 恢复轮数不越过在册上界 | `OK` | `OK` | 成立 |
| A12 | 执行轮数 | 恢复实例实测轮数＝1（≤ 在册上界 cap＋1＝2） | `1` | `1` | 成立 |
| A13 | 执行轮数 | 健康实例步骤序号连续 1..7 | `7` | `7` | 成立 |
| A14 | 数据权限 | 身份来源全部服务端可信 | `OK` | `OK` | 成立 |
| A15 | 数据权限 | 库面自带 user_id 的轨＝2（run/state） | `2` | `2` | 成立 |
| A16 | 数据权限 | 真库跨租户读写隔离（门控臂未开） | `NOT_RUN：本族为结构闸与内存账臂，真库臂受 D73_BOOT_RUN 门控，留痕见 docs/evidence/D73/db/boot-observ-trace.md` | `` | 未执行 |
| A17 | 状态与耗时轴 | 健康实例轨迹闭合（序号／衔接／终态） | `HELD` | `HELD` | 成立 |
| A18 | 状态与耗时轴 | 恢复实例轨迹含失败后继续形制 | `1` | `1` | 成立 |
| A19 | 跨请求关联 | 反例自检：租户串号必须被关联轴判红 | `OK` | `BLOCK(1)` | 漂移 |
| A20 | 执行轮数 | 反例自检：越界重驱必须被轮数轴判红 | `OK` | `BLOCK(1)` | 漂移 |
| A21 | 日志脱敏 | 反例自检：未脱敏失败摘要必须被脱敏轴判红 | `OK` | `BLOCK(1)` | 漂移 |
| A22 | 数据权限 | 反例自检：客户端自报身份必须被权限轴判红 | `OK` | `BLOCK(1)` | 漂移 |
| A23 | 状态与耗时轴 | 反例自检：终态与运行台账失配必须被轨迹件判红 | `HELD` | `DRIFT` | 漂移 |

## 三、日志脱敏取样（对在册 LogMaskingUtils 现算，本代不复刻规则）

| 取样 | 轴 | 在册口输出 | 截断 | 单行 | 判定 |
| --- | --- | --- | --- | --- | --- |
| HEADER_SANITIZE | HEADER | `{Authorization=*****, X-Api-Key=*****, Cookie=*****, Content-Type=application/json}` | 否 | 单行 | 成立 |
| QUERY_SANITIZE | QUERY | `deviceId=D-1&token=*****&page=2` | 否 | 单行 | 成立 |
| BODY_MASK | BODY | `{"deviceId":"D-1","token":"*****","prompt":"*****","contentType":"application/json"}` | 否 | 单行 | 成立 |
| JSON_LINE | JSON_LINE | `{"event":"CONTROLLER_ACCESS","traceId":"0123456789abcdef0123456789abcdef","args":"{\"password\":\"*****\"}"}` | 否 | 单行 | 成立 |
| BODY_TRUNCATE_4096 | TRUNCATE | `{"v":"yyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyy…` | 是 | 单行 | 成立 |
| BODY_UNPARSEABLE | BODY | `<unparseable body, length=19>` | 否 | 单行 | 成立 |
| REQUEST_ID_PASS | REQUEST_ID | `req-d73-0001` | 否 | 单行 | 成立 |
| REQUEST_ID_REJECT | REQUEST_ID | `` | 否 | 单行 | 成立 |

- 取样 8 类，成立 8，漂移 0；占位符＝`*****`，截断上界＝2048，三张敏感清单枚数＝{sensitiveHeaders=11, sensitiveFields=15, sensitiveExactFields=6}

## 四、跨轨关联判定矩阵（同一份账的十键，逐实例）

| TraceId | 判定串 |
| --- | --- |
| `a2486527c3b3de6156f00d4e5e68c47e` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `10cda3eebd9b8168328adc6fef1ec72c` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `1dcbb8017ca6176b4019387c69f6d1b4` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `0aba9dd86e05aa661274e348f46cb0f5` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `3418458cd602e70650f68249f134eeda` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `b2744562adffa8e6697bbb7ead219194` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `dac8aab687e5d8bcf37af394ac009c8e` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |

- 账汇总：`记录 65 条／TraceId 桶 7 个（含二跳未解析桶）／发现 1 条（阻断 0、告警 0、事实 1）／来源 真实 0、桩 0、夹具 65；一致性=HELD`
- 机读码命中（仅列命中码，零命中不建行）：WF_OBS_ZERO_DURATION=1

<!-- D73-R1-RUNTIME-BEGIN -->

## 真实执行段（R1·真库与真 HTTP 出口的审计用例）

- 身份链为真实过滤器链：`AuthContextFilter` ＋ `AccessGuard`，凭据表 `two_auth_principal` 现插两枚合成 principal（token 明文只在测试进程内存，库面存 SHA-256，本件零凭据明文与零摘要）。
- 观测口真链路记录行数（统计口径：`RuntimeObservationAdapter#observe` 实返）=19；异租户被拒读行数=0。

| 用例 | 动作 | 期望（在册口径） | 本臂实测来源 |
| --- | --- | --- | --- |
| SA-R1-01 | B 租户凭据读 A 租户 run 的观测 | HTTP 200＋业务码 4001＋`OBS_FORBIDDEN_OR_ABSENT`，与「不存在」同码同文案（不泄露存在性） | RI-04 |
| SA-R1-02 | 查询参数自报身份（8 枚键名逐一注入） | 显式拒绝＋`OBS_IDENTITY_FORBIDDEN`，服务端凭据优先 | RI-05 |
| SA-R1-03 | 匿名／未知凭据访问观测口 | `AUTH_REQUIRED`／`AUTH_INVALID`，fail-closed 无数据回显 | RI-06 |
| SA-R1-04 | 双租户行数对账 | `countByTenant` A／B 分别计数，无缺谓词串读 | RI-07 |
| SA-R1-05 | 伪造入站 TraceId（SQL 元字符／他租户字面） | 过清洗后重铸，库面零原文行，落库租户不出凭据租户 | RI-11 |
| SA-R1-06 | 后台批量派发跨租户扫描 | 异租户到期行不认领、不改态、不计数 | RR-06 |
| SA-R1-07 | 真实日志出口脱敏（敏感头变体／query 凭据键／超长体） | 凭据原文零出现，掩码占位与截断标记在场 | OH-01、OH-06、OH-07、OH-09 |
| SA-R1-08 | 可见性判据放宽到任一带租户比对的生产轨后 | 属主可读、越权仍同码拒绝（放宽不得放松越权面） | RI-13 |

### 数据权限与在册边界（须读成边界，禁读成通过）

- 九轨仓储的 `findBy*` 多数**不带租户谓词**（本轮现扫事实）。本轮把边界强制在新查询口与适配器（逐行 `tenant_id` 比对＋拒读计数），未改端口签名（DEC-R1-08／DEC-R1-15）。
- `ResumeTaskRepository#reclaimStale` 无库级租户谓词：本轮只在派发侧新增重载`dispatchDue(limit, operator, trustedTenantId)` 做 Java 侧收敛，库级谓词属端口变更，列**待授权**。
- `two_ticket_draft` 无 `trace_id`/`run_id` 列，DRAFT 轨走 `findByKey(draftId)`二跳（`draftId` 与幂等键同值的在册口径）；`two_workflow_recovery` 读侧只开链轴。
- `two_workflow_run` 生产零写入方（DEC-R1-16）：RUN 轨在真链路下为缺数，本段所有跨请求关联证据改绑 `two_mainline_step`／`two_workflow_state`／`two_route_decision` 三张确有写入方的表。

<!-- D73-R1-RUNTIME-END -->
