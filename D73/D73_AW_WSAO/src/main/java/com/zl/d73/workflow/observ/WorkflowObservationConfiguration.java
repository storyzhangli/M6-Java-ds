package com.zl.d73.workflow.observ;

import com.zl.d73.access.AccessGuard;
import com.zl.d73.tool.config.ToolProperties;
import com.zl.d73.tool.draft.TicketApprovalRepository;
import com.zl.d73.tool.draft.TicketDraftRepository;
import com.zl.d73.workflow.failure.ChainAttemptLedger;
import com.zl.d73.workflow.mainline.MainlineStepRepository;
import com.zl.d73.workflow.resume.ResumeTaskRepository;
import com.zl.d73.workflow.route.RouteDecisionRepository;
import com.zl.d73.workflow.run.WorkflowRunRepository;
import com.zl.d73.workflow.state.WorkflowStateRepository;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 观测装配（D73-R1 新增，DEC-R1-04 的容器落点）。
 *
 * <p><b>只做一件事</b>：把九轨的在册读取口＋两份工具台账装配成
 * {@link RuntimeObservationAdapter}，再包一层带身份边界的
 * {@link WorkflowObservationQueryService}。零 DDL、零 MQ、零追踪系统（任务书 §2 约束）。</p>
 *
 * <p><b>为什么全部走 {@code ObjectProvider}</b>：本仓存在"关闭态"部署形态
 * （如 {@code app.access.enabled=false}、工具面未启用的窄启动），观测件不得把
 * 这些可选件变成启动硬依赖——否则一个只读观测口能让整个上下文起不来。
 * 缺席依赖在装配结果里表现为一条 {@code WF_OBS_DEGRADED_SOURCE_ABSENT} 记录，
 * 属"可见的缺数"，不是静默降级。身份闸本身仍 fail-closed（见查询服务）。</p>
 *
 * <p><b>台账路径来源</b>：与写入侧同源——{@link ToolProperties#getLedgerPath()}
 * （{@code app.tool.ledger-path}）与 {@link ToolProperties#getExecRecordPath()}
 * （{@code app.tool.exec-record-path}），禁在本类另写一套默认值；
 * 仅当显式给出 {@code app.observ.tool-ledger-path} 时覆盖（测试注入点）。</p>
 *
 * @author 项目迭代（D73-R1：可观测性真实运行接入与安全整改）
 */
@Configuration(proxyBeanMethods = false)
public class WorkflowObservationConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(WorkflowObservationConfiguration.class);

    /** 观测适配器（九轨读侧装配）。 */
    @Bean
    public RuntimeObservationAdapter runtimeObservationAdapter(
            ObjectProvider<WorkflowRunRepository> runRepository,
            ObjectProvider<MainlineStepRepository> stepRepository,
            ObjectProvider<WorkflowStateRepository> stateRepository,
            ObjectProvider<RouteDecisionRepository> routeRepository,
            ObjectProvider<TicketApprovalRepository> approvalRepository,
            ObjectProvider<ResumeTaskRepository> resumeRepository,
            ObjectProvider<TicketDraftRepository> draftRepository,
            ObjectProvider<ChainAttemptLedger> chainAttemptLedger,
            ObjectProvider<ToolProperties> toolProperties,
            @Value("${app.observ.tool-ledger-path:}") String overrideLedgerPath,
            @Value("${app.observ.tool-exec-record-path:}") String overrideExecPath) {
        ToolProperties props = toolProperties.getIfAvailable();
        String ledgerPath = notBlank(overrideLedgerPath) ? overrideLedgerPath
                : (props == null ? "" : props.getLedgerPath());
        String execPath = notBlank(overrideExecPath) ? overrideExecPath
                : (props == null ? "" : props.getExecRecordPath());
        LOG.info("观测装配：仓储在位 run={} step={} state={} route={} approval={} resume={} "
                        + "draft={} chain={} 工具台账={} 执行记录账={}",
                runRepository.getIfAvailable() != null, stepRepository.getIfAvailable() != null,
                stateRepository.getIfAvailable() != null, routeRepository.getIfAvailable() != null,
                approvalRepository.getIfAvailable() != null, resumeRepository.getIfAvailable() != null,
                draftRepository.getIfAvailable() != null, chainAttemptLedger.getIfAvailable() != null,
                ledgerPath.isEmpty() ? "未注入" : Path.of(ledgerPath).getFileName(),
                execPath.isEmpty() ? "未注入" : Path.of(execPath).getFileName());
        return new RuntimeObservationAdapter(
                runRepository.getIfAvailable(),
                stepRepository.getIfAvailable(),
                stateRepository.getIfAvailable(),
                routeRepository.getIfAvailable(),
                approvalRepository.getIfAvailable(),
                resumeRepository.getIfAvailable(),
                draftRepository.getIfAvailable(),
                chainAttemptLedger.getIfAvailable(),
                ledgerPath.isEmpty() ? null : Path.of(ledgerPath),
                execPath.isEmpty() ? null : Path.of(execPath));
    }

    /** 观测查询服务（身份边界＋租户硬比对）。 */
    @Bean
    public WorkflowObservationQueryService workflowObservationQueryService(
            RuntimeObservationAdapter adapter, ObjectProvider<AccessGuard> accessGuardProvider) {
        return new WorkflowObservationQueryService(adapter, accessGuardProvider);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
