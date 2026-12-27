# 可观测样例（D74_AW_WSAO 当日交付物①）

- 本代模块：`D74_AW_WSAO`（主题：工作流安全与可观测性；骨架来源：D72 迁移，零 DDL、零 MQ）
- 批次：`UNKNOWN`　生成件：`ObservDeliverablesTest#renderSampleFile`
- 数据源：内存确定性夹具（`ObservFixtures`，TraceId 由 sha256 派生）＋五臂决策矩阵；真库臂留痕另见 `docs/evidence/D74/db/boot-observ-trace.md`
- 数字口径：以下全部枚数、耗时、跳数由本件运行时现算，零手抄、零历史快照

## 一、实例索引

| TraceId | 轨覆盖 | 记录数 | 步骤轨耗时合计 | 运行台账终态 | 关联一致性 |
| --- | --- | --- | --- | --- | --- |
| `3415e43ab7a5a46020869583bfa92ec1` | 7／9 | 13 | 1776 ms | ANSWERED | HELD |
| `f785ed0ef9056d0f1345cb9117514a6d` | 9／9 | 16 | 5718 ms | ANSWERED | HELD |
| `59b18d7bac59468c1427c695e8db6c10` | 7／9 | 9 | 1063 ms | ANSWERED | HELD |
| `4361683e8eba331046cd5df0402709d7` | 5／9 | 7 | 838 ms | CLARIFY_REQUIRED | HELD |
| `a586f4ee32a434179fa7669e640d2340` | 5／9 | 6 | 19 ms | ANSWERED | HELD |
| `014aa9866df9c75ed3d30c352b8893ed` | 5／9 | 7 | 1031 ms | GENERATION_FAILED | HELD |
| `d5c239a8e6f4710b772f2b3b3e9fa318` | 5／9 | 7 | 825 ms | REJECTED | HELD |

