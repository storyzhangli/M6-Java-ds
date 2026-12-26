# 可观测样例（D73_AW_WSAO 当日交付物①）

- 本代模块：`D73_AW_WSAO`（主题：工作流安全与可观测性；骨架来源：D72 迁移，零 DDL、零 MQ）
- 批次：`D73-R1-F5-final`　生成件：`ObservDeliverablesTest#renderSampleFile`
- 数据源：内存确定性夹具（`ObservFixtures`，TraceId 由 sha256 派生）＋五臂决策矩阵；真库臂留痕另见 `docs/evidence/D73/db/boot-observ-trace.md`
- 数字口径：以下全部枚数、耗时、跳数由本件运行时现算，零手抄、零历史快照

## 一、实例索引

| TraceId | 轨覆盖 | 记录数 | 步骤轨耗时合计 | 运行台账终态 | 关联一致性 |
| --- | --- | --- | --- | --- | --- |
| `a2486527c3b3de6156f00d4e5e68c47e` | 7／9 | 13 | 1776 ms | ANSWERED | HELD |
| `10cda3eebd9b8168328adc6fef1ec72c` | 9／9 | 16 | 5718 ms | ANSWERED | HELD |
| `1dcbb8017ca6176b4019387c69f6d1b4` | 7／9 | 9 | 1063 ms | ANSWERED | HELD |
| `0aba9dd86e05aa661274e348f46cb0f5` | 5／9 | 7 | 838 ms | CLARIFY_REQUIRED | HELD |
| `3418458cd602e70650f68249f134eeda` | 5／9 | 6 | 19 ms | ANSWERED | HELD |
| `b2744562adffa8e6697bbb7ead219194` | 5／9 | 7 | 1031 ms | GENERATION_FAILED | HELD |
| `dac8aab687e5d8bcf37af394ac009c8e` | 5／9 | 7 | 825 ms | REJECTED | HELD |

