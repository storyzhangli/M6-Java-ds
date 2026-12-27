# 安全审计用例（D74_AW_WSAO 当日交付物③）

- 本代模块：`D74_AW_WSAO`　批次：`UNKNOWN`　生成件：`ObservDeliverablesTest#renderAuditFile`（册构造口 `ObservFixtures#auditBook`）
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
| A16 | 数据权限 | 真库跨租户读写隔离（门控臂未开） | `NOT_RUN：本族为结构闸与内存账臂，真库臂受 D74_BOOT_RUN 门控，留痕见 docs/evidence/D74/db/boot-observ-trace.md` | `` | 未执行 |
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
| REQUEST_ID_PASS | REQUEST_ID | `req-d74-0001` | 否 | 单行 | 成立 |
| REQUEST_ID_REJECT | REQUEST_ID | `` | 否 | 单行 | 成立 |

- 取样 8 类，成立 8，漂移 0；占位符＝`*****`，截断上界＝2048，三张敏感清单枚数＝{sensitiveHeaders=11, sensitiveFields=15, sensitiveExactFields=6}

## 四、跨轨关联判定矩阵（同一份账的十键，逐实例）

| TraceId | 判定串 |
| --- | --- |
| `3415e43ab7a5a46020869583bfa92ec1` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `f785ed0ef9056d0f1345cb9117514a6d` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `59b18d7bac59468c1427c695e8db6c10` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `4361683e8eba331046cd5df0402709d7` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `a586f4ee32a434179fa7669e640d2340` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `014aa9866df9c75ed3d30c352b8893ed` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |
| `d5c239a8e6f4710b772f2b3b3e9fa318` | `CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK` |

- 账汇总：`记录 65 条／TraceId 桶 7 个（含二跳未解析桶）／发现 1 条（阻断 0、告警 0、事实 1）／来源 真实 0、桩 0、夹具 65；一致性=HELD`
- 机读码命中（仅列命中码，零命中不建行）：WF_OBS_ZERO_DURATION=1
