package com.zl.d65.tool.approval;

import com.zl.d65.tool.audit.TicketApprovalLedger;
import com.zl.d65.tool.draft.TicketDraftExpiryPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;

/**
 * 审批通道装配（任务书 §11 A10 附属；HumanApprovalConfiguration）。
 *
 * <p><b>装配域口径（申报）</b>：审批是「人的通道」，不挂在 {@code app.tool.enabled}
 * （模型工具面总开关）之下——{@code AccessGuard}/{@code AuditService} 一律经
 * {@code ObjectProvider} 由使用方感知开关，本域 Bean 恒装配但<b>不构成模型可达面</b>
 * （catalog 零动作，I1 三层证明不受影响）。只读部署（{@code allow-write=false}）下
 * 审批通道同样在位：没有可审草稿时端点恒 4042，行为可预期。</p>
 *
 * <p>台账落点：与工具台账同目录的兄弟文件 {@code approval-ledger.jsonl}
 * （{@code app.tool.ledger-path} 的父目录派生，H2-5：不动工具台账列面）；
 * 可用 {@code app.tool.approval-ledger-path} 显式覆盖（测试注入点）。</p>
 */
@Configuration(proxyBeanMethods = false)
public class TicketApprovalConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(TicketApprovalConfiguration.class);

    /** 服务层时钟字段（§5.3 注入点；测试换固定 Clock 的唯一轴）。 */
    @Bean
    public Clock approvalClock() {
        return Clock.systemUTC();
    }

    /** 审批 JSONL 台账（默认与工具台账同目录兄弟文件；测试经属性覆盖到 temp 路径）。 */
    @Bean
    public TicketApprovalLedger ticketApprovalLedger(
            @Value("${app.tool.approval-ledger-path:}") String explicit,
            @Value("${app.tool.ledger-path:docs/temp_docs/D65/tool-ledger.jsonl}") String toolLedger) {
        Path file = (explicit == null || explicit.isBlank())
                ? Paths.get(toolLedger).toAbsolutePath().getParent().resolve("approval-ledger.jsonl")
                : Paths.get(explicit).toAbsolutePath();
        LOG.info("ticket_approval_ledger_path={} ttl_default={}ms", file,
                TicketDraftExpiryPolicy.TTL_DEFAULT_MILLIS);
        return new TicketApprovalLedger(file);
    }
}
