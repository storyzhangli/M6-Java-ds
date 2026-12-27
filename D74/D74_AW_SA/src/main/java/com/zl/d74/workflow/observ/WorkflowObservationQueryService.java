package com.zl.d74.workflow.observ;

import com.zl.d74.access.AccessGuard;
import com.zl.d74.access.AuthContext;
import com.zl.d74.common.ResultCode;
import com.zl.d74.knowledge.retrieval.RetrievalException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.zl.d74.workflow.observ.ObservTrack;
import com.zl.d74.workflow.observ.ObservationFailureLedger;
import com.zl.d74.workflow.observ.WorkflowObservationLedger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

/**
 * 观测查询服务（R1 新增，任务书 P0-3 的强制身份边界落点）。
 *
 * <p><b>为什么观测也要过身份</b>：跨轨观测台账一旦能按 {@code runId} 直读，就等于把
 * "某租户某用户这一次流程实例的全部执行轨迹"开成一个查询口。基线的读侧只有业务仓储
 * （多数 {@code findBy*} 不带租户谓词），所以本轮新增的这一个读口<b>必须</b>自带边界，
 * 否则修复 P0-1 的同时开出新的越权面。</p>
 *
 * <p><b>三重收敛</b>：</p>
 * <ol>
 * <li>身份只来自服务端凭据：{@link AccessGuard#require()} 取 {@code AuthContext}；
 *     请求体／查询参数里的任何身份字段一律不参与授权（控制器侧显式拒绝）。</li>
 * <li>Guard 缺席即拒（{@code app.access.enabled=false} 或未装配）：本件照
 *     {@code TicketApprovalController} 的 M-A 纪律 fail-closed，绝不沿用"开发态放行"——
 *     观测面一旦放行匿名读取，租户隔离即归零。</li>
 * <li>逐行租户硬比对落在 {@link RuntimeObservationAdapter}（既有仓储无租户谓词），
 *     本件再把"该 run 对本租户完全不可见"与"该 run 不存在"<b>合成同一句提示</b>，
 *     不泄露他租户资源存在性（OWASP 口径，同 {@code AccessGuard#requireDocumentVisible}）。</li>
 * </ol>
 *
 * @author 项目迭代（R1：可观测性真实运行接入与安全整改）
 */
public class WorkflowObservationQueryService {

    private static final Logger LOG = LoggerFactory.getLogger(WorkflowObservationQueryService.class);

    /** 越权与不存在的统一提示（同一句、同一码，禁分叉）。 */
    private static final String UNIFIED_DENY = "流程实例不存在或对当前身份不可见";

    private final RuntimeObservationAdapter adapter;
    private final ObjectProvider<AccessGuard> accessGuardProvider;

    public WorkflowObservationQueryService(RuntimeObservationAdapter adapter,
                                           ObjectProvider<AccessGuard> accessGuardProvider) {
        this.adapter = Objects.requireNonNull(adapter, "WF_OBS_REJECT_TRACK: adapter 不可为 null");
        this.accessGuardProvider = accessGuardProvider;
    }

