package com.daemon.erp.legacy.adapter;

import com.blueseer.adm.admData;
import com.blueseer.utl.BlueSeerUtils;
import com.daemon.erp.legacy.context.LegacyContextNotInitializedException;
import com.daemon.erp.legacy.context.LegacyInvocationException;
import com.daemon.erp.legacy.context.LegacyRuntimeContext;
import com.daemon.erp.legacy.model.LegacyQueryResult;
import com.daemon.erp.legacy.model.LegacySite;
import com.daemon.erp.legacy.port.LegacySiteQueryPort;

import java.util.Objects;

/**
 * 复用原生 admData.getSiteMstr 的只读站点查询适配器。
 * 仅在该类内部接触原生类型，并把结果转换为兼容层模型。
 */
public final class NativeSiteQueryAdapter implements LegacySiteQueryPort {

    private static final int MESSAGE_INDEX = 1;

    private final LegacyRuntimeContext context;

    public NativeSiteQueryAdapter(LegacyRuntimeContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    @Override
    public LegacyQueryResult<LegacySite> findSite(String siteId) {
        if (siteId == null || siteId.isBlank()) {
            return LegacyQueryResult.failure("站点编号不能为空");
        }
        try {
            return context.call(
                    () -> convert(siteId, admData.getSiteMstr(new String[]{siteId})));
        } catch (LegacyContextNotInitializedException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new LegacyInvocationException("原生站点查询执行失败", e);
        }
    }

    private static LegacyQueryResult<LegacySite> convert(String siteId, admData.site_mstr nativeSite) {
        if (nativeSite == null) {
            return LegacyQueryResult.failure("原生查询未返回结果对象");
        }
        String[] message = nativeSite.m();
        if (message == null || message.length == 0) {
            return LegacyQueryResult.failure("原生查询未返回状态信息");
        }
        if (BlueSeerUtils.SuccessBit.equals(message[0])) {
            return LegacyQueryResult.success(new LegacySite(
                    nativeSite.site_site(),
                    nativeSite.site_desc(),
                    nativeSite.site_city(),
                    nativeSite.site_state(),
                    nativeSite.site_country(),
                    nativeSite.site_phone(),
                    nativeSite.site_web()));
        }
        String detail = message.length > MESSAGE_INDEX ? message[MESSAGE_INDEX] : "";
        String noRecordMessage = BlueSeerUtils.getMessageTag(1001);
        if (!noRecordMessage.isBlank() && noRecordMessage.equals(detail)) {
            return LegacyQueryResult.notFound(siteId);
        }
        return LegacyQueryResult.failure(detail.isEmpty() ? "原生站点查询失败" : detail);
    }
}
