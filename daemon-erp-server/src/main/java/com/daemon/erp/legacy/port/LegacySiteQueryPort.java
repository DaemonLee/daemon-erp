package com.daemon.erp.legacy.port;

import com.daemon.erp.legacy.model.LegacyQueryResult;
import com.daemon.erp.legacy.model.LegacySite;

/**
 * 原生站点主数据只读查询端口。Controller 只依赖该接口，不依赖原生业务类。
 */
public interface LegacySiteQueryPort {

    LegacyQueryResult<LegacySite> findSite(String siteId);
}
