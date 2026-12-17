package com.zl.d64.tool.port;

import com.zl.d64.tool.port.model.AttributionStatus;
import com.zl.d64.tool.port.model.DocumentAttribution;

/**
 * 文档归因回读端口（D-05 新增唯一端口；整改三升级为三态契约）。
 *
 * <p>口径（整改三）：{@code resolve} 恒返回非空 {@link DocumentAttribution}，
 * 归因语义内置于 {@code status} 三态——彻底废弃旧 {@code Optional.empty()}
 * 的歧义通道（empty 曾被 adapter 解读为"公共语料放行"，UNKNOWN 与 PUBLIC
 * 混同是本轮整改的核心安全缺陷）。</p>
 *
 * <p>异常纪律（KP3）：回读层故障（DB 不可达等）必须上抛，禁吞成
 * UNKNOWN——"归因不可判定（系统故障）"与"登记缺失（数据事实）"都必须
 * 与"公共放行"区分：前者走 TOOL_UPSTREAM_ERROR，后者 fail-closed 丢弃。</p>
 */
public interface DocumentAttributionPort {

    /**
     * 判定 documentId 的归因状态。
     *
     * @param documentId 文档编号（null/空白按 UNKNOWN 处理）
     * @return 恒非空；三态语义见 {@link AttributionStatus}
     */
    DocumentAttribution resolve(String documentId);
}