    /**
     * 一次查询的结果（只含机读事实与渲染行，零原文载荷）。
     *
     * @param traceId          关联 TraceId
     * @param tenantId         本次查询的可信租户
     * @param consistent       账本是否无 BLOCK 级发现
     * @param summary          账本汇总行
     * @param verdicts         十一键判定表
     * @param rows             观测记录渲染行（Markdown）
     * @param coveredTracks    出数轨（中文轨名）
     * @param missingTracks    缺数轨及其原因（与降级台账同序）
     * @param foreignTenantRows 因租户不符被拒的行数
     * @param failureSummary   降级台账汇总行
     */
    public record QueryView(String traceId, String tenantId, boolean consistent, String summary,
                            Map<String, String> verdicts, List<String> rows,
                            List<String> coveredTracks, Map<String, String> missingTracks,
                            long foreignTenantRows, String failureSummary) {

        /** 转 API 载荷（键序固定，交付物与断言同源）。 */
        public Map<String, Object> toPayload() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("traceId", traceId);
            m.put("tenantId", tenantId);
            m.put("consistent", consistent);
            m.put("summary", summary);
            m.put("verdicts", verdicts);
            m.put("rows", rows);
            m.put("coveredTracks", coveredTracks);
            m.put("missingTracks", missingTracks);
            m.put("foreignTenantRows", foreignTenantRows);
            m.put("failureSummary", failureSummary);
            return m;
        }
    }

    /**
     * 按可信身份观测一次 run 的九轨记录。
     *
     * @param runId   运行标识（必填，形态由 {@code MainlineRequest} 侧保证，本口只做非空闸）
     * @param chainId 链标识（可空；空则恢复轨记降级，禁伪造该行）
     * @return 查询视图
     * @throws RetrievalException 未经认证（{@code AUTH_CONTEXT_MISSING}）或
     *                            run 对本租户不可见（{@code OBS_FORBIDDEN_OR_ABSENT}，与不存在同型）
     */
    public QueryView observeRun(String runId, String chainId) {
        AccessGuard guard = accessGuardProvider.getIfAvailable();
        if (guard == null) {
            LOG.warn("观测查询 AccessGuard 未装配（app.access.enabled=false）——fail-closed 拒绝");
            throw new RetrievalException(ResultCode.PARAM_INVALID,
                    "观测通道未启用身份认证，拒绝读取", "AUTH_CONTEXT_MISSING");
        }
        AuthContext actor = guard.require();
        if (runId == null || runId.isBlank()) {
            throw new RetrievalException(ResultCode.PARAM_INVALID, "runId 不可为空", "OBS_ARGS_INVALID");
        }
        RuntimeObservationAdapter.ObservationResult result =
                adapter.observe(actor.tenantId(), runId, chainId, true);

        boolean runVisible = isVisibleToTenant(result);
        if (!runVisible) {
            // 与"不存在"同型提示：本口不区分"无此行"与"非你租户"，禁把存在性泄露做成副产品
            LOG.warn("观测查询拒绝：run 对可信租户不可见 code=OBS_FORBIDDEN_OR_ABSENT，租户={}， foreign={}",
                    actor.tenantId(), result.foreignTenantRows());
            throw new RetrievalException(ResultCode.PARAM_INVALID, UNIFIED_DENY,
                    "OBS_FORBIDDEN_OR_ABSENT");
        }
        if (result.foreignTenantRows() > 0L) {
            LOG.warn("观测装配拒读跨租户行：条数={}，租户={}（未入账，仅计数留审计）",
                    result.foreignTenantRows(), actor.tenantId());
        }

        WorkflowObservationLedger ledger = WorkflowObservationLedger.runtimeLedger(result.records());
        List<String> covered = new ArrayList<>();
        for (ObservTrack track : ObservTrack.values()) {
            if (Boolean.TRUE.equals(result.trackCoverage().get(track))) {
                covered.add(track.cnLabel());
            }
        }
        Map<String, String> missing = new LinkedHashMap<>();
        for (ObservTrack track : result.missingTracks()) {
            missing.put(track.cnLabel(), reasonOf(result, track));
        }
        List<String> rows = new ArrayList<>();
        for (ObservRecord record : result.records()) {
            rows.add(record.toRow());
        }
        return new QueryView(result.traceId(), actor.tenantId(), ledger.consistent(), ledger.summary(),
                ledger.verdicts(), List.copyOf(rows), List.copyOf(covered),
                Collections.unmodifiableMap(new LinkedHashMap<>(missing)),
                result.foreignTenantRows(), result.failures().summary());
    }

    /**
     * 该 run 对可信租户是否可见。
     *
     * <p><b>为什么不能只看运行台账轨</b>：本轮全仓现扫（{@code main} 侧仓储 {@code append}
     * 命中仅 5 处）证实——生产写路径只落 {@code two_mainline_step}（
     * {@code WorkflowMainline:669}）、{@code two_workflow_state}（同件 L743／L764 的
     * {@code insert/advanceCas}）与 {@code two_route_decision}
     * （{@code RouteDecisionJournal:88}）三张流程表，<b>{@code two_workflow_run} 在
     * {@code src/main} 内零写入方</b>；其建表注释与 {@code WorkflowContracts.AUDIT} 的
     * 在册表述 likewise 把该表定位为"台账的观测副本，不是判定权威"。若可见性只绑 RUN 轨，
     * 真实链路跑出来的每一个 run 都会被这个观测口判成"不存在"——修 P0-1 反而开出新盲区。</p>
     *
     * <p>判据因此取<b>任一带租户比对的生产轨出数</b>（RUN／STEP／STATE）：三轨的行在
     * {@link RuntimeObservationAdapter} 内已逐行硬比对 {@code tenant_id}，异租户行不入账
     * 只计数，故"他租户的 run"在此仍判不可见，与不存在同码同文案（越权口径不变）。</p>
     */
    private static boolean isVisibleToTenant(RuntimeObservationAdapter.ObservationResult result) {
        return Boolean.TRUE.equals(result.trackCoverage().get(ObservTrack.RUN))
                || Boolean.TRUE.equals(result.trackCoverage().get(ObservTrack.STEP))
                || Boolean.TRUE.equals(result.trackCoverage().get(ObservTrack.STATE));
    }

    /** 缺数轨原因（取该轨首条降级记录的明细；无记录则给在册缺位说明）。 */
    private static String reasonOf(RuntimeObservationAdapter.ObservationResult result,
                                   ObservTrack track) {
        for (ObservationFailureLedger.Entry entry : result.failures().entries()) {
            if (entry.track() == track) {
                return entry.degradation().machineCode() + "｜" + entry.detail();
            }
        }
        return "WF_OBS_DEGRADED_ROWS_EMPTY｜该轨本次零行";
    }
}
