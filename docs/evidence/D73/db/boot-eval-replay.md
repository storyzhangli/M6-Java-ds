# D73 真库臂证据｜评测终态预期的真容器真库可达性

> 由 `EvalReplayBootTest` 现算落盘。门控 `D73_BOOT_RUN=true`；缺位时整类跳过并在测试报告记 `NOT RUN`。

- 批次标识：D73-R1-F5-final
- 批次时刻：2026-12-26 23:32:31
- 夹具租户：`two-fixture-d73-eval`（合成前缀，跑完即清）
- 写入表：仅 `two_workflow_state`（零 DDL、零新表）
- 数据集规模：24 例；声明终态 7 个

## 逐臂实测

- EB-1a 装配：状态端口 bean=mybatisWorkflowStateRepository；数据集 24 例／声明终态 7 个
- EB-1b 基线：two_ 表 12 张，含 two_workflow_state（行数 0）
- EB-2a RUNNING｜样例 [WWE-17]｜路径 1 步｜回读 RUNNING｜节点 EMIT｜版本 1｜步序 2
- EB-2a WAITING_INPUT｜样例 [WWE-05, WWE-06, WWE-07, WWE-08]｜路径 2 步｜回读 WAITING_INPUT｜节点 EMIT｜版本 2｜步序 3
- EB-2a WAITING_APPROVAL｜样例 [WWE-04, WWE-22, WWE-23, WWE-24]｜路径 2 步｜回读 WAITING_APPROVAL｜节点 EMIT｜版本 2｜步序 3
- EB-2a SUCCEEDED｜样例 [WWE-01, WWE-02, WWE-03, WWE-09, WWE-10, WWE-11, WWE-12]｜路径 2 步｜回读 SUCCEEDED｜节点 AUDIT｜版本 2｜步序 3
- EB-2a FAILED｜样例 [WWE-13, WWE-14, WWE-15, WWE-16, WWE-18, WWE-20]｜路径 1 步｜回读 FAILED｜节点 EMIT｜版本 1｜步序 2
- EB-2a CANCELLED｜样例 [WWE-21]｜路径 1 步｜回读 CANCELLED｜节点 EMIT｜版本 1｜步序 2
- EB-2a EXPIRED｜样例 [WWE-19]｜路径 1 步｜回读 EXPIRED｜节点 EMIT｜版本 1｜步序 2
- EB-2b 终态闸：SUCCEEDED 行再推进被拒，回读仍 SUCCEEDED，版本保持 2
- EB-3a CAS 冲突：生效 1 笔／版本 1→2／落态 SUCCEEDED
- EB-3b 并发同态：生效 1 笔／版本 1→2／落态 SUCCEEDED
- EB-4a 终态集对账：[CANCELLED, EXPIRED, FAILED, RUNNING, SUCCEEDED, WAITING_APPROVAL, WAITING_INPUT]（7 态）
- EB-4b 语料同源：bean=KnowledgeCorpus，评测视图 3 文档／8 分块
- EB-5a 零新表：表数 12，two_workflow_state 列数 16（与基线同集合）
- EB-6a 清理：删除 10 行／残留 0／其余 two_ 表漂移集=空集
- 未验证项①：真模型链路（DEC-04 甲：本代评测面为静态判定，零 LLM 参与）
- 未验证项②：two_workflow_state 之外的业务表联动作答（本代零触，故无对应臂）
- 同轮次序声明：本类按 @Order 单线程顺序执行，EB-2a 的写动作先于 EB-4a 的读断言；EB-3a／EB-3b 各用独立 run，互不共享行
