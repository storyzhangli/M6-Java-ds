# D69 E2E 族｜人工审批与暂停恢复真库端到端证据

- 生成方式：`ApprovalFlowBootTest`（门控 `D69_BOOT_RUN=true`）
- 夹具租户：`two-fixture-d69-e2e`；审批台账：`docs/temp_docs/D69/boot/approval-ledger.jsonl`
- 覆盖表：`two_ticket_draft`／`two_ticket_approval`／`two_workflow_state`（本代零建表零 ALTER，DEC-07 甲）

## 过程留痕

- 回收他表遗留行（前后两次之一，开跑前） = [two_mainline_step=0, two_workflow_run=0]（口径：tenant_id = 'two-fixture-d69-e2e'）
- 前态全部 two_ 表行数基线 = {two_auth_principal=0, two_mainline_step=0, two_route_decision=0, two_spare_part_stock=0, two_ticket_approval=0, two_ticket_draft=0, two_vector_chunk_index=8, two_vector_index_task=3, two_workflow_recovery=0, two_workflow_run=0, two_workflow_state=0}
- E2E-02 驳回：AP-OUT|event=REJECT_CLOSED|released=true|to=CANCELLED|writes=2|resume=false|replay=false|terminal=REJECT_CLOSED|reason=AP_FLOW_REJECTED_REASON_KEPT；comment 列长度=24，状态轴 error_summary 长度=0
- E2E-06 恢复失败：AP-OUT|event=RESUME_FAILED|released=false|to=-|writes=0|resume=false|replay=false|terminal=RESUME_FAILED|reason=AP_FLOW_STATE_NOT_PAUSED
- E2E-04 越权：guard 拒后库面零增；补做批准后关联行 run=WFS-46f338dafac3e8a8c2949b0c1553d6de
- E2E-05 过期：AP-OUT|event=WINDOW_LAPSED|released=false|to=-|writes=0|resume=false|replay=false|terminal=WINDOW_LAPSED|reason=AP_FLOW_WINDOW_LAPSED；视图态=EXPIRED
- E2E-03 重复：AP-OUT|event=DUPLICATE_REPLAYED|released=false|to=-|writes=0|resume=false|replay=false|terminal=DUPLICATE_REPLAYED|reason=AP_FLOW_IDEMPOTENT_REPLAY；关联行版本保持 2
- E2E-01 批准：AP-OUT|event=APPROVE_RELEASED|released=true|to=SUCCEEDED|writes=2|resume=true|replay=false|terminal=RESUME_SUCCEEDED|reason=AP_FLOW_APPROVED；关联行 run=WFS-c0fb1ddf4f427bc9f0dd10378eb59766 draft=DR-1811c949b91c7ef1b23bc77ae3c45a5f

## 收尾与清理

- 本代写过的草稿 = [DR-4cf2abebed35a31409700327e98a4b36, DR-5faa0ea61aa8f60b134be0b1b654eaa7, DR-22fa1ed166d33cb37e2e2eeb8e59cd80, DR-122ea92cced6a91776f15aafd3aa692c, DR-f7bd9669bd9226c4a4e333f318a161ba, DR-1811c949b91c7ef1b23bc77ae3c45a5f]
- 本代写过的状态行 run = [WFS-000000000000000000000000a069fbce, WFS-000000000000000000000000a069fbcf, WFS-000000000000000000000000a069fbd0, WFS-000000000000000000000000a069fbd1, WFS-000000000000000000000000a069fbd2, WFS-000000000000000000000000a069fbd3]
- 夹具清理 DELETE 影响行数：approval=6，draft=6，state=10（口径：tenant_id = 'two-fixture-d69-e2e'）
- 清理后本夹具租户三表行数 = 0/0/0
- 其余 two_ 表行数漂移集 = []（必须空集；非空即本族串了别家的表）
- 审批台账文件 = E:\AI\project\AI-Learning-two-lp\M6-Java-ds\D69\D69_MAASR\docs\temp_docs\D69\boot\approval-ledger.jsonl，末态行数 = 6
- 本代零建表零 ALTER：未执行任何 DDL，仅复用 D65／D67 在册行（DEC-07 甲）

## 覆盖边界（避免被读成「全链路已验」）

- 已验：草稿建键落库、挂起状态行、人工裁决与双载体审计、关联状态行的 draft_id 填充与收口、幂等重放、过期视图、恢复失败留真。
- 未验（刻意）：批准后的续链主链真跑——boot 臂续链口为计数桩，真主链由 D66 的 boot 臂在册覆盖；本代只证「批准臂恰好调用一次、其余四臂 0 次」。
- 未验（环境）：`AccessGuard` 的文档级范围校验与本主题无交叠，只在 E2E-04 作为角色权威出现。
