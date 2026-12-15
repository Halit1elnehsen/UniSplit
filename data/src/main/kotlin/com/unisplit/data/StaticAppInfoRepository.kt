package com.unisplit.data

import com.unisplit.domain.app.AppInfo
import com.unisplit.domain.app.AppInfoRepository

class StaticAppInfoRepository : AppInfoRepository {
    override fun getAppInfo(): AppInfo = AppInfo(name = "UniSplit")
}
