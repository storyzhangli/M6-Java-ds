package com.zl.d73.workflow.observ;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d73.tool.draft.TicketApprovalRepository;
import com.zl.d73.tool.draft.TicketDraftRepository;
import com.zl.d73.tool.draft.TwoTicketApprovalPO;
import com.zl.d73.tool.draft.TwoTicketDraftPO;
import com.zl.d73.workflow.failure.ChainAttemptLedger;
import com.zl.d73.workflow.failure.ChainAttemptRecord;
import com.zl.d73.workflow.mainline.MainlineStepPO;
import com.zl.d73.workflow.mainline.MainlineStepRepository;
import com.zl.d73.workflow.resume.ResumeTaskRecord;
import com.zl.d73.workflow.resume.ResumeTaskRepository;
import com.zl.d73.workflow.route.RouteDecisionPO;
import com.zl.d73.workflow.route.RouteDecisionRepository;
import com.zl.d73.workflow.run.TwoWorkflowRunPO;
import com.zl.d73.workflow.run.WorkflowRunRepository;
import com.zl.d73.workflow.state.WorkflowStatePO;
import com.zl.d73.workflow.state.WorkflowStateRepository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 运行时观测适配器（D73-R1 新增，任务书 P0-1 的接线本体）。
 *
 * <p><b>解决什么</b>：基线的 {@link WorkflowObservationLedger} 在 {@code src/main} 业务链路里
 * <b>零调用方</b>——它能判定跨轨关联，却从不从真实执行面取数，所以"真实 Workflow 执行记录
 * 可被观测系统关联"这条验收项当时并不成立（缺的不是字段，是接线）。本件是那条缺失的接线：
 * 给定可信租户与一次 run，把九轨的在册读口逐轨读出来，逐行折算成
 * {@link ObservRecord#runtime}（来源恒为真实链路），交给观测账本判定。</p>
 *
 * <p><b>读口纪律（DEC-R1-08）</b>：本件<b>只经各轨既有端口读</b>，不改任何仓储签名、
 * 不加 DDL、不直连 Mapper。哪些轨因此读不到，全部显式落 {@link ObservationFailureLedger}
 * 并给出原因（见"九轨读口可达性"），禁静默跳轨——账面齐全而实际没读，正是本轮要修的缺陷。</p>
 *
 * <p><b>九轨读口可达性（现扫端口，非推断）</b>：</p>
 * <ol>
 * <li>RUN／STEP／STATE：{@code findByRunId(runId)} 直读；</li>
 * <li>ROUTE：{@code findByTraceId(traceId)} 直读；</li>
 * <li>APPROVAL／RESUME：先由 STATE 行取 {@code draft_id}（{@code WorkflowStatePO#getDraftId}），
 *     再 {@code findByDraftId(tenantId, draftId)}／{@code findByDraft(tenantId, draftId)}；</li>
 * <li>DRAFT：{@code findByKey(draftId)}——"draftId 与幂等键同值"是 D51 §7.4 注 2 的在册口径，
 *     既有消费者 {@code TicketApprovalPreflightReader#findVisibleDraft} 同此读法；</li>
 * <li>TOOL：两份 JSONL 台账按 {@code traceId} 关联（21 列权威台账出身份与状态，
 *     15 分量观测副本出 attemptCount）；</li>
 * <li>RECOVERY：{@code ChainAttemptLedger#findByChainId}——端口只开链轴读口，
 *     库面无 {@code run_id→chain_id} 反查（{@code chainId} 由调用方在同一用户请求内固定，
 *     见 {@code WorkflowRecoveryController#execute} 的入参形制）。故本轨必须显式传入 chainId，
 *     未传即记 {@code WF_OBS_DEGRADED_SOURCE_ABSENT}，不伪造该行。</li>
 * </ol>
 *
 * <p><b>租户硬比对（任务书 P0-3）</b>：run／step／state／route／approval／resume／draft
 * 各表的既有 {@code findBy*} 大多<b>不带租户谓词</b>，"查得到"不等于"可以给别人看"。
 * 本件把 {@code trustedTenantId} 当作不可协商边界：任何行的 {@code tenant_id} 与之不符，
 * 一律不入观测、只累计 {@code foreignTenantRows} 计数并由查询服务落一条 WARN 审计。
 * 计数而非丢弃即告无声，是"越权尝试可核"与"静默过滤"的分界。</p>
 *
 * @author 项目迭代（D73-R1：可观测性真实运行接入与安全整改）
 */
public final class RuntimeObservationAdapter {

    /** 台账 JSON 解析器（与 {@code ToolCallLedger} 同款 Jackson，不引第三方）。 */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 库面/台账无失败时的空串口径（对齐 {@code WorkflowRunRecorder.NO_FAILURE}）。 */
    private static final String NO_FAILURE = ObservRecord.NO_FAILURE;

    /** 该轨库面零 {@code user_id} 列时的占位（对齐 {@code ObservRecord.NO_ID}）。 */
    private static final String NO_USER = ObservRecord.NO_ID;

    private final WorkflowRunRepository runRepository;
    private final MainlineStepRepository stepRepository;
    private final WorkflowStateRepository stateRepository;
    private final RouteDecisionRepository routeRepository;
    private final TicketApprovalRepository approvalRepository;
    private final ResumeTaskRepository resumeRepository;
    private final TicketDraftRepository draftRepository;
    private final ChainAttemptLedger chainAttemptLedger;
    private final Path toolLedgerFile;
    private final Path toolExecRecordFile;

    /**
     * @param runRepository      运行台账仓储；{@code null}＝该轨未装配（记降级，不抛）
     * @param stepRepository     主链步骤仓储
     * @param stateRepository    状态机仓储
     * @param routeRepository    路由决策仓储
     * @param approvalRepository 审批单仓储
     * @param resumeRepository   续跑任务仓储
     * @param draftRepository    工单草稿仓储
     * @param chainAttemptLedger 链尝试台账
     * @param toolLedgerFile     21 列工具台账（权威源，可 {@code null}）
     * @param toolExecRecordFile 15 分量执行记录台账（观测副本，可 {@code null}）
     */
    public RuntimeObservationAdapter(WorkflowRunRepository runRepository,
                                     MainlineStepRepository stepRepository,
                                     WorkflowStateRepository stateRepository,
                                     RouteDecisionRepository routeRepository,
                                     TicketApprovalRepository approvalRepository,
                                     ResumeTaskRepository resumeRepository,
                                     TicketDraftRepository draftRepository,
                                     ChainAttemptLedger chainAttemptLedger,
                                     Path toolLedgerFile,
                                     Path toolExecRecordFile) {
        this.runRepository = runRepository;
        this.stepRepository = stepRepository;
        this.stateRepository = stateRepository;
        this.routeRepository = routeRepository;
        this.approvalRepository = approvalRepository;
        this.resumeRepository = resumeRepository;
        this.draftRepository = draftRepository;
        this.chainAttemptLedger = chainAttemptLedger;
        this.toolLedgerFile = toolLedgerFile;
        this.toolExecRecordFile = toolExecRecordFile;
    }

    /**
     * 一次观测装配的结果（不可变）。
     *
     * @param traceId          本次关联的 TraceId（取自 run 行；无 run 行时回填入参）
     * @param records          观测记录（逐轨，来源全为真实链路）
     * @param failures         降级台账（缺哪轨、为什么缺）
     * @param foreignTenantRows 因租户不符被拒的行数（跨租户读取的可见证据）
     * @param trackCoverage    轨名 → 是否出数（{@code true}＝该轨至少一行）
     */
    public record ObservationResult(String traceId,
                                    List<ObservRecord> records,
                                    ObservationFailureLedger failures,
                                    long foreignTenantRows,
                                    Map<ObservTrack, Boolean> trackCoverage) {

        /** 出数轨清单（声明序）。 */
        public List<ObservTrack> coveredTracks() {
            List<ObservTrack> out = new ArrayList<>();
            for (Map.Entry<ObservTrack, Boolean> e : trackCoverage.entrySet()) {
                if (Boolean.TRUE.equals(e.getValue())) {
                    out.add(e.getKey());
                }
            }
            return out;
        }

        /** 缺数轨清单（声明序，含原因取自 {@code failures}）。 */
        public List<ObservTrack> missingTracks() {
            List<ObservTrack> out = new ArrayList<>();
            for (Map.Entry<ObservTrack, Boolean> e : trackCoverage.entrySet()) {
                if (!Boolean.TRUE.equals(e.getValue())) {
                    out.add(e.getKey());
                }
            }
            return out;
        }
    }

    /**
     * 按可信租户＋run 装配九轨观测记录。
     *
     * @param trustedTenantId   服务端凭据给出的租户（不可为空；来自 {@code AuthContext}）
     * @param runId             运行标识（{@code WFS-}＋32hex）
     * @param chainId           链标识（{@code WFC-}＋32hex）；{@code null}／空串＝恢复轨不可达
     * @param identityFromServer 身份是否来自服务端可信凭据（透传给每条记录的身份轴）
     * @return 装配结果（恒非 {@code null}；零行也是合法结果，按降级台账解读）
     * @throws IllegalArgumentException 可信租户为空——观测面不接受匿名装配
     */
    public ObservationResult observe(String trustedTenantId, String runId, String chainId,
                                     boolean identityFromServer) {
        if (trustedTenantId == null || trustedTenantId.isBlank()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_IDENTITY_BLANK: 观测装配必须有可信租户，禁匿名桶");
        }
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_AXIS: 观测装配必须有 runId 锚点");
        }
        List<ObservRecord> records = new ArrayList<>();
        ObservationFailureLedger failures = ObservationFailureLedger.create();
        long[] foreign = new long[1];
        Set<String> draftIds = new LinkedHashSet<>();
        String traceId = null;

        // ---------- RUN 轨（同时定锚 TraceId） ----------
        if (runRepository == null) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, ObservTrack.RUN,
                    "WorkflowRunRepository 未装配");
        } else {
            List<TwoWorkflowRunPO> rows = read(failures, ObservTrack.RUN,
                    () -> runRepository.findByRunId(runId));
            if (rows == null) {
                // 读取异常已在 read 内登记
            } else if (rows.isEmpty()) {
                failures.record(ObservationFailureLedger.Degradation.ROWS_EMPTY, ObservTrack.RUN,
                        "run_id=" + runId + " 在 two_workflow_run 零行");
            } else {
                for (TwoWorkflowRunPO po : rows) {
                    if (!sameTenant(trustedTenantId, po.getTenantId())) {
                        foreign[0]++;
                        continue;
                    }
                    if (traceId == null && notBlank(po.getTraceId())) {
                        traceId = po.getTraceId();
                    }
                    Long elapsed = spanOf(po.getStartedAt(), po.getFinishedAt());
                    if (elapsed == null || !notBlank(po.getTraceId()) || !notBlank(po.getVerdict())) {
                        failures.record(ObservationFailureLedger.Degradation.FIELD_MISSING,
                                ObservTrack.RUN, "起止戳/trace_id/verdict 存在缺位，run=" + po.getRunId());
                        continue;
                    }
                    records.add(ObservRecord.runtime(ObservTrack.RUN, po.getTraceId(), po.getRunId(),
                            po.getTenantId(), nullToEmpty(po.getUserId()),
                            nullToEmpty(po.getEntryNode()) + ">" + nullToEmpty(po.getTerminalNode()),
                            elapsed, ObservRecord.NO_SEQUENCE, po.getVerdict(),
                            nullToEmpty(po.getFailureCode()), identityFromServer, true,
                            ObservSource.RUNTIME));
                }
                if (traceId == null) {
                    traceId = runId; // 回填报口径，不作记录轴（run 行无 trace 时上面已记降级）
                }
            }
        }

        // ---------- 锚轴解析（DEC-R1-17：锚位不再唯一绑死 run 轨） ----------
        /* 基线实现把 TraceId 只从 run 轨取，而本轮现扫证实：{@code src/main} 内没有任何
           {@code WorkflowRunRepository#append} 调用方（仓储 append 命中仅 step／route／ledger 五处），
           真实链路的 {@code two_workflow_run} 恒零行——于是 STEP／STATE／ROUTE 三轨全部落
           {@code AXIS_MISMATCH}，"接入真实运行"在生产形态下根本接不上（RI-13 首轮实测：
           出数轨全 false、降级 8 条含关联轴不符 4）。
           故锚轴改为按 run→step→state 顺序取首个"同租户且非空"的 trace_id；读到的行缓存复用，
           不产生第二次往返。三轴皆锚不到时才落 AXIS_MISMATCH，明细写明是锚位缺失而非数据不符。 */
        List<MainlineStepPO> anchorStepRows = null;
        List<WorkflowStatePO> anchorStateRows = null;
        if (traceId == null && stepRepository != null) {
            anchorStepRows = read(failures, ObservTrack.STEP, () -> stepRepository.findByRunId(runId));
            if (anchorStepRows != null) {
                for (MainlineStepPO po : anchorStepRows) {
                    if (sameTenant(trustedTenantId, po.getTenantId()) && notBlank(po.getTraceId())) {
                        traceId = po.getTraceId();
                        break;
                    }
                }
            }
        }
        if (traceId == null && stateRepository != null) {
            anchorStateRows = read(failures, ObservTrack.STATE, () -> stateRepository.findByRunId(runId));
            if (anchorStateRows != null) {
                for (WorkflowStatePO po : anchorStateRows) {
                    if (sameTenant(trustedTenantId, po.getTenantId()) && notBlank(po.getTraceId())) {
                        traceId = po.getTraceId();
                        break;
                    }
                }
            }
        }

        // ---------- STEP 轨 ----------
        if (stepRepository == null) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, ObservTrack.STEP,
                    "MainlineStepRepository 未装配");
        } else if (traceId == null) {
            failures.record(ObservationFailureLedger.Degradation.AXIS_MISMATCH, ObservTrack.STEP,
                    "run／step／state 三轴均无同租户非空 trace_id 可锚（锚位缺失，非数据不符）");
        } else {
            List<MainlineStepPO> rows = anchorStepRows != null ? anchorStepRows
                    : read(failures, ObservTrack.STEP, () -> stepRepository.findByRunId(runId));
            if (rows != null) {
                if (rows.isEmpty()) {
                    failures.record(ObservationFailureLedger.Degradation.ROWS_EMPTY, ObservTrack.STEP,
                            "run_id=" + runId + " 在 two_mainline_step 零行");
                }
                for (MainlineStepPO po : rows) {
                    if (!sameTenant(trustedTenantId, po.getTenantId())) {
                        foreign[0]++;
                        continue;
                    }
                    long elapsed = po.elapsedMillis();
                    int stepSeq = po.getStepSeq() == null ? 0 : po.getStepSeq();
                    if (elapsed < 0L || stepSeq < 1 || !notBlank(po.getNodeCode())) {
                        failures.record(ObservationFailureLedger.Degradation.FIELD_MISSING,
                                ObservTrack.STEP, "耗时轴或序号轴缺位，step_seq=" + po.getStepSeq());
                        continue;
                    }
                    records.add(ObservRecord.runtime(ObservTrack.STEP, nullToEmpty(po.getTraceId()),
                            po.getRunId(), po.getTenantId(), NO_USER,
                            po.getNodeCode() + "/" + nullToEmpty(po.getPhaseCode()), elapsed,
                            stepSeq, nullToEmpty(po.getVerdictCode()),
                            nullToEmpty(po.getFailureCode()), identityFromServer, true,
                            ObservSource.RUNTIME));
                }
            }
        }

        // ---------- STATE 轨（顺带取 draft 轴） ----------
        if (stateRepository == null) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, ObservTrack.STATE,
                    "WorkflowStateRepository 未装配");
        } else if (traceId == null) {
            failures.record(ObservationFailureLedger.Degradation.AXIS_MISMATCH, ObservTrack.STATE,
                    "无可锚 TraceId（三轴均无同租户非空 trace_id）");
        } else {
            List<WorkflowStatePO> rows = anchorStateRows != null ? anchorStateRows
                    : read(failures, ObservTrack.STATE, () -> stateRepository.findByRunId(runId));
            if (rows != null) {
                if (rows.isEmpty()) {
                    failures.record(ObservationFailureLedger.Degradation.ROWS_EMPTY, ObservTrack.STATE,
                            "run_id=" + runId + " 在 two_workflow_state 零行");
                }
                for (WorkflowStatePO po : rows) {
                    if (!sameTenant(trustedTenantId, po.getTenantId())) {
                        foreign[0]++;
                        continue;
                    }
                    if (notBlank(po.getDraftId())) {
                        draftIds.add(po.getDraftId());
                    }
                    Long elapsed = spanOf(po.getStartedAt(), po.getUpdatedAt());
                    int stepSeq = po.getStepSeq() == null ? 0 : po.getStepSeq();
                    if (elapsed == null || stepSeq < 1 || !notBlank(po.getState())) {
                        failures.record(ObservationFailureLedger.Degradation.FIELD_MISSING,
                                ObservTrack.STATE, "started_at/updated_at 跨度或 step_seq 缺位");
                        continue;
                    }
                    // error_summary 的写入侧已过 WorkflowStateEventPolicy#sanitizeSummary（在册净化口），
                    // 故本轨脱敏轴按"已过脱敏口"记账；该判定可在 RI 族以真库回读证伪。
                    records.add(ObservRecord.runtime(ObservTrack.STATE, nullToEmpty(po.getTraceId()),
                            po.getRunId(), po.getTenantId(), nullToEmpty(po.getUserId()),
                            nullToEmpty(po.getCurrentNode()), elapsed, stepSeq, po.getState(),
                            nullToEmpty(po.getErrorCode()), identityFromServer, true,
                            ObservSource.RUNTIME));
                }
            }
        }

        // ---------- ROUTE 轨 ----------
        if (routeRepository == null) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, ObservTrack.ROUTE,
                    "RouteDecisionRepository 未装配");
        } else if (traceId == null) {
            failures.record(ObservationFailureLedger.Degradation.AXIS_MISMATCH, ObservTrack.ROUTE,
                    "无锚 TraceId，路由台账按 trace_id 读取，无法装配");
        } else {
            final String anchor = traceId;
            List<RouteDecisionPO> rows = read(failures, ObservTrack.ROUTE,
                    () -> routeRepository.findByTraceId(anchor));
            if (rows != null) {
                if (rows.isEmpty()) {
                    failures.record(ObservationFailureLedger.Degradation.ROWS_EMPTY, ObservTrack.ROUTE,
                            "trace_id=" + anchor + " 在 two_route_decision 零行");
                }
                for (RouteDecisionPO po : rows) {
                    if (!sameTenant(trustedTenantId, po.getTenantId())) {
                        foreign[0]++;
                        continue;
                    }
                    if (!notBlank(po.getVerdictCode())) {
                        failures.record(ObservationFailureLedger.Degradation.FIELD_MISSING,
                                ObservTrack.ROUTE, "verdict_code 空值，decision_id=" + po.getDecisionId());
                        continue;
                    }
                    records.add(ObservRecord.runtime(ObservTrack.ROUTE, nullToEmpty(po.getTraceId()),
                            ObservRecord.NO_ID, po.getTenantId(), NO_USER,
                            nullToEmpty(po.getBranchCode()) + "／" + po.getVerdictCode(),
                            ObservRecord.NO_DURATION, ObservRecord.NO_SEQUENCE, po.getVerdictCode(),
                            nullToEmpty(po.getFailureCode()), identityFromServer, true,
                            ObservSource.RUNTIME));
                }
            }
        }

        // ---------- TOOL 轨（两份 JSONL 按 traceId 关联） ----------
        readToolTrack(failures, records, trustedTenantId, traceId, identityFromServer, foreign);

        // ---------- APPROVAL／RESUME／DRAFT 轨（以 STATE 的 draft_id 为桥） ----------
        if (draftIds.isEmpty()) {
            // 缺源优先于零行：端口未装配时必须报 SOURCE_ABSENT，禁以"本 run 无 draft_id 轴"
            // 这一业务性理由掩盖装配缺失——三态可区分是 ObservationFailureLedger 的立论前提，
            // 混用即等于把"没接上"伪装成"接上了但没数据"（RI-02 实测打红后的整改）。
            failures.record(approvalRepository == null
                            ? ObservationFailureLedger.Degradation.SOURCE_ABSENT
                            : ObservationFailureLedger.Degradation.ROWS_EMPTY,
                    ObservTrack.APPROVAL,
                    approvalRepository == null ? "TicketApprovalRepository 未装配"
                            : "本 run 无 draft_id 轴（未走工单草稿链路）");
            failures.record(resumeRepository == null
                            ? ObservationFailureLedger.Degradation.SOURCE_ABSENT
                            : ObservationFailureLedger.Degradation.ROWS_EMPTY,
                    ObservTrack.RESUME,
                    resumeRepository == null ? "ResumeTaskRepository 未装配"
                            : "本 run 无 draft_id 轴（未进入审批续跑链路）");
            failures.record(draftRepository == null
                            ? ObservationFailureLedger.Degradation.SOURCE_ABSENT
                            : ObservationFailureLedger.Degradation.ROWS_EMPTY,
                    ObservTrack.DRAFT,
                    draftRepository == null ? "TicketDraftRepository 未装配"
                            : "本 run 无 draft_id 轴（草稿轨为二跳轴，须经 draft_id 反查）");
        } else {
            readApprovalTrack(failures, records, trustedTenantId, draftIds, identityFromServer, foreign);
            readResumeTrack(failures, records, trustedTenantId, draftIds, identityFromServer, foreign);
            readDraftTrack(failures, records, trustedTenantId, draftIds, identityFromServer, foreign);
        }

        // ---------- RECOVERY 轨 ----------
        if (chainAttemptLedger == null) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, ObservTrack.RECOVERY,
                    "ChainAttemptLedger 未装配");
        } else if (chainId == null || chainId.isBlank()) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, ObservTrack.RECOVERY,
                    "端口仅开 findByChainId 链轴读口，库面无 run_id→chain_id 反查（在册零 DDL 约束下不可达）");
        } else {
            final String chain = chainId;
            List<ChainAttemptRecord> rows = read(failures, ObservTrack.RECOVERY,
                    () -> chainAttemptLedger.findByChainId(chain));
            if (rows != null) {
                if (rows.isEmpty()) {
                    failures.record(ObservationFailureLedger.Degradation.ROWS_EMPTY,
                            ObservTrack.RECOVERY, "chain_id=" + chain + " 在 two_workflow_recovery 零行");
                }
                for (ChainAttemptRecord row : rows) {
                    if (!sameTenant(trustedTenantId, row.tenantId())) {
                        foreign[0]++;
                        continue;
                    }
                    if (row.attemptNo() < 1 || !notBlank(row.closingState())) {
                        failures.record(ObservationFailureLedger.Degradation.FIELD_MISSING,
                                ObservTrack.RECOVERY, "attempt_no 或 closing_state 缺位，chain=" + chain);
                        continue;
                    }
                    records.add(ObservRecord.runtime(ObservTrack.RECOVERY, ObservRecord.NO_ID,
                            row.runId(), row.tenantId(), NO_USER,
                            (notBlank(row.source()) ? row.source() : "无失败源")
                                    + "／" + (notBlank(row.failedNode()) ? row.failedNode() : "无失败节点"),
                            ObservRecord.NO_DURATION, row.attemptNo(), row.closingState(),
                            nullToEmpty(row.failureCode()), identityFromServer, true,
                            ObservSource.RUNTIME));
                }
            }
        }

        Map<ObservTrack, Boolean> coverage = new LinkedHashMap<>();
        for (ObservTrack track : ObservTrack.values()) {
            boolean hit = records.stream().anyMatch(r -> r.track() == track);
            coverage.put(track, hit);
            if (!hit && failures.entries().stream().noneMatch(e -> e.track() == track)) {
                failures.record(ObservationFailureLedger.Degradation.ROWS_EMPTY, track,
                        "该轨本次零行（未单列原因）");
            }
        }
        return new ObservationResult(traceId == null ? ObservRecord.NO_ID : traceId,
                List.copyOf(records), failures, foreign[0],
                Collections.unmodifiableMap(new LinkedHashMap<>(coverage)));
    }

    // ---------- 分轨子程序 ----------

    private void readApprovalTrack(ObservationFailureLedger failures, List<ObservRecord> records,
                                   String trustedTenantId, Set<String> draftIds,
                                   boolean identityFromServer, long[] foreign) {
        if (approvalRepository == null) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, ObservTrack.APPROVAL,
                    "TicketApprovalRepository 未装配");
            return;
        }
        for (String draftId : draftIds) {
            List<TwoTicketApprovalPO> rows = read(failures, ObservTrack.APPROVAL,
                    () -> approvalRepository.findByDraftId(trustedTenantId, draftId));
            if (rows == null) {
                continue;
            }
            if (rows.isEmpty()) {
                failures.record(ObservationFailureLedger.Degradation.ROWS_EMPTY, ObservTrack.APPROVAL,
                        "draft_id=" + draftId + " 无审批行（待审态属正常业务态）");
                continue;
            }
            for (TwoTicketApprovalPO po : rows) {
                if (!sameTenant(trustedTenantId, po.getTenantId())) {
                    foreign[0]++;
                    continue;
                }
                if (!notBlank(po.getDecision())) {
                    failures.record(ObservationFailureLedger.Degradation.FIELD_MISSING,
                            ObservTrack.APPROVAL, "decision 空值，approval_id=" + po.getApprovalId());
                    continue;
                }
                // 审批轨在册无失败轴：expired_at_apply 属时效轴而非失败轴，只进事实栏不进 failure_code
                records.add(ObservRecord.runtime(ObservTrack.APPROVAL, nullToEmpty(po.getTraceId()),
                        ObservRecord.NO_ID, po.getTenantId(), NO_USER,
                        nullToEmpty(po.getApprovalId()) + "＋" + nullToEmpty(po.getIdempotencyKey()),
                        ObservRecord.NO_DURATION, ObservRecord.NO_SEQUENCE, po.getDecision(),
                        NO_FAILURE, identityFromServer, true, ObservSource.RUNTIME));
            }
        }
    }

    private void readResumeTrack(ObservationFailureLedger failures, List<ObservRecord> records,
                                 String trustedTenantId, Set<String> draftIds,
                                 boolean identityFromServer, long[] foreign) {
        if (resumeRepository == null) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, ObservTrack.RESUME,
                    "ResumeTaskRepository 未装配");
            return;
        }
        for (String draftId : draftIds) {
            List<ResumeTaskRecord> rows = read(failures, ObservTrack.RESUME,
                    () -> resumeRepository.findByDraft(trustedTenantId, draftId));
            if (rows == null) {
                continue;
            }
            if (rows.isEmpty()) {
                failures.record(ObservationFailureLedger.Degradation.ROWS_EMPTY, ObservTrack.RESUME,
                        "draft_id=" + draftId + " 无续跑任务行");
                continue;
            }
            for (ResumeTaskRecord row : rows) {
                if (!sameTenant(trustedTenantId, row.tenantId())) {
                    foreign[0]++;
                    continue;
                }
                Long elapsed = spanOf(row.claimedAt(), row.finishedAt());
                if (elapsed == null) {
                    failures.record(ObservationFailureLedger.Degradation.FIELD_MISSING,
                            ObservTrack.RESUME, "未认领或未收口（claimed_at→finished_at 不可算），task_key="
                                    + row.taskKey() + "，status=" + row.status());
                    continue;
                }
                // last_error_summary 写入侧必须先过 WorkflowStateEventPolicy#sanitizeSummary（构造期二次校验）
                records.add(ObservRecord.runtime(ObservTrack.RESUME, nullToEmpty(row.traceId()),
                        nullToEmpty(row.resumeRunId()), row.tenantId(), NO_USER, row.taskKey(),
                        elapsed, row.attemptNo(), String.valueOf(row.status()),
                        nullToEmpty(row.lastErrorCode()), identityFromServer, true,
                        ObservSource.RUNTIME));
            }
        }
    }

    private void readDraftTrack(ObservationFailureLedger failures, List<ObservRecord> records,
                                String trustedTenantId, Set<String> draftIds,
                                boolean identityFromServer, long[] foreign) {
        if (draftRepository == null) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, ObservTrack.DRAFT,
                    "TicketDraftRepository 未装配");
            return;
        }
        for (String draftId : draftIds) {
            TwoTicketDraftPO po = read(failures, ObservTrack.DRAFT,
                    () -> draftRepository.findByKey(draftId));
            if (po == null) {
                continue;
            }
            if (!sameTenant(trustedTenantId, po.getTenantId())) {
                foreign[0]++;
                continue;
            }
            if (!notBlank(po.getStatus())) {
                failures.record(ObservationFailureLedger.Degradation.FIELD_MISSING,
                        ObservTrack.DRAFT, "status 空值，draft_id=" + draftId);
                continue;
            }
            // 草稿轨为二跳轴：TraceId 恒空，由 draft_id 经 STATE 轨反查；
            // symptom_summary 是用户原文，无脱敏口 → 脱敏轴如实记 false（有失败码时台账会打红）
            records.add(ObservRecord.runtime(ObservTrack.DRAFT, ObservRecord.NO_ID, ObservRecord.NO_ID,
                    po.getTenantId(), NO_USER, draftId, ObservRecord.NO_DURATION,
                    ObservRecord.NO_SEQUENCE, po.getStatus(), NO_FAILURE, identityFromServer, false,
                    ObservSource.RUNTIME));
        }
    }

    private void readToolTrack(ObservationFailureLedger failures, List<ObservRecord> records,
                               String trustedTenantId, String traceId, boolean identityFromServer,
                               long[] foreign) {
        if (traceId == null) {
            failures.record(ObservationFailureLedger.Degradation.AXIS_MISMATCH, ObservTrack.TOOL,
                    "无锚 TraceId，两份台账均以 traceId 为关联轴");
            return;
        }
        if (toolLedgerFile == null || toolExecRecordFile == null) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, ObservTrack.TOOL,
                    "工具台账路径未注入（app.tool.ledger-path／app.tool.exec-record-path）");
            return;
        }
        List<JsonNode> authority = readJsonl(failures, ObservTrack.TOOL, toolLedgerFile,
                "tool-ledger.jsonl（21 列权威源）");
        List<JsonNode> observed = readJsonl(failures, ObservTrack.TOOL, toolExecRecordFile,
                "tool-exec-record.jsonl（15 分量观测副本）");
        if (authority == null || observed == null) {
            return;
        }
        List<JsonNode> authHits = filterByTrace(authority, traceId);
        List<JsonNode> obsHits = filterByTrace(observed, traceId);
        if (authHits.isEmpty() || obsHits.isEmpty()) {
            failures.record(ObservationFailureLedger.Degradation.ROWS_EMPTY, ObservTrack.TOOL,
                    "traceId=" + traceId + " 在权威台账 " + authHits.size()
                            + " 行／观测副本 " + obsHits.size() + " 行（单侧成行不出记录，禁造行）");
            return;
        }
        for (int i = 0; i < Math.min(authHits.size(), obsHits.size()); i++) {
            JsonNode a = authHits.get(i);
            JsonNode o = obsHits.get(i);
            String tenant = text(a, "tenantId");
            if (!sameTenant(trustedTenantId, tenant)) {
                foreign[0]++;
                continue;
            }
            String status = text(a, "status");
            String finalStatus = text(o, "finalStatus");
            if (!status.equals(finalStatus)) {
                failures.record(ObservationFailureLedger.Degradation.AXIS_MISMATCH, ObservTrack.TOOL,
                        "跨文件状态不符：权威 status=" + status + "，副本 finalStatus=" + finalStatus);
                continue;
            }
            int attemptCount = o.path("attemptCount").asInt(0);
            long elapsed = a.path("elapsedMillis").asLong(-1L);
            if (attemptCount < 1 || elapsed < 0L || !notBlank(status)) {
                failures.record(ObservationFailureLedger.Degradation.FIELD_MISSING, ObservTrack.TOOL,
                        "attemptCount 或 elapsedMillis 缺位，tool=" + text(a, "toolName"));
                continue;
            }
            records.add(ObservRecord.runtime(ObservTrack.TOOL, traceId, ObservRecord.NO_ID, tenant,
                    text(a, "actorUserId"), text(a, "toolName"), elapsed, attemptCount, status,
                    NO_FAILURE, identityFromServer, true, ObservSource.RUNTIME));
        }
    }

    // ---------- 共用子程序 ----------

    /** 读取口的异常围栏：任何异常都转成降级记录并返回 {@code null}，禁向调用侧逃逸。 */
    private static <T> T read(ObservationFailureLedger failures, ObservTrack track, ReadCall<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            failures.record(ObservationFailureLedger.Degradation.READ_ERROR, track,
                    "异常类型 " + e.getClass().getSimpleName());
            return null;
        }
    }

    /** 函数式读取口（允许受检异常由 {@link #readJsonl} 自行处理，本口只包 RuntimeException）。 */
    @FunctionalInterface
    private interface ReadCall<T> {
        T get();
    }

    /** JSONL 逐行解析（坏行跳过并计数，禁因一行坏数据废掉整轨）。 */
    private static List<JsonNode> readJsonl(ObservationFailureLedger failures, ObservTrack track,
                                            Path file, String label) {
        if (file == null) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, track, label + " 路径未注入");
            return List.of();
        }
        if (!Files.exists(file)) {
            failures.record(ObservationFailureLedger.Degradation.SOURCE_ABSENT, track,
                    label + " 文件不存在：" + file.getFileName());
            return List.of();
        }
        List<JsonNode> out = new ArrayList<>();
        int broken = 0;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    out.add(MAPPER.readTree(line));
                } catch (IOException e) {
                    broken++;
                }
            }
        } catch (IOException e) {
            failures.record(ObservationFailureLedger.Degradation.READ_ERROR, track,
                    label + " 读取失败：" + e.getClass().getSimpleName());
            return null;
        }
        if (broken > 0) {
            failures.record(ObservationFailureLedger.Degradation.AXIS_MISMATCH, track,
                    label + " 坏行 " + broken + " 条已跳过（不废整轨）");
        }
        return out;
    }

    private static List<JsonNode> filterByTrace(List<JsonNode> rows, String traceId) {
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode row : rows) {
            if (traceId.equals(text(row, "traceId"))) {
                out.add(row);
            }
        }
        return out;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? "" : v.asText("");
    }

    private static boolean sameTenant(String trusted, String actual) {
        return trusted != null && trusted.equals(actual);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /** 起止戳跨度；任一侧缺位返回 {@code null}（由调用侧记降级，禁以 0 冒充）。 */
    private static Long spanOf(LocalDateTime startedAt, LocalDateTime finishedAt) {
        if (startedAt == null || finishedAt == null) {
            return null;
        }
        return Math.max(0L, Duration.between(startedAt, finishedAt).toMillis());
    }
}
