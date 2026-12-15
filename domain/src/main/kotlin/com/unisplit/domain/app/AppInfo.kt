package com.unisplit.domain.app

data class AppInfo(val name: String)

interface AppInfoRepository {
    fun getAppInfo(): AppInfo
}
