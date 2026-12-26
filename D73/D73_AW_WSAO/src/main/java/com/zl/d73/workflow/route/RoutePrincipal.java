package com.zl.d73.workflow.route;

import com.zl.d73.access.AuthContext;
import com.zl.d73.access.AccessPolicyService;
import com.zl.d73.workflow.route.RouteGate;

import java.util.Set;

/**
 * 路由层看到的服务端身份投影（路由与业务分支）。
 *
 * <p><b>为什么再造一个投影而不是直接把 {@link AuthContext} 传进路由器</b>：
 * {@code AuthContext} 的构造权威在 {@code AuthContextFilter}（服务端凭据表解析），
 * 路由层若直接依赖它，单元测试就被迫伪造一整条凭据链。本投影只做四件事：
 * 身份是否在场、是否 ADMIN、设备作用域是否为空或为 {@code ALL} 哨兵、写面是否放行——
 * 四个布尔恰好是 {@link RouteGate} 四档准入所需的最小事实，<b>一列都不多</b>
 * （userId／deptId／token 摘要一律不进路由层，敏感面在构造处即被结构性排除）。</p>
 *
 * <p><b>权威不改判</b>：本类的每个事实都是从 {@code AuthContext} 与
 * {@code ToolCatalog} 的在册判据<b>原样搬运</b>（{@code isAdmin()} 转调、
 * {@code AccessPolicyService#SENTINEL} 常量复用），路由层没有任何"自己解释角色"的分支。
 * 真正的拦截权威仍在 {@code AccessGuard} 与 {@code ToolInvokeService} G3——本投影只是让
 * 拦截可以<b>提前一处</b>发生（DEC-07 甲 的预判点），工具层复判一次都不省（R4／I5）。</p>
 *
 * @param present        服务端身份是否在场（{@code AccessGuard#require()} 的等价事实）
 * @param admin          是否管理员角色（{@code AuthContext#isAdmin()} 原值）
 * @param deviceScopeOpen 设备作用域非空或含 {@code ALL} 哨兵（{@code PermissionScope} 在册形态）
 * @param writeAdmitted  写面三闸是否放行（取 {@code ToolCatalog#isWriteAdmitted} 的结果，非自研判据）
 * @author  项目迭代（路由与业务分支）
 */
public record RoutePrincipal(boolean present, boolean admin, boolean deviceScopeOpen, boolean writeAdmitted) {

    /** 无任何身份事实（本代所有拒绝轨的输入形制：路由必须给拒绝码而不是崩）。 */
    public static RoutePrincipal anonymous() {
        return new RoutePrincipal(false, false, false, false);
    }

    /**
     * 由服务端 {@link AuthContext} 与写面事实构建投影。
     *
     * @param context       服务端解析出的身份上下文，{@code null} 表示身份缺席（{@code app.access.enabled=false}
     *                      的本地形态亦走此路，此时路由层不得凭空认定有身份）
     * @param writeAdmitted 调用方从 {@code ToolCatalog#isWriteAdmitted(String)} 取到的写面结论
     */
    public static RoutePrincipal of(AuthContext context, boolean writeAdmitted) {
        if (context == null) {
            return new RoutePrincipal(false, false, false, writeAdmitted);
        }
        Set<String> scopes = context.deviceScopes();
        boolean scopeOpen = scopes != null
                && (!scopes.isEmpty() || scopes.contains(AccessPolicyService.SENTINEL));
        return new RoutePrincipal(true, context.isAdmin(), scopeOpen, writeAdmitted);
    }

    /** 测试与证据件用的显式构造（禁止在本类之外再拼一份默认值）。 */
    public static RoutePrincipal requirePresent(boolean admin, boolean deviceScopeOpen, boolean writeAdmitted) {
        return new RoutePrincipal(true, admin, deviceScopeOpen, writeAdmitted);
    }

    public RoutePrincipal {
        if (!present && (admin || deviceScopeOpen)) {
            throw new IllegalArgumentException("RT_PRINCIPAL_INCOHERENT: 身份缺席却携带权限事实");
        }
    }
}
