package com.zl.d73.tool.port;

import com.zl.d73.tool.port.model.ManualHitView;
import com.zl.d73.tool.port.model.ManualSearchArgs;

import java.util.List;

/**
 * 故障手册检索端口（唯一 REAL 数据适配器契约，F11）。
 *
 * <p>实现必须委托 {@code knowledge.KnowledgeRetrievalService.search}（词面轨），
 * 禁另写检索算法（F11）；命中级权限过滤委托 {@code AccessGuard.requireDocumentVisible}
 * （H5 零第二套逻辑）。</p>
 */
public interface FaultManualSearchPort {

    List<ManualHitView> searchManual(ManualSearchArgs args);
}
