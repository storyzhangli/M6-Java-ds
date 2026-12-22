package com.zl.d69.tool;

import com.zl.d69.tool.ToolCatalog;

/**
 * 工具副作用分级（任务书 §6.1）。
 *
 * <p>本迭代全部注册工具恒为 NONE；AUDIT_ONLY 指仅台账追加（不触任何存储写面）；
 * REMOTE_READ 为真实轨预留；DB_WRITE 常量存在但注册期即被
 * {@link ToolCatalog} 拒绝（KP7）。</p>
 */
public enum ToolSideEffect {

    /** 零副作用纯读。 */
    NONE,

    /** 仅调用台账文件追加，不触业务存储。 */
    AUDIT_ONLY,

    /** 远程只读（真实模型轨/外部 API，需授权）。 */
    REMOTE_READ,

    /** 写库语义。禁止注册（构造期拒绝）。 */
    DB_WRITE
}
