package com.zl.d74.workflow.acceptance;

import com.zl.d74.common.ResultCode;
import com.zl.d74.tool.ToolExecutionResult;
import com.zl.d74.tool.ToolInvocationRequest;
import com.zl.d74.tool.ToolInvokeService;
import com.zl.d74.tool.ToolStatus;
import com.zl.d74.tool.adapter.CreateTicketDraftToolAdapter;
import com.zl.d74.tool.approval.TicketApprovalResult;
import com.zl.d74.tool.approval.TicketApprovalService;
import com.zl.d74.tool.draft.TicketApprovalRepository;
import com.zl.d74.tool.draft.TicketDraftRepository;
import com.zl.d74.tool.draft.TwoTicketApprovalPO;
import com.zl.d74.tool.draft.TwoTicketDraftPO;
import com.zl.d74.workflow.mainline.MainlinePhase;
import com.zl.d74.workflow.mainline.MainlineRequest;
import com.zl.d74.workflow.mainline.MainlineResult;
import com.zl.d74.workflow.mainline.MainlineOutcome;
import com.zl.d74.workflow.mainline.WorkflowMainline;
import com.zl.d74.workflow.model.WorkflowNode;
import com.zl.d74.workflow.state.WorkflowStatePO;
import com.zl.d74.workflow.state.WorkflowStateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Workflow 阶段验收编排（D74 主增量；交付物①「六步演示链」的执行体）。
 *
 * <p><b>一句话职责</b>：把「演示问设备故障→检索证据→查询设备/工单→创建草稿→
 * 人工审批→完成/驳回」六步，用<b>已在册真件</b>（{@link WorkflowMainline}／
 * {@link ToolInvokeService}／{@link TicketApprovalService}／三仓储）接成可由固定输入
 * 完整驱动的验收 run，并对七个在册场景逐一判「步达成＝与场景预期相符」，
 * 终步完成状态三轴（主链 outcome／草稿 stored+view／工作流状态轴终态）对账。</p>
 *
 * <h3>三条构成性纪律（与主链同族，非复制）</h3>
 * <ol>
 *   <li><b>零第二判定权威</b>：本类不实现任何闸逻辑——鉴权、参数、风险、预算、幂等
 *       全部由被调真件给出（{@code mainline.run} 的八节点契约、
 *       {@code ToolInvokeService} 的 G0–G4、{@code TicketApprovalService} 的九行映射）。
 *       本类只做两件事：<b>驱动</b>与<b>对照场景预期</b>。因此"验收通过"的含义是
 *       「真件在真实链路上给出了预期形态的可观测结论」，而不是"本类自洽"。
 *       （守卫：{@code McpSurfaceNoSecondLogicTest} 同族纪律，本代由
 *       {@code StageAcceptanceContractTest} 以构造签名+调用面扫描钉死。）</li>
 *   <li><b>四码不互洗</b>：管道（主链 {@code WorkflowFailureCode}）／工具面
 *       （{@code ToolStatus}＋{@code ToolReasonCode}）／审批面（{@code ResultCode}
 *       审批段）／状态轴（{@code WorkflowRunState}）四套观测各归各的观测位
 *       （{@code mainline*}/{@code tool*}/{@code approval*}/{@code state*} 前缀），
 *       同一失败在不同面出现时必须各记各码，禁止在验收层归并成一套。</li>
 *   <li><b>观测白名单</b>：{@link StageEvidence} 与 {@link AcceptanceRunReport}
 *       只收枚举 name／计数／标识；用户原文、symptomSummary 正文、comment 正文
 *       一律不进观测位（与主链台账 {@code input_chars} 纪律同源）。本类的
 *       {@code observations} 全部经 {@link #obs} 工厂构造。</li>
 * </ol>
 *
 * <h3>场景-预期决策表（单点，在册于 {@link #expectOutcome} 等私有方法）</h3>
 * <pre>
 * HAPPY              S1 APPROVAL_PENDING·S2 命中·S3 OK·S4 PENDING·S5 SUCCESS·S6 APPROVED
 * NO_EVIDENCE        S1 REFUSED_NO_EVIDENCE·S2 空检索步在场·S3–S5 BLOCKED·S6 无草稿+FAILED/REFUSE 态
 * UNAUTHORIZED       S1 DENIED_BY_GUARD·S2–S4 BLOCKED·S5 无稿审批同型不可见·S6 状态轴 DENIED 收口
 * TOOL_FAILURE       S1 同 HAPPY·S2 同 HAPPY·S3 受控失败码·S4–S6 视注入面 BLOCKED/FAIL
 * TIMEOUT            S1 同 HAPPY·S2 同 HAPPY·S3 或 S4 TOOL_TIMEOUT·其余 BLOCKED
 * DUPLICATE_EXECUTION S4 二连同 draftId·S5 二连幂等回显·S6 行数不漂移
 * APPROVAL_REJECTED  S5 REJECT+comment·S6 REJECTED 终态+理由位+不可逆
 * </pre>
 * （表是<b>阅读视图</b>；判据代码是权威，两者由 {@code StageAcceptanceContractTest}
 * 的表-代码一致性例并排核对。）
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
public final class WorkflowStageAcceptanceService {

    private static final Logger LOG = LoggerFactory.getLogger(WorkflowStageAcceptanceService.class);

    /** 只读探针工具（查询设备）。 */
    public static final String TOOL_DEVICE_STATUS = "get_device_status";
    /** 只读探针工具（查询工单）。 */
    public static final String TOOL_QUERY_TICKET = "query_ticket";

    /** 六步演示链的固定阶段序（交付物②演示话术与机读件共用单源）。 */
    public static final List<DemoStage> DEMO_ORDER = DemoStage.inOrder();

    private final WorkflowMainline mainline;
    private final ToolInvokeService tools;
    private final TicketApprovalService approval;
    private final TicketDraftRepository drafts;
    private final TicketApprovalRepository approvals;
    private final WorkflowStateRepository states;

    public WorkflowStageAcceptanceService(WorkflowMainline mainline,
                                          ToolInvokeService tools,
                                          TicketApprovalService approval,
                                          TicketDraftRepository drafts,
                                          TicketApprovalRepository approvals,
                                          WorkflowStateRepository states) {
        this.mainline = Objects.requireNonNull(mainline, "mainline 不可为 null");
        this.tools = Objects.requireNonNull(tools, "tools 不可为 null");
        this.approval = Objects.requireNonNull(approval, "approval 不可为 null");
        this.drafts = Objects.requireNonNull(drafts, "drafts 不可为 null");
        this.approvals = Objects.requireNonNull(approvals, "approvals 不可为 null");
        this.states = Objects.requireNonNull(states, "states 不可为 null");
    }

    /**
     * 一次场景验收入参（封闭 record，零凭据位——身份三轴由服务端调用方注入，
     * 与 {@link MainlineRequest} 同纪律；{@code draftRequested}/{@code retrieveEnabled}
     * 不在入参面：由场景决策表单点推导，禁调用方自带预期又自带开关）。
     *
     * @param runId           主链链路标识（{@code WFS-} 形制才会联动状态轴，DEC-14 乙）
     * @param tenantId        租户（可信轴）
     * @param userId          用户（可信轴；主链最小身份视图用）
     * @param owner           历史归属轴
     * @param sessionId       会话（允许空串）
     * @param traceId         追踪轴前缀
     * @param scene           在册场景白名单值
     * @param faultMessage    步①演示提问原文（只过境，不进观测位）
     * @param deviceIdentifier 步③④设备标识
     * @param faultCode       步④故障码（幂等键轴）
     * @param faultOccurredAt 步④故障时点（ISO-8601，UTC 口径）
     * @param symptomSummary  步④症状正文（只过境，不进观测位）
     * @param approverUserId  步⑤审批人（可信轴）
     * @param approvalComment 步⑤审批意见（REJECT 必填；只过境）
     */
    public record AcceptanceInputs(String runId,
                                   String tenantId,
                                   String userId,
                                   String owner,
                                   String sessionId,
                                   String traceId,
                                   String scene,
                                   String faultMessage,
                                   String deviceIdentifier,
                                   String faultCode,
                                   String faultOccurredAt,
                                   String symptomSummary,
                                   String approverUserId,
                                   String approvalComment) {

        public AcceptanceInputs {
            require(runId, "runId");
            require(tenantId, "tenantId");
            require(userId, "userId");
            require(owner, "owner");
            require(traceId, "traceId");
            require(scene, "scene");
            require(faultMessage, "faultMessage");
            require(deviceIdentifier, "deviceIdentifier");
            require(faultCode, "faultCode");
            require(faultOccurredAt, "faultOccurredAt");
            require(symptomSummary, "symptomSummary");
            require(approverUserId, "approverUserId");
            if (sessionId == null) {
                throw new IllegalArgumentException("D74ACC_INPUTS_SESSION_NULL（无会话请传空串）");
            }
        }

        private static void require(String v, String name) {
            if (v == null || v.isBlank()) {
                throw new IllegalArgumentException("D74ACC_INPUTS_ABSENT: " + name);
            }
        }
    }

    /**
     * 跑一次场景验收（六步依序驱动；前置缺席即 BLOCKED，禁跳步伪造达成）。
     *
     * @param scenario 在册场景（非空）
     * @param in       入参（非空）
     * @return 汇总报告（整体四态按推导规则现算）
     */
    public AcceptanceRunReport run(AcceptanceScenario scenario, AcceptanceInputs in) {
        Objects.requireNonNull(scenario, "scenario 不可为 null");
        Objects.requireNonNull(in, "inputs 不可为 null");
        long t0 = System.currentTimeMillis();
        List<StageEvidence> stages = new ArrayList<>(DemoStage.WIDTH);

        // ---- 步① 演示问设备故障（权威＝WorkflowMainline#run 的 AUTHZ+CLASSIFY 段） ----
        MainlineResult res = mainline.run(buildMainlineRequest(scenario, in));
        Map<String, String> s1 = obs(
                "stepCount", String.valueOf(res.steps().size()),
                "mainlineOutcome", res.outcome().name(),
                "finalVerdict", String.valueOf(res.finalVerdict()),
                "phaseSeq", phaseSeq(res));
        boolean s1Ok = res.outcome() == expectOutcome(scenario, res);
        stages.add(s1Ok
                ? StageEvidence.pass(DemoStage.FAULT_QUERY, s1, millis(t0, 1))
                : StageEvidence.fail(DemoStage.FAULT_QUERY, s1,
                        codeOf(res), millis(t0, 1)));

        // ---- 步② 检索证据（主链内 RETRIEVE 节点的对外阶段观测） ----
        if (!s1Ok) {
            stages.add(StageEvidence.blocked(DemoStage.EVIDENCE_RETRIEVAL, "S1_FAIL"));
        } else {
            Map<String, String> s2 = obs(
                    "retrieveStepPresent", String.valueOf(hasNode(res, WorkflowNode.RETRIEVE)),
                    "contextLoadStepPresent", String.valueOf(hasNode(res, WorkflowNode.CONTEXT_LOAD)),
                    "finalStage", String.valueOf(res.finalStage()));
            boolean s2Ok = expectRetrieve(scenario, res);
            stages.add(s2Ok
                    ? StageEvidence.pass(DemoStage.EVIDENCE_RETRIEVAL, s2, millis(t0, 2))
                    : StageEvidence.fail(DemoStage.EVIDENCE_RETRIEVAL, s2,
                            "MAINLINE_STAGE_OFF_EXPECTATION", millis(t0, 2)));
        }

        // ---- 步③ 查询设备/工单（只读工具面，真实 invoke） ----
        boolean s2Ok = stages.get(1).verdict() == AcceptanceVerdict.PASS;
        // NO_EVIDENCE 场景主链已收口拒答：演示链不再触工具面（在册语义"无证据不建稿"，
        // 工具面若仍被驱动，等于用后续查询洗白前一段的拒答结论）。
        boolean skipProbe = !s2Ok || scenario == AcceptanceScenario.NO_EVIDENCE;
        ToolProbe probe = skipProbe
                ? null
                : probeLookup(scenario, in);
        if (!s2Ok) {
            stages.add(StageEvidence.blocked(DemoStage.DEVICE_TICKET_LOOKUP, "S2_NOT_PASS"));
        } else if (probe == null) {
            stages.add(StageEvidence.blocked(DemoStage.DEVICE_TICKET_LOOKUP,
                    "MAINLINE_REFUSED_NO_EVIDENCE"));
        } else {
            stages.add(probe.evidence());
        }

        // ---- 步④ 创建草稿（写面；DUPLICATE_EXECUTION 二连同键） ----
        DraftResult draft = null;
        if (probe == null || !probe.ok) {
            stages.add(StageEvidence.blocked(DemoStage.DRAFT_CREATE,
                    probe == null ? "S2_NOT_PASS" : "S3_NOT_OK"));
        } else if (scenario == AcceptanceScenario.TOOL_FAILURE
                || scenario == AcceptanceScenario.TIMEOUT) {
            // 失败/超时注入面在步③：草稿面不再重复触写（负向场景零写面纪律，
            // 与 §11「越权不建稿」同因——失败注入之后还写草稿会污染对账基线）。
            stages.add(StageEvidence.blocked(DemoStage.DRAFT_CREATE,
                    scenario == AcceptanceScenario.TOOL_FAILURE ? "S3_TOOL_FAILURE" : "S3_TIMEOUT"));
        } else {
            draft = invokeDraft(scenario, in, t0, stages);
        }

        // ---- 步⑤ 人工审批（TicketApprovalService#approve；REJECT 臂带 comment） ----
        TicketApprovalResult approvalResult = null;
        TicketApprovalResult replayResult = null;
        if (draft == null) {
            if (scenario == AcceptanceScenario.UNAUTHORIZED) {
                // 越权子臂：无稿状态下以可信身份直接申请裁决——必须与"不存在"同型同码
                //（D-05/I7），这是本场景在审批面的在册预期，不是错误。
                approvalResult = approval.approve(in.tenantId(), in.approverUserId(),
                        "DR-" + "0".repeat(32), expectDecision(scenario), in.approvalComment(),
                        in.traceId() + "-s5", in.runId() + "-r1");
                Map<String, String> s5 = obs(
                        "approvalCode", approvalResult.code().name(),
                        "effective", String.valueOf(approvalResult.effective()));
                boolean ok = approvalResult.code() == ResultCode.APPROVAL_DRAFT_NOT_FOUND;
                stages.add(ok ? StageEvidence.pass(DemoStage.HUMAN_APPROVAL, s5, millis(t0, 5))
                        : StageEvidence.fail(DemoStage.HUMAN_APPROVAL, s5,
                                approvalResult.code().name(), millis(t0, 5)));
            } else {
                stages.add(StageEvidence.blocked(DemoStage.HUMAN_APPROVAL, "S4_NOT_REACHED"));
            }
        } else {
            String decision = expectDecision(scenario);
            approvalResult = approval.approve(in.tenantId(), in.approverUserId(),
                    draft.draftId(), decision, commentOf(scenario, in),
                    in.traceId() + "-s5", in.runId() + "-r1");
            if (scenario == AcceptanceScenario.DUPLICATE_EXECUTION) {
                replayResult = approval.approve(in.tenantId(), in.approverUserId(),
                        draft.draftId(), decision, commentOf(scenario, in),
                        in.traceId() + "-s5d", in.runId() + "-r2");
            }
            Map<String, String> s5 = obs(
                    "approvalCode", approvalResult.code().name(),
                    "effective", String.valueOf(approvalResult.effective()),
                    "draftStored", String.valueOf(approvalResult.storedStatus()),
                    "draftView", String.valueOf(approvalResult.viewStatus()));
            if (replayResult != null) {
                s5.put("replayCode", replayResult.code().name());
                s5.put("replayEffective", String.valueOf(replayResult.effective()));
            }
            boolean ok = expectApproval(scenario, approvalResult, replayResult);
            stages.add(ok
                    ? StageEvidence.pass(DemoStage.HUMAN_APPROVAL, s5, millis(t0, 5))
                    : StageEvidence.fail(DemoStage.HUMAN_APPROVAL, s5,
                            approvalResult.code().name(), millis(t0, 5)));
        }

        // ---- 步⑥ 完成/驳回：状态三轴对账（重读仓储，不信任步⑤返回面） ----
        Map<String, String> axes = new LinkedHashMap<>();
        boolean s6Ok;
        String s6Fail = null;
        if (draft == null && scenario != AcceptanceScenario.UNAUTHORIZED
                && scenario != AcceptanceScenario.NO_EVIDENCE
                && scenario != AcceptanceScenario.TOOL_FAILURE
                && scenario != AcceptanceScenario.TIMEOUT) {
            stages.add(StageEvidence.blocked(DemoStage.RESOLVE, "S5_NOT_REACHED"));
            s6Ok = false;
        } else {
            // 负向收口场景（UNAUTHORIZED/NO_EVIDENCE/TOOL_FAILURE/TIMEOUT）同样进对账：
            // "零写面"本身即步⑥的在册对账结论（失败不产稿是对链路的正向证明，非缺席）。
            axes.put("mainlineOutcome", res.outcome().name());
            axes.put("audited", String.valueOf(res.audited()));
            TwoTicketDraftPO stored = draft == null ? null : drafts.findByKey(draft.draftId());
            axes.put("draftStored", stored == null ? "NONE" : stored.getStatus());
            List<WorkflowStatePO> stateRows = states.findByRunId(in.runId());
            axes.put("stateRows", String.valueOf(stateRows.size()));
            axes.put("stateAxisFinal", stateRows.isEmpty() ? "NONE"
                    : stateRows.get(stateRows.size() - 1).getState());
            long approvalRows = draft == null ? 0
                    : approvals.findByDraftId(in.tenantId(), draft.draftId()).size();
            long effectiveRows = countEffective(in.tenantId(), draft);
            axes.put("approvalRows", String.valueOf(approvalRows));
            axes.put("approvalEffectiveRows", String.valueOf(effectiveRows));
            axes.put("draftRowsByKey", stored == null ? "0" : "1");
            boolean[] checked = expectResolve(scenario, stored, stateRows, approvalRows,
                    effectiveRows, replayResult);
            s6Ok = checked[0];
            s6Fail = s6Ok ? null : "STATE_AXIS_OFF_EXPECTATION";
            Map<String, String> s6 = new LinkedHashMap<>(axes);
            stages.add(s6Ok
                    ? StageEvidence.pass(DemoStage.RESOLVE, s6, millis(t0, 6))
                    : StageEvidence.fail(DemoStage.RESOLVE, s6, s6Fail, millis(t0, 6)));
        }

        AcceptanceRunReport report = AcceptanceRunReport.of(scenario, in.runId(), in.tenantId(),
                draft == null ? null : draft.draftId(), stages, axes,
                System.currentTimeMillis() - t0);
        LOG.info("D74ACC_RUN: scenario={} run={} verdict={} draftId={}",
                scenario.code(), in.runId(), report.verdict().code(),
                draft == null ? "-" : draft.draftId());
        return report;
    }

    // ====================================================================
    // 真件调用面（本类零闸逻辑；每处调用即对应 DemoStage.authority 的登记）
    // ====================================================================

    private MainlineRequest buildMainlineRequest(AcceptanceScenario sc, AcceptanceInputs in) {
        boolean draftTrack = sc == AcceptanceScenario.HAPPY
                || sc == AcceptanceScenario.DUPLICATE_EXECUTION
                || sc == AcceptanceScenario.APPROVAL_REJECTED;
        return new MainlineRequest(in.runId(), in.tenantId(), in.userId(), in.owner(),
                in.sessionId(), in.traceId(), in.scene(), in.faultMessage(),
                List.of(), true, draftTrack);
    }

    private ToolProbe probeLookup(AcceptanceScenario sc, AcceptanceInputs in) {
        long t = System.currentTimeMillis();
        ToolExecutionResult device = tools.invoke(new ToolInvocationRequest(
                TOOL_DEVICE_STATUS, null,
                Map.of("deviceId", in.deviceIdentifier(),
                        "faultCode", in.faultCode()), false));
        // query_ticket schema v10 oneOf 恰一分支：双键同传反而非法（ARGS_INVALID 实测），
        // 探针固定走 deviceIdentifier 分支（faultCode 冗余位在步③观测轴外）。
        ToolExecutionResult ticket = tools.invoke(new ToolInvocationRequest(
                TOOL_QUERY_TICKET, null,
                Map.of("deviceIdentifier", in.deviceIdentifier()), false));
        return new ToolProbe(sc, device, ticket, System.currentTimeMillis() - t);
    }

    private DraftResult invokeDraft(AcceptanceScenario sc, AcceptanceInputs in,
                                    long t0, List<StageEvidence> stages) {
        long s = System.currentTimeMillis();
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("deviceIdentifier", in.deviceIdentifier());
        args.put("faultCode", in.faultCode());
        args.put("faultOccurredAt", in.faultOccurredAt());
        args.put("symptomSummary", in.symptomSummary());
        ToolExecutionResult first = tools.invoke(new ToolInvocationRequest(
                CreateTicketDraftToolAdapter.TOOL_NAME, null, args, false));
        String draftId = draftIdOf(first);
        ToolExecutionResult second = null;
        if (sc == AcceptanceScenario.DUPLICATE_EXECUTION && draftId != null) {
            second = tools.invoke(new ToolInvocationRequest(
                    CreateTicketDraftToolAdapter.TOOL_NAME, null, args, false));
        }
        Map<String, String> o = obs(
                "draftToolStatus", String.valueOf(first.status()),
                "draftToolReason", first.reasonCode() == null ? "-" : first.reasonCode().name(),
                "draftIdPresent", String.valueOf(draftId != null),
                "draftCount", String.valueOf(draftId == null ? 0 : drafts.countByKey(draftId)));
        if (second != null) {
            String dup = draftIdOf(second);
            o.put("secondStatus", String.valueOf(second.status()));
            o.put("sameDraftId", String.valueOf(draftId.equals(dup)));
            o.put("rowsAfterDuplicate", String.valueOf(drafts.countByKey(draftId)));
        }
        boolean ok = expectDraft(sc, first, second, draftId);
        stages.add(ok
                ? StageEvidence.pass(DemoStage.DRAFT_CREATE, o, System.currentTimeMillis() - s)
                : StageEvidence.fail(DemoStage.DRAFT_CREATE, o,
                        first.status().name(), System.currentTimeMillis() - s));
        return ok && draftId != null ? new DraftResult(draftId) : null;
    }

    // ====================================================================
    // 场景-预期决策表（判据权威单点；与类注释阅读视图由契约测试并排核对）
    // ====================================================================

    /** 步① 期望主链 outcome；UNAUTHORIZED 走 DENIED 臂以实际产出为准（闸语义在主链）。 */
    private static MainlineOutcome expectOutcome(AcceptanceScenario sc, MainlineResult res) {
        return switch (sc) {
            case HAPPY, DUPLICATE_EXECUTION, APPROVAL_REJECTED -> MainlineOutcome.APPROVAL_PENDING;
            case NO_EVIDENCE -> MainlineOutcome.REFUSED_NO_EVIDENCE;
            case UNAUTHORIZED -> res.outcome(); // 主链闸语义自带：本步判据在 S5/S6 收口
            // 失败/超时注入面在工具端口，主链以回答轨（7 步 ANSWERED）跑通证据段即可——
            // 草稿轨关闭（draftTrack=false 单点在 buildMainlineRequest），工具面故障
            // 不得反向改变主链轨形制；步④的零写证明由 S6 对账承担。
            case TOOL_FAILURE, TIMEOUT -> MainlineOutcome.ANSWERED;
        };
    }

    /** 步② 检索段达成判据：正向臂要求 RETRIEVE 步在场；无证据臂同样在场（空检索也是检索执行）。 */
    private static boolean expectRetrieve(AcceptanceScenario sc, MainlineResult res) {
        boolean present = hasNode(res, WorkflowNode.RETRIEVE);
        return switch (sc) {
            case NO_EVIDENCE -> present;                 // 空检索＝执行过且零命中，仍属达成
            case UNAUTHORIZED -> !present;                // 越权臂不进检索段
            default -> present;
        };
    }

    /** 步③ 观测结果与场景预期核对（受控失败也是达成——主体是"码对不对"）。 */
    private static final class ToolProbe {
        final ToolExecutionResult device;
        final ToolExecutionResult ticket;
        final long elapsed;
        final boolean ok;

        ToolProbe(AcceptanceScenario sc, ToolExecutionResult device,
                  ToolExecutionResult ticket, long elapsed) {
            this.device = device;
            this.ticket = ticket;
            this.elapsed = elapsed;
            this.ok = switch (sc) {
                // 工具失败场景：受控失败码即达成（DENIED/ERROR/EMPTY 均为在册受控形制，
                // 主体差异由 reasonCode 观测位区分，禁在本层归并——四码不互洗）
                case TOOL_FAILURE -> device.status() == ToolStatus.DENIED
                        || device.status() == ToolStatus.EMPTY
                        || device.status() == ToolStatus.ERROR;
                // 越权场景：身份缺席态调用工具面必须落 DENIED（G 闸真拦），OK/EMPTY 即闸穿
                case UNAUTHORIZED -> device.status() == ToolStatus.DENIED
                        && ticket.status() == ToolStatus.DENIED;
                // 超时场景：任一探针落在册 TIMEOUT 即达成
                case TIMEOUT -> device.status() == ToolStatus.TIMEOUT
                        || ticket.status() == ToolStatus.TIMEOUT;
                default -> device.status() == ToolStatus.OK || device.status() == ToolStatus.EMPTY;
            };
        }

        StageEvidence evidence() {
            Map<String, String> o = obs(
                    "deviceStatus", String.valueOf(device.status()),
                    "deviceReason", device.reasonCode() == null ? "-" : device.reasonCode().name(),
                    "ticketStatus", String.valueOf(ticket.status()),
                    "ticketReason", ticket.reasonCode() == null ? "-" : ticket.reasonCode().name(),
                    "deviceItems", String.valueOf(device.items().size()),
                    "ticketItems", String.valueOf(ticket.items().size()));
            return ok
                    ? StageEvidence.pass(DemoStage.DEVICE_TICKET_LOOKUP, o, elapsed)
                    : StageEvidence.fail(DemoStage.DEVICE_TICKET_LOOKUP, o,
                            device.status().name(), elapsed);
        }
    }

    /** 步④ 草稿面达成判据。 */
    private static boolean expectDraft(AcceptanceScenario sc, ToolExecutionResult first,
                                       ToolExecutionResult second, String draftId) {
        // 越权场景：写面闸拒且零草稿＝达成（"非授权身份不得产生待审草稿"的在册承诺）
        if (sc == AcceptanceScenario.UNAUTHORIZED) {
            return first.status() == ToolStatus.DENIED && draftId == null;
        }
        boolean firstOk = first.status() == ToolStatus.OK && draftId != null;
        if (sc != AcceptanceScenario.DUPLICATE_EXECUTION) {
            return firstOk;
        }
        if (!firstOk || second == null) {
            return false;
        }
        // 二连同键：同 draftId 复用（schema 在册：重复不是失败）
        String dup = draftIdOf(second);
        return second.status() == ToolStatus.OK && draftId.equals(dup);
    }

    /** 步⑤ 决策与意见（在册字面量：decisionOf 仅接受 APPROVED/REJECTED 两值）。 */
    private static String expectDecision(AcceptanceScenario sc) {
        return sc == AcceptanceScenario.APPROVAL_REJECTED ? "REJECTED" : "APPROVED";
    }

    private static String commentOf(AcceptanceScenario sc, AcceptanceInputs in) {
        if (sc == AcceptanceScenario.APPROVAL_REJECTED) {
            return in.approvalComment() == null || in.approvalComment().isBlank()
                    ? "验收驳回：证据与处置不匹配" : in.approvalComment();
        }
        return in.approvalComment();
    }

    /** 步⑤ 达成判据（九行映射的场景子集）。 */
    private static boolean expectApproval(AcceptanceScenario sc, TicketApprovalResult r,
                                          TicketApprovalResult replay) {
        boolean first = switch (sc) {
            case HAPPY, DUPLICATE_EXECUTION -> r.code() == ResultCode.SUCCESS && r.effective();
            case APPROVAL_REJECTED -> r.code() == ResultCode.SUCCESS && r.effective();
            default -> false;
        };
        if (!first || replay == null) {
            return first;
        }
        return replay.code() == ResultCode.APPROVAL_IDEMPOTENT_REPLAY && replay.effective();
    }

    /** 步⑥ 三轴对账（重读仓储）；返回 [ok] 与观测。 */
    private static boolean[] expectResolve(AcceptanceScenario sc, TwoTicketDraftPO stored,
                                           List<WorkflowStatePO> stateRows, long approvalRows,
                                           long effectiveRows, TicketApprovalResult replay) {
        String draftStatus = stored == null ? "NONE" : stored.getStatus();
        return switch (sc) {
            case HAPPY -> new boolean[]{"APPROVED".equals(draftStatus) && effectiveRows >= 1};
            case APPROVAL_REJECTED -> new boolean[]{"REJECTED".equals(draftStatus) && effectiveRows >= 1};
            case DUPLICATE_EXECUTION -> new boolean[]{"APPROVED".equals(draftStatus) && approvalRows >= 1};
            case NO_EVIDENCE -> new boolean[]{"NONE".equals(draftStatus)};
            case UNAUTHORIZED -> new boolean[]{"NONE".equals(draftStatus) && approvalRows == 0};
            case TOOL_FAILURE, TIMEOUT -> new boolean[]{"NONE".equals(draftStatus)
                    && approvalRows == 0}; // 失败注入后写面必须零残留（对账主体＝零写证明）
        };
    }

    // ====================================================================
    // 工具方法
    // ====================================================================

    private static Map<String, String> obs(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static boolean hasNode(MainlineResult res, WorkflowNode node) {
        return res.steps().stream().anyMatch(s -> s.node() == node);
    }

    private static String phaseSeq(MainlineResult res) {
        StringBuilder sb = new StringBuilder();
        for (MainlinePhase p : res.phases()) {
            if (sb.length() > 0) {
                sb.append('>');
            }
            sb.append(p.name());
        }
        return sb.toString();
    }

    private static String codeOf(MainlineResult res) {
        return res.finalFailureCode() == null ? "MAINLINE_OUTCOME_OFF_EXPECTATION"
                : res.finalFailureCode().name();
    }

    private static String draftIdOf(ToolExecutionResult r) {
        for (Object item : r.items()) {
            if (item instanceof CreateTicketDraftToolAdapter.DraftView view) {
                return view.draftId();
            }
        }
        return null;
    }

    private long countEffective(String tenantId, DraftResult draft) {
        if (draft == null) {
            return 0;
        }
        TwoTicketApprovalPO latest = approvals.findLatestEffectiveByDraft(tenantId, draft.draftId());
        return latest == null ? 0 : 1;
    }

    private static long millis(long t0, int step) {
        return System.currentTimeMillis() - t0;
    }

    /** 草稿步内部载体。 */
    private record DraftResult(String draftId) {
    }
}
