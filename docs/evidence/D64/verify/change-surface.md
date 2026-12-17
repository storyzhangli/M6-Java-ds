# D64 改动面（git 只读现算）

生成时刻=2026-12-17 16:54:50　HEAD=8432cbd3ad421489b1fffcd8651097dc0281a1ca|2026-12-17 15:05:18 +0800|ZhangLi|D64 项目基础骨架

## tracked 改动（diff --numstat，单位：新增行/删除行/文件）

| 新增 | 删除 | 文件 |
|---|---|---|
| 3 | 3 | D64/D64_AW_BD/pom.xml |
| 5 | 3 | D64/D64_AW_BD/src/main/java/com/zl/d64/mcp/CatalogMcpToolSpecFactory.java |
| 45 | 1 | D64/D64_AW_BD/src/main/java/com/zl/d64/tool/config/ToolAssemblyConfiguration.java |
| 6 | 6 | D64/D64_AW_BD/src/main/resources/application.yml |
| 30 | 3 | D64/D64_AW_BD/src/main/resources/tool-catalog/permission-side-effect-matrix.json |
| 21 | 2 | D64/D64_AW_BD/src/main/resources/tool-catalog/tool-catalog.json |
| 61 | 5 | D64/D64_AW_BD/src/test/java/com/zl/d64/mcp/McpGenerationHygieneTest.java |
| 5 | 5 | D64/D64_AW_BD/src/test/java/com/zl/d64/mcp/McpSurfaceExpansionTest.java |
| 13 | 11 | D64/D64_AW_BD/src/test/java/com/zl/d64/mcp/McpTransportCallFlowTest.java |
| 4 | 4 | D64/D64_AW_BD/src/test/java/com/zl/d64/mcp/McpV5WriteFaceBootTest.java |
| 4 | 2 | D64/D64_AW_BD/src/test/java/com/zl/d64/mcp/ToolErrorSemanticsTest.java |
| 5 | 1 | D64/D64_AW_BD/src/test/java/com/zl/d64/tool/ToolSurfaceFixture.java |
| 13 | 12 | D64/D64_AW_BD/src/test/java/com/zl/d64/tool/callback/NativeToolCallingRegressionTest.java |

tracked 改动件数 = 13

## untracked 新增件（-uall 展开）