- 账汇总：`记录 65 条／TraceId 桶 7 个（含二跳未解析桶）／发现 1 条（阻断 0、告警 0、事实 1）／来源 真实 0、桩 0、夹具 65；一致性=HELD`
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`

## 二、逐实例全轨明细

### 样例 1｜TraceId `a2486527c3b3de6156f00d4e5e68c47e`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `a2486527c3b3de6156f00d4e5e68c47e` | `WFR-d20c99ab7238b8b6bba3cfac3c467188` | AUTHZ>AUDIT | 596 ms | 无序数轴 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `a2486527c3b3de6156f00d4e5e68c47e` | `WFR-d20c99ab7238b8b6bba3cfac3c467188` | AUTHZ/GOVERNANCE | 5 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `a2486527c3b3de6156f00d4e5e68c47e` | `WFR-d20c99ab7238b8b6bba3cfac3c467188` | CLASSIFY/INTENT_CLASSIFY | 8 ms | 2 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `a2486527c3b3de6156f00d4e5e68c47e` | `WFR-d20c99ab7238b8b6bba3cfac3c467188` | CONTEXT_LOAD/EVIDENCE_RETRIEVAL | 120 ms | 3 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `a2486527c3b3de6156f00d4e5e68c47e` | `WFR-d20c99ab7238b8b6bba3cfac3c467188` | RETRIEVE/EVIDENCE_RETRIEVAL | 90 ms | 4 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `a2486527c3b3de6156f00d4e5e68c47e` | `WFR-d20c99ab7238b8b6bba3cfac3c467188` | RISK_GATE/GOVERNANCE | 10 ms | 5 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `a2486527c3b3de6156f00d4e5e68c47e` | `WFR-d20c99ab7238b8b6bba3cfac3c467188` | EMIT/ANSWER_GENERATION | 260 ms | 6 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `a2486527c3b3de6156f00d4e5e68c47e` | `WFR-d20c99ab7238b8b6bba3cfac3c467188` | AUDIT/GOVERNANCE | 3 ms | 7 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 状态机 | `a2486527c3b3de6156f00d4e5e68c47e` | `WFR-d20c99ab7238b8b6bba3cfac3c467188` | AUDIT | 596 ms | 7 | SUCCEEDED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 工具台账 | `a2486527c3b3de6156f00d4e5e68c47e` | `WFR-d20c99ab7238b8b6bba3cfac3c467188` | search_fault_manual | 88 ms | 2 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 路由决策 | `a2486527c3b3de6156f00d4e5e68c47e` | — | RAG_WITH_APPROVAL | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 审批单 | `a2486527c3b3de6156f00d4e5e68c47e` | — | TKT-a2486527 | 无耗时轴 | 无序数轴 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 工单草稿 | `（经 draft_id 二跳）` | `WFR-d20c99ab7238b8b6bba3cfac3c467188` | DR-b59b6f7d903a9b57c4369b11900e0bfe | 无耗时轴 | 无序数轴 | EMITTED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）＋审批单（直轴）＋工单草稿（二跳轴）；未覆盖：续跑任务／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 2｜TraceId `10cda3eebd9b8168328adc6fef1ec72c`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | AUTHZ>AUDIT | 1840 ms | 无序数轴 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | AUTHZ/GOVERNANCE | 6 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | CLASSIFY/INTENT_CLASSIFY | 9 ms | 2 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | CONTEXT_LOAD/EVIDENCE_RETRIEVAL | 131 ms | 3 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | RETRIEVE/EVIDENCE_RETRIEVAL | 96 ms | 4 | TOOL_EMPTY | `NO_EVIDENCE` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | RISK_GATE/GOVERNANCE | 11 ms | 5 | PENDING_APPROVAL | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | APPROVAL/GOVERNANCE | 0 ms | 6 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | EMIT/ANSWER_GENERATION | 640 ms | 7 | GENERATION_FAILED | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | AUDIT/GOVERNANCE | 4 ms | 8 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 状态机 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | AUDIT | 1840 ms | 8 | SUCCEEDED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 工具台账 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | create_ticket_draft | 41 ms | 1 | TOOL_EMPTY | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 路由决策 | `10cda3eebd9b8168328adc6fef1ec72c` | — | TOOL_WITH_APPROVAL | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 审批单 | `10cda3eebd9b8168328adc6fef1ec72c` | — | TKT-10cda3ee | 无耗时轴 | 无序数轴 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 续跑任务 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | RST-10cda3ee/1 | 1100 ms | 1 | DONE | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 恢复尝试 | `10cda3eebd9b8168328adc6fef1ec72c` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | source_code=redrive ＋ failed_node=EMIT | 无耗时轴 | 1 | RETRY | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 工单草稿 | `（经 draft_id 二跳）` | `WFR-aceae503b1bd8633e8a940aa555d1e4d` | DR-10cda3ee | 无耗时轴 | 无序数轴 | EMITTED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）＋审批单（直轴）＋续跑任务（直轴）＋工单草稿（二跳轴）＋恢复尝试（二跳轴）（全覆盖 9／9）
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 3｜TraceId `1dcbb8017ca6176b4019387c69f6d1b4`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `1dcbb8017ca6176b4019387c69f6d1b4` | `WFR-591f95386b9a35747d3d069eaccabfe8` | AUTHZ>EMIT | 325 ms | 无序数轴 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `1dcbb8017ca6176b4019387c69f6d1b4` | `WFR-591f95386b9a35747d3d069eaccabfe8` | AUTHZ/GOVERNANCE | 5 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `1dcbb8017ca6176b4019387c69f6d1b4` | `WFR-591f95386b9a35747d3d069eaccabfe8` | RETRIEVE/EVIDENCE_RETRIEVAL | 80 ms | 2 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `1dcbb8017ca6176b4019387c69f6d1b4` | `WFR-591f95386b9a35747d3d069eaccabfe8` | EMIT/ANSWER_GENERATION | 240 ms | 3 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 状态机 | `1dcbb8017ca6176b4019387c69f6d1b4` | `WFR-591f95386b9a35747d3d069eaccabfe8` | AUDIT | 325 ms | 3 | SUCCEEDED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 工具台账 | `1dcbb8017ca6176b4019387c69f6d1b4` | `WFR-591f95386b9a35747d3d069eaccabfe8` | search_fault_manual | 88 ms | 1 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 路由决策 | `1dcbb8017ca6176b4019387c69f6d1b4` | — | RAG_DIRECT | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 审批单 | `1dcbb8017ca6176b4019387c69f6d1b4` | — | TKT-1dcbb801 | 无耗时轴 | 无序数轴 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 工单草稿 | `（经 draft_id 二跳）` | `WFR-591f95386b9a35747d3d069eaccabfe8` | DR-1dcbb801 | 无耗时轴 | 无序数轴 | EMITTED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）＋审批单（直轴）＋工单草稿（二跳轴）；未覆盖：续跑任务／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 4｜TraceId `0aba9dd86e05aa661274e348f46cb0f5`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `0aba9dd86e05aa661274e348f46cb0f5` | `WFR-32395945485bf6d08e2c0d2a66f43393` | AUTHZ>EMIT | 256 ms | 无序数轴 | CLARIFY_REQUIRED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `0aba9dd86e05aa661274e348f46cb0f5` | `WFR-32395945485bf6d08e2c0d2a66f43393` | AUTHZ/GOVERNANCE | 6 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `0aba9dd86e05aa661274e348f46cb0f5` | `WFR-32395945485bf6d08e2c0d2a66f43393` | RETRIEVE/EVIDENCE_RETRIEVAL | 70 ms | 2 | TOOL_EMPTY | `NO_EVIDENCE` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `0aba9dd86e05aa661274e348f46cb0f5` | `WFR-32395945485bf6d08e2c0d2a66f43393` | EMIT/ANSWER_GENERATION | 180 ms | 3 | CLARIFY_REQUIRED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 状态机 | `0aba9dd86e05aa661274e348f46cb0f5` | `WFR-32395945485bf6d08e2c0d2a66f43393` | AUDIT | 256 ms | 3 | SUCCEEDED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 工具台账 | `0aba9dd86e05aa661274e348f46cb0f5` | `WFR-32395945485bf6d08e2c0d2a66f43393` | search_fault_manual | 70 ms | 1 | TOOL_EMPTY | `NO_EVIDENCE` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 路由决策 | `0aba9dd86e05aa661274e348f46cb0f5` | — | CLARIFY | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）；未覆盖：审批单／续跑任务／工单草稿／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 5｜TraceId `3418458cd602e70650f68249f134eeda`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `3418458cd602e70650f68249f134eeda` | `WFR-5fd35d60c81eb37997e55d1c46e74ca9` | AUTHZ>AUDIT | 6 ms | 无序数轴 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `3418458cd602e70650f68249f134eeda` | `WFR-5fd35d60c81eb37997e55d1c46e74ca9` | AUTHZ/GOVERNANCE | 4 ms | 1 | DENIED | `TOOL_DENIED_SCOPE` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `3418458cd602e70650f68249f134eeda` | `WFR-5fd35d60c81eb37997e55d1c46e74ca9` | AUDIT/GOVERNANCE | 2 ms | 2 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 状态机 | `3418458cd602e70650f68249f134eeda` | `WFR-5fd35d60c81eb37997e55d1c46e74ca9` | AUDIT | 6 ms | 2 | FAILED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 工具台账 | `3418458cd602e70650f68249f134eeda` | `WFR-5fd35d60c81eb37997e55d1c46e74ca9` | query_device_status | 1 ms | 1 | DENIED | `TOOL_DENIED_SCOPE` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 路由决策 | `3418458cd602e70650f68249f134eeda` | — | DENY | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）；未覆盖：审批单／续跑任务／工单草稿／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 6｜TraceId `b2744562adffa8e6697bbb7ead219194`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `b2744562adffa8e6697bbb7ead219194` | `WFR-448fadb2b0895bd68ce6f7fae4005907` | AUTHZ>EMIT | 312 ms | 无序数轴 | GENERATION_FAILED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `b2744562adffa8e6697bbb7ead219194` | `WFR-448fadb2b0895bd68ce6f7fae4005907` | AUTHZ/GOVERNANCE | 7 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `b2744562adffa8e6697bbb7ead219194` | `WFR-448fadb2b0895bd68ce6f7fae4005907` | RETRIEVE/EVIDENCE_RETRIEVAL | 95 ms | 2 | TOOL_EMPTY | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `b2744562adffa8e6697bbb7ead219194` | `WFR-448fadb2b0895bd68ce6f7fae4005907` | EMIT/ANSWER_GENERATION | 210 ms | 3 | GENERATION_FAILED | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 状态机 | `b2744562adffa8e6697bbb7ead219194` | `WFR-448fadb2b0895bd68ce6f7fae4005907` | AUDIT | 312 ms | 3 | FAILED | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 工具台账 | `b2744562adffa8e6697bbb7ead219194` | `WFR-448fadb2b0895bd68ce6f7fae4005907` | search_fault_manual | 95 ms | 2 | TOOL_ERROR | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 路由决策 | `b2744562adffa8e6697bbb7ead219194` | — | RAG_WITH_APPROVAL | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）；未覆盖：审批单／续跑任务／工单草稿／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 7｜TraceId `dac8aab687e5d8bcf37af394ac009c8e`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `dac8aab687e5d8bcf37af394ac009c8e` | `WFR-0a265cfbb5aca9dc580aeb6b8a8bfb47` | AUTHZ>EMIT | 275 ms | 无序数轴 | REJECTED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `dac8aab687e5d8bcf37af394ac009c8e` | `WFR-0a265cfbb5aca9dc580aeb6b8a8bfb47` | AUTHZ/GOVERNANCE | 5 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `dac8aab687e5d8bcf37af394ac009c8e` | `WFR-0a265cfbb5aca9dc580aeb6b8a8bfb47` | CONTEXT_LOAD/EVIDENCE_RETRIEVAL | 120 ms | 2 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 主链步骤 | `dac8aab687e5d8bcf37af394ac009c8e` | `WFR-0a265cfbb5aca9dc580aeb6b8a8bfb47` | EMIT/ANSWER_GENERATION | 150 ms | 3 | REJECTED | `APPROVAL_TICKET_EXPIRED` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 状态机 | `dac8aab687e5d8bcf37af394ac009c8e` | `WFR-0a265cfbb5aca9dc580aeb6b8a8bfb47` | AUDIT | 275 ms | 3 | EXPIRED | `APPROVAL_TICKET_EXPIRED` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | obs-u1 | 测试夹具 |
| 审批单 | `dac8aab687e5d8bcf37af394ac009c8e` | — | TKT-dac8aab6 | 无耗时轴 | 无序数轴 | REJECTED | `APPROVAL_TICKET_EXPIRED` | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |
| 工单草稿 | `（经 draft_id 二跳）` | `WFR-0a265cfbb5aca9dc580aeb6b8a8bfb47` | DR-dac8aab6 | 无耗时轴 | 无序数轴 | EMITTED | — | 服务端可信 | 已脱敏 | two-fixture-d73-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋审批单（直轴）＋工单草稿（二跳轴）；未覆盖：工具台账／路由决策／续跑任务／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

## 三、轨册（可观测落点的唯一权威）

| 轨 | 库面落点 | 关联轴 | 桥接键 | 耗时轴来源 | 序号轴来源 | 自带 user_id |
| --- | --- | --- | --- | --- | --- | --- |
| RUN（运行台账） | `two_workflow_run` | DIRECT | — | started_at→finished_at | 无序数轴 | 是 |
| STEP（主链步骤） | `two_mainline_step` | DIRECT | — | started_at→finished_at | step_seq | 否 |
| STATE（状态机） | `two_workflow_state` | DIRECT | — | started_at→updated_at（跨度） | step_seq | 是 |
| TOOL（工具台账） | `docs/temp_docs/D73/tool-ledger.jsonl（ToolCallLedgerEntry 21 列，权威源）＋tool-exec-record.jsonl（ToolExecutionRecord 15 分量，仅补 attempt_count）` | DIRECT | — | elapsedMillis（tool-ledger.jsonl 的 ToolCallLedgerEntry.elapsedMillis，R1 改权威源） | attemptCount（补充源 tool-exec-record.jsonl，权威源 21 列无重试计数） | 否 |
| ROUTE（路由决策） | `two_route_decision` | DIRECT | — | 无耗时轴 | 无序数轴 | 否 |
| APPROVAL（审批单） | `two_ticket_approval` | DIRECT | — | 无耗时轴 | 无序数轴 | 否 |
| RESUME（续跑任务） | `two_approval_resume_task` | DIRECT | — | claimed_at→finished_at | attempt_no | 否 |
| DRAFT（工单草稿） | `two_ticket_draft` | BRIDGE | `draft_id` | 无耗时轴 | 无序数轴 | 否 |
| RECOVERY（恢复尝试） | `two_workflow_recovery` | BRIDGE | `run_id` | 无耗时轴 | attempt_no | 否 |

- 轨数：9（直轴 7／二跳 2）
- 步骤名取值口径与状态轴权威枚举逐轨登记于 `ObservTrack`，本件不复述常量值

<!-- D73-R1-RUNTIME-BEGIN -->

## 真实执行段（R1·boot 臂真库读出，非夹具）

- 生成者：`ObservRuntimeBootTest`（`D73_BOOT_RUN=true`）；批次：`D73-R1-F5-final`。
- 关联号：`c090256a565cf7972df8ee33bc46a9fb`；出数轨 STEP、STATE、TOOL、ROUTE、RECOVERY；缺数轨 RUN、APPROVAL、RESUME、DRAFT；异租户拒读行数=0。
- 下表来源列逐条标 `RUNTIME`（读自 MySQL 在册九表与工具台账文件），与本件上文夹具段分栏；同轴混装会被 `SOURCE_MIXED`（BLOCK）打红。

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 主链步骤 | `c090256a565cf7972df8ee33bc46a9fb` | `WFS-868182e3a7e94b4885c8ee464f9648b9` | AUTHZ/INPUT_VALIDATE | 0 ms | 1 | ANSWER | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | — | 真实运行 |
| 主链步骤 | `c090256a565cf7972df8ee33bc46a9fb` | `WFS-868182e3a7e94b4885c8ee464f9648b9` | CLASSIFY/INTENT_CLASSIFY | 0 ms | 2 | CLARIFY | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | — | 真实运行 |
| 主链步骤 | `c090256a565cf7972df8ee33bc46a9fb` | `WFS-868182e3a7e94b4885c8ee464f9648b9` | CONTEXT_LOAD/EVIDENCE_RETRIEVAL | 51 ms | 3 | CLARIFY | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | — | 真实运行 |
| 主链步骤 | `c090256a565cf7972df8ee33bc46a9fb` | `WFS-868182e3a7e94b4885c8ee464f9648b9` | EMIT/ANSWER_GENERATION | 0 ms | 4 | CLARIFY | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | — | 真实运行 |
| 主链步骤 | `c090256a565cf7972df8ee33bc46a9fb` | `WFS-868182e3a7e94b4885c8ee464f9648b9` | AUDIT/GOVERNANCE | 16 ms | 5 | ANSWER | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | — | 真实运行 |
| 状态机 | `c090256a565cf7972df8ee33bc46a9fb` | `WFS-868182e3a7e94b4885c8ee464f9648b9` | AUDIT | 142 ms | 6 | SUCCEEDED | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 路由决策 | `c090256a565cf7972df8ee33bc46a9fb` | — | KNOWLEDGE_QA／ANSWER | 无耗时轴 | 无序数轴 | ANSWER | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | — | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 51 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 53 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 71 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 42 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 64 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 77 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 68 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 55 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 72 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 83 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 58 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 工具台账 | `c090256a565cf7972df8ee33bc46a9fb` | — | search_fault_manual | 6 ms | 1 | OK | — | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | two-fixture-d73-ri-user-a | 真实运行 |
| 恢复尝试 | `（经 run_id 二跳）` | `WFS-0aeaecc746a2a47356fd51439be4495b` | EVIDENCE_EMPTY／RETRIEVE | 无耗时轴 | 1 | FAILED | `NO_EVIDENCE` | 服务端可信 | 已脱敏 | two-fixture-d73-ri-a | — | 真实运行 |

- 记录行数（统计口径：本臂 `RuntimeObservationAdapter#observe` 实返行数）=20。
- 缺数轨原因（逐轨取自降级台账，禁把缺数读成零命中即通过）：降级 10 条（关联键零行 4、关联轴不符 6）。
- 在册边界：`two_workflow_run` 在产线无写入方（DEC-R1-16），故 RUN 轨缺数属预期；TOOL 轨需两份 JSONL 同 traceId 成行，本臂未驱动真实工具调用即落缺数原因。

<!-- D73-R1-RUNTIME-END -->