- 账汇总：`记录 65 条／TraceId 桶 7 个（含二跳未解析桶）／发现 1 条（阻断 0、告警 0、事实 1）／来源 真实 0、桩 0、夹具 65；一致性=HELD`
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`

## 二、逐实例全轨明细

### 样例 1｜TraceId `3415e43ab7a5a46020869583bfa92ec1`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `3415e43ab7a5a46020869583bfa92ec1` | `WFR-1586b3de5a4e1c061e169faf86b2e70f` | AUTHZ>AUDIT | 596 ms | 无序数轴 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `3415e43ab7a5a46020869583bfa92ec1` | `WFR-1586b3de5a4e1c061e169faf86b2e70f` | AUTHZ/GOVERNANCE | 5 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `3415e43ab7a5a46020869583bfa92ec1` | `WFR-1586b3de5a4e1c061e169faf86b2e70f` | CLASSIFY/INTENT_CLASSIFY | 8 ms | 2 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `3415e43ab7a5a46020869583bfa92ec1` | `WFR-1586b3de5a4e1c061e169faf86b2e70f` | CONTEXT_LOAD/EVIDENCE_RETRIEVAL | 120 ms | 3 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `3415e43ab7a5a46020869583bfa92ec1` | `WFR-1586b3de5a4e1c061e169faf86b2e70f` | RETRIEVE/EVIDENCE_RETRIEVAL | 90 ms | 4 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `3415e43ab7a5a46020869583bfa92ec1` | `WFR-1586b3de5a4e1c061e169faf86b2e70f` | RISK_GATE/GOVERNANCE | 10 ms | 5 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `3415e43ab7a5a46020869583bfa92ec1` | `WFR-1586b3de5a4e1c061e169faf86b2e70f` | EMIT/ANSWER_GENERATION | 260 ms | 6 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `3415e43ab7a5a46020869583bfa92ec1` | `WFR-1586b3de5a4e1c061e169faf86b2e70f` | AUDIT/GOVERNANCE | 3 ms | 7 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 状态机 | `3415e43ab7a5a46020869583bfa92ec1` | `WFR-1586b3de5a4e1c061e169faf86b2e70f` | AUDIT | 596 ms | 7 | SUCCEEDED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 工具台账 | `3415e43ab7a5a46020869583bfa92ec1` | `WFR-1586b3de5a4e1c061e169faf86b2e70f` | search_fault_manual | 88 ms | 2 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 路由决策 | `3415e43ab7a5a46020869583bfa92ec1` | — | RAG_WITH_APPROVAL | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 审批单 | `3415e43ab7a5a46020869583bfa92ec1` | — | TKT-3415e43a | 无耗时轴 | 无序数轴 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 工单草稿 | `（经 draft_id 二跳）` | `WFR-1586b3de5a4e1c061e169faf86b2e70f` | DR-4c1015b4338eaf0c07b8d33b25cf572b | 无耗时轴 | 无序数轴 | EMITTED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）＋审批单（直轴）＋工单草稿（二跳轴）；未覆盖：续跑任务／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 2｜TraceId `f785ed0ef9056d0f1345cb9117514a6d`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | AUTHZ>AUDIT | 1840 ms | 无序数轴 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | AUTHZ/GOVERNANCE | 6 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | CLASSIFY/INTENT_CLASSIFY | 9 ms | 2 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | CONTEXT_LOAD/EVIDENCE_RETRIEVAL | 131 ms | 3 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | RETRIEVE/EVIDENCE_RETRIEVAL | 96 ms | 4 | TOOL_EMPTY | `NO_EVIDENCE` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | RISK_GATE/GOVERNANCE | 11 ms | 5 | PENDING_APPROVAL | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | APPROVAL/GOVERNANCE | 0 ms | 6 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | EMIT/ANSWER_GENERATION | 640 ms | 7 | GENERATION_FAILED | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | AUDIT/GOVERNANCE | 4 ms | 8 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 状态机 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | AUDIT | 1840 ms | 8 | SUCCEEDED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 工具台账 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | create_ticket_draft | 41 ms | 1 | TOOL_EMPTY | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 路由决策 | `f785ed0ef9056d0f1345cb9117514a6d` | — | TOOL_WITH_APPROVAL | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 审批单 | `f785ed0ef9056d0f1345cb9117514a6d` | — | TKT-f785ed0e | 无耗时轴 | 无序数轴 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 续跑任务 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | RST-f785ed0e/1 | 1100 ms | 1 | DONE | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 恢复尝试 | `f785ed0ef9056d0f1345cb9117514a6d` | `WFR-f202c332f75f8cd361da9bdc898f926c` | source_code=redrive ＋ failed_node=EMIT | 无耗时轴 | 1 | RETRY | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 工单草稿 | `（经 draft_id 二跳）` | `WFR-f202c332f75f8cd361da9bdc898f926c` | DR-f785ed0e | 无耗时轴 | 无序数轴 | EMITTED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）＋审批单（直轴）＋续跑任务（直轴）＋工单草稿（二跳轴）＋恢复尝试（二跳轴）（全覆盖 9／9）
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 3｜TraceId `59b18d7bac59468c1427c695e8db6c10`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `59b18d7bac59468c1427c695e8db6c10` | `WFR-08d0007656622f5288f922e59037ddff` | AUTHZ>EMIT | 325 ms | 无序数轴 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `59b18d7bac59468c1427c695e8db6c10` | `WFR-08d0007656622f5288f922e59037ddff` | AUTHZ/GOVERNANCE | 5 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `59b18d7bac59468c1427c695e8db6c10` | `WFR-08d0007656622f5288f922e59037ddff` | RETRIEVE/EVIDENCE_RETRIEVAL | 80 ms | 2 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `59b18d7bac59468c1427c695e8db6c10` | `WFR-08d0007656622f5288f922e59037ddff` | EMIT/ANSWER_GENERATION | 240 ms | 3 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 状态机 | `59b18d7bac59468c1427c695e8db6c10` | `WFR-08d0007656622f5288f922e59037ddff` | AUDIT | 325 ms | 3 | SUCCEEDED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 工具台账 | `59b18d7bac59468c1427c695e8db6c10` | `WFR-08d0007656622f5288f922e59037ddff` | search_fault_manual | 88 ms | 1 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 路由决策 | `59b18d7bac59468c1427c695e8db6c10` | — | RAG_DIRECT | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 审批单 | `59b18d7bac59468c1427c695e8db6c10` | — | TKT-59b18d7b | 无耗时轴 | 无序数轴 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 工单草稿 | `（经 draft_id 二跳）` | `WFR-08d0007656622f5288f922e59037ddff` | DR-59b18d7b | 无耗时轴 | 无序数轴 | EMITTED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）＋审批单（直轴）＋工单草稿（二跳轴）；未覆盖：续跑任务／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 4｜TraceId `4361683e8eba331046cd5df0402709d7`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `4361683e8eba331046cd5df0402709d7` | `WFR-c9cd16ac35823c04cd446373f2795a80` | AUTHZ>EMIT | 256 ms | 无序数轴 | CLARIFY_REQUIRED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `4361683e8eba331046cd5df0402709d7` | `WFR-c9cd16ac35823c04cd446373f2795a80` | AUTHZ/GOVERNANCE | 6 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `4361683e8eba331046cd5df0402709d7` | `WFR-c9cd16ac35823c04cd446373f2795a80` | RETRIEVE/EVIDENCE_RETRIEVAL | 70 ms | 2 | TOOL_EMPTY | `NO_EVIDENCE` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `4361683e8eba331046cd5df0402709d7` | `WFR-c9cd16ac35823c04cd446373f2795a80` | EMIT/ANSWER_GENERATION | 180 ms | 3 | CLARIFY_REQUIRED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 状态机 | `4361683e8eba331046cd5df0402709d7` | `WFR-c9cd16ac35823c04cd446373f2795a80` | AUDIT | 256 ms | 3 | SUCCEEDED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 工具台账 | `4361683e8eba331046cd5df0402709d7` | `WFR-c9cd16ac35823c04cd446373f2795a80` | search_fault_manual | 70 ms | 1 | TOOL_EMPTY | `NO_EVIDENCE` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 路由决策 | `4361683e8eba331046cd5df0402709d7` | — | CLARIFY | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）；未覆盖：审批单／续跑任务／工单草稿／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 5｜TraceId `a586f4ee32a434179fa7669e640d2340`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `a586f4ee32a434179fa7669e640d2340` | `WFR-37f2f9f5a4b43a62e99f7ef59987fc1e` | AUTHZ>AUDIT | 6 ms | 无序数轴 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `a586f4ee32a434179fa7669e640d2340` | `WFR-37f2f9f5a4b43a62e99f7ef59987fc1e` | AUTHZ/GOVERNANCE | 4 ms | 1 | DENIED | `TOOL_DENIED_SCOPE` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `a586f4ee32a434179fa7669e640d2340` | `WFR-37f2f9f5a4b43a62e99f7ef59987fc1e` | AUDIT/GOVERNANCE | 2 ms | 2 | ANSWERED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 状态机 | `a586f4ee32a434179fa7669e640d2340` | `WFR-37f2f9f5a4b43a62e99f7ef59987fc1e` | AUDIT | 6 ms | 2 | FAILED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 工具台账 | `a586f4ee32a434179fa7669e640d2340` | `WFR-37f2f9f5a4b43a62e99f7ef59987fc1e` | query_device_status | 1 ms | 1 | DENIED | `TOOL_DENIED_SCOPE` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 路由决策 | `a586f4ee32a434179fa7669e640d2340` | — | DENY | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）；未覆盖：审批单／续跑任务／工单草稿／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 6｜TraceId `014aa9866df9c75ed3d30c352b8893ed`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `014aa9866df9c75ed3d30c352b8893ed` | `WFR-5484cd9b0abcd45e6e9c2bebc539ba12` | AUTHZ>EMIT | 312 ms | 无序数轴 | GENERATION_FAILED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `014aa9866df9c75ed3d30c352b8893ed` | `WFR-5484cd9b0abcd45e6e9c2bebc539ba12` | AUTHZ/GOVERNANCE | 7 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `014aa9866df9c75ed3d30c352b8893ed` | `WFR-5484cd9b0abcd45e6e9c2bebc539ba12` | RETRIEVE/EVIDENCE_RETRIEVAL | 95 ms | 2 | TOOL_EMPTY | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `014aa9866df9c75ed3d30c352b8893ed` | `WFR-5484cd9b0abcd45e6e9c2bebc539ba12` | EMIT/ANSWER_GENERATION | 210 ms | 3 | GENERATION_FAILED | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 状态机 | `014aa9866df9c75ed3d30c352b8893ed` | `WFR-5484cd9b0abcd45e6e9c2bebc539ba12` | AUDIT | 312 ms | 3 | FAILED | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 工具台账 | `014aa9866df9c75ed3d30c352b8893ed` | `WFR-5484cd9b0abcd45e6e9c2bebc539ba12` | search_fault_manual | 95 ms | 2 | TOOL_ERROR | `TOOL_UPSTREAM_ERROR` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 路由决策 | `014aa9866df9c75ed3d30c352b8893ed` | — | RAG_WITH_APPROVAL | 无耗时轴 | 无序数轴 | ALLOW | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋工具台账（直轴）＋路由决策（直轴）；未覆盖：审批单／续跑任务／工单草稿／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

### 样例 7｜TraceId `d5c239a8e6f4710b772f2b3b3e9fa318`

| 轨 | TraceId | run | 步骤名称 | 耗时 | 序号 | 状态 | 失败码 | 身份来源 | 脱敏 | 租户 | 用户 | 来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 运行台账 | `d5c239a8e6f4710b772f2b3b3e9fa318` | `WFR-c9694bf3a947ba267b774590aa401679` | AUTHZ>EMIT | 275 ms | 无序数轴 | REJECTED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 主链步骤 | `d5c239a8e6f4710b772f2b3b3e9fa318` | `WFR-c9694bf3a947ba267b774590aa401679` | AUTHZ/GOVERNANCE | 5 ms | 1 | APPROVED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `d5c239a8e6f4710b772f2b3b3e9fa318` | `WFR-c9694bf3a947ba267b774590aa401679` | CONTEXT_LOAD/EVIDENCE_RETRIEVAL | 120 ms | 2 | TOOL_OK | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 主链步骤 | `d5c239a8e6f4710b772f2b3b3e9fa318` | `WFR-c9694bf3a947ba267b774590aa401679` | EMIT/ANSWER_GENERATION | 150 ms | 3 | REJECTED | `APPROVAL_TICKET_EXPIRED` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 状态机 | `d5c239a8e6f4710b772f2b3b3e9fa318` | `WFR-c9694bf3a947ba267b774590aa401679` | AUDIT | 275 ms | 3 | EXPIRED | `APPROVAL_TICKET_EXPIRED` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | obs-u1 | 测试夹具 |
| 审批单 | `d5c239a8e6f4710b772f2b3b3e9fa318` | — | TKT-d5c239a8 | 无耗时轴 | 无序数轴 | REJECTED | `APPROVAL_TICKET_EXPIRED` | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |
| 工单草稿 | `（经 draft_id 二跳）` | `WFR-c9694bf3a947ba267b774590aa401679` | DR-d5c239a8 | 无耗时轴 | 无序数轴 | EMITTED | — | 服务端可信 | 已脱敏 | two-fixture-d74-obs | — | 测试夹具 |

- 轨覆盖：运行台账（直轴）＋主链步骤（直轴）＋状态机（直轴）＋审批单（直轴）＋工单草稿（二跳轴）；未覆盖：工具台账／路由决策／续跑任务／恢复尝试
- 判定行：`CROSS_TRACK_OWNER=OK；RUN_BINDING=OK；BRIDGE_RESOLUTION=OK；STEP_SEQUENCE=OK；ROUND_CAP=OK；DURATION_AXIS=INFO(1)；IDENTITY_TRUST=OK；MASKING=OK；TRACE_COVERAGE=OK；TRACE_FORM=OK(hex=61,prefix=0,loose=0)；SOURCE_SEPARATION=OK`
- 阻断级发现：无（该实例跨轨关联与审计面 HELD）

## 三、轨册（可观测落点的唯一权威）

| 轨 | 库面落点 | 关联轴 | 桥接键 | 耗时轴来源 | 序号轴来源 | 自带 user_id |
| --- | --- | --- | --- | --- | --- | --- |
| RUN（运行台账） | `two_workflow_run` | DIRECT | — | started_at→finished_at | 无序数轴 | 是 |
| STEP（主链步骤） | `two_mainline_step` | DIRECT | — | started_at→finished_at | step_seq | 否 |
| STATE（状态机） | `two_workflow_state` | DIRECT | — | started_at→updated_at（跨度） | step_seq | 是 |
| TOOL（工具台账） | `docs/temp_docs/D74/tool-ledger.jsonl（ToolCallLedgerEntry 21 列，权威源）＋tool-exec-record.jsonl（ToolExecutionRecord 15 分量，仅补 attempt_count）` | DIRECT | — | elapsedMillis（tool-ledger.jsonl 的 ToolCallLedgerEntry.elapsedMillis，R1 改权威源） | attemptCount（补充源 tool-exec-record.jsonl，权威源 21 列无重试计数） | 否 |
| ROUTE（路由决策） | `two_route_decision` | DIRECT | — | 无耗时轴 | 无序数轴 | 否 |
| APPROVAL（审批单） | `two_ticket_approval` | DIRECT | — | 无耗时轴 | 无序数轴 | 否 |
| RESUME（续跑任务） | `two_approval_resume_task` | DIRECT | — | claimed_at→finished_at | attempt_no | 否 |
| DRAFT（工单草稿） | `two_ticket_draft` | BRIDGE | `draft_id` | 无耗时轴 | 无序数轴 | 否 |
| RECOVERY（恢复尝试） | `two_workflow_recovery` | BRIDGE | `run_id` | 无耗时轴 | attempt_no | 否 |

- 轨数：9（直轴 7／二跳 2）
- 步骤名取值口径与状态轴权威枚举逐轨登记于 `ObservTrack`，本件不复述常量值