- D64/D64_AW_BD/src/main/java/com/zl/d64/tool/adapter/CatalogRiskAdvisoryAdapter.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/tool/port/RequestRiskPort.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/tool/port/model/RiskAssessArgs.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/tool/port/model/RiskAssessView.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/WorkflowDefinition.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/WorkflowEngine.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/contract/WorkflowContracts.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/contract/WorkflowNodeContract.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/model/WorkflowFailureCode.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/model/WorkflowNode.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/model/WorkflowStage.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/model/WorkflowVerdict.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/risk/WorkflowRiskAdvisory.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/run/MybatisWorkflowRunRepository.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/run/TwoWorkflowRunPO.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/run/WorkflowRunRecorder.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/run/WorkflowRunRepository.java
- D64/D64_AW_BD/src/main/java/com/zl/d64/workflow/run/mapper/TwoWorkflowRunMapper.java
- D64/D64_AW_BD/src/main/resources/db/schema-two-workflow-run.sql
- D64/D64_AW_BD/src/main/resources/tool-catalog/schema/assess_request_risk.schema.json
- D64/D64_AW_BD/src/test/java/com/zl/d64/workflow/WorkflowDefinitionTest.java
- D64/D64_AW_BD/src/test/java/com/zl/d64/workflow/WorkflowEngineTest.java
- D64/D64_AW_BD/src/test/java/com/zl/d64/workflow/contract/WorkflowContractsTest.java
- D64/D64_AW_BD/src/test/java/com/zl/d64/workflow/model/WorkflowStateEnumTest.java
- D64/D64_AW_BD/src/test/java/com/zl/d64/workflow/run/WorkflowRunBootTest.java
- D64/D64_AW_BD/src/test/java/com/zl/d64/workflow/run/WorkflowRunRecorderTest.java
- docs/evidence/D64/architecture/workflow-graph.md
- docs/evidence/D64/contracts/node-contracts.md
- docs/evidence/D64/contracts/state-enum-draft.md
- docs/evidence/D64/db/boot-workflow-run.md
- docs/evidence/D64/db/ddl-workflow-run.md
- docs/evidence/D64/db/residue-after-boot.md
- docs/evidence/D64/demo/frames/01-initialize.json
- docs/evidence/D64/demo/frames/02-initialized.json
- docs/evidence/D64/demo/frames/03-tools-list.json
- docs/evidence/D64/demo/frames/04-no-bearer-reject.json
- docs/evidence/D64/demo/frames/05-crossface-user-query-ticket.json
- docs/evidence/D64/demo/frames/06-crossface-admin-device-status.json
- docs/evidence/D64/demo/frames/07-scope-denial.json
- docs/evidence/D64/demo/frames/08-self-declared-identity.json
- docs/evidence/D64/demo/frames/09-write-tool-attempt.json
- docs/evidence/D64/demo/frames/10-illegal-frame.json
- docs/evidence/D64/demo/frames/11-undeclared-completion_complete.json
- docs/evidence/D64/demo/frames/11-undeclared-prompts_list.json
- docs/evidence/D64/demo/frames/11-undeclared-resources_list.json
- docs/evidence/D64/demo/frames/11b-notify-passthrough.json
- docs/evidence/D64/demo/frames/11c-batch-passthrough.json
- docs/evidence/D64/demo/frames/35b-initialize-passthrough.json
- docs/evidence/D64/demo/frames/36-initialize-parity.json
- docs/evidence/D64/demo/frames/37-no-session.json
- docs/evidence/D64/demo/frames/38-bad-token.json
- docs/evidence/D64/demo/frames/39-endpoint-_api_v1_mcp2.json
- docs/evidence/D64/demo/frames/39-endpoint-_api_v1_mcp_.json
- docs/evidence/D64/demo/frames/39-endpoint-_api_v1_mcpx_list.json
- docs/evidence/D64/demo/frames/39-endpoint-_mcp.json
- docs/evidence/D64/demo/frames/39-endpoint-trailing-slash-bad-token.json
- docs/evidence/D64/demo/frames/40-get-sse.json
- docs/evidence/D64/demo/frames/41-health-probe.json
- docs/evidence/D64/demo/frames/42-call-assess_request_risk.json
- docs/evidence/D64/demo/frames/42-call-get_device_status.json
- docs/evidence/D64/demo/frames/42-call-get_spare_part_stock.json
- docs/evidence/D64/demo/frames/42-call-query_spare_part.json
- docs/evidence/D64/demo/frames/42-call-query_ticket.json
- docs/evidence/D64/demo/frames/42-call-search_fault_manual.json
- docs/evidence/D64/demo/frames/42b-detail-alien-owner.json
- docs/evidence/D64/demo/frames/42b-detail-same-owner.json
- docs/evidence/D64/demo/frames/43-schema-sha-assess_request_risk.json
- docs/evidence/D64/demo/frames/43-schema-sha-get_device_status.json
- docs/evidence/D64/demo/frames/43-schema-sha-get_spare_part_stock.json
- docs/evidence/D64/demo/frames/43-schema-sha-get_ticket_detail.json
- docs/evidence/D64/demo/frames/43-schema-sha-query_spare_part.json
- docs/evidence/D64/demo/frames/43-schema-sha-query_ticket.json
- docs/evidence/D64/demo/frames/43-schema-sha-search_fault_manual.json
- docs/evidence/D64/demo/frames/44-close.json
- docs/evidence/D64/demo/frames/44-protocol-negotiated.json
- docs/evidence/D64/demo/frames/44-sdk-list.json
- docs/evidence/D64/demo/frames/45-call-after-close.json
- docs/evidence/D64/demo/frames/46-reconnect.json
- docs/evidence/D64/demo/frames/47-health-states.json
- docs/evidence/D64/demo/frames/49-write-first.json
- docs/evidence/D64/demo/frames/50-write-replay.json
- docs/evidence/D64/demo/frames/51-mcp-list-under-write-gates.json
- docs/evidence/D64/demo/frames/51-mcp-write-attempt.json
- docs/evidence/D64/demo/frames/52-self-reported-identity.json
- docs/evidence/D64/demo/frames/53-identity-axis.json
- docs/evidence/D64/demo/frames/53-ledger-tail.json
- docs/evidence/D64/demo/frames/55-cleanup.json
- docs/evidence/D64/demo/frames/55-initialize-write-face.json
- docs/evidence/D64/demo/frames/_index.txt
- docs/evidence/D64/freeze/freeze-manifest.json
- logs/D64/mvn-01-baseline.txt
- logs/D64/mvn-02-workflow-compile.txt
- logs/D64/mvn-03-dec09-compile.txt
- logs/D64/mvn-04-dec09-testcompile.txt
- logs/D64/mvn-05-dec11-compile.txt
- logs/D64/mvn-06-wf-testcompile.txt
- logs/D64/mvn-07-wf-family.txt
- logs/D64/mvn-08-wf-family.txt
- logs/D64/mvn-09-full-regression.txt
- logs/D64/mvn-10-wfboot-compile.txt
- logs/D64/mvn-11-wfboot.txt
- logs/D64/mvn-12-wfboot.txt
- logs/D64/mvn-13-boot-mcp.txt
- logs/D64/mvn-14-fullreg.txt
- logs/D64/mvn-15-fullreg-boot.txt

untracked 件数 = 105
