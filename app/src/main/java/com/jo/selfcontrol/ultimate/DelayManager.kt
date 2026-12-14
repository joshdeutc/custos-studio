package com.jo.selfcontrol.ultimate

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.UUID

object DelayManager {
    private const val TAG = "SelfControl.Delay"
    private const val FILE_NAME = "delay_config.json"

    data class DelayScheduleRule(
        val id: String,
        val startMinutes: Int,
        val endMinutes: Int,
        val delaySeconds: Int,
        val allowedDays: List<Int>
    )

    data class DelayState(
        val globalDelaySeconds: Int,
        val unlockSettingsUnlockTime: Long, // 0 = never requested, >0 = timestamp when settings will be unblocked
        val requestedConfigUpdates: List<PendingConfigUpdate>,
        val delaySchedule: List<DelayScheduleRule> = emptyList(),
        val pendingDelaySeconds: Int? = null,
        val pendingDelayExecuteAt: Long = 0L
    )

    data class PendingConfigUpdate(
        val id: String,
        val description: String,
        val newLimitsJson: String,
        val executeAt: Long,
        val targetType: String = "FULL_CONFIG",
        val targetKey: String = "",
        val isDelete: Boolean = false,
        val payloadJson: String = ""
    )

    @Volatile private var cachedState: DelayState? = null
    @Volatile private var lastStateModified: Long = 0L

    @Synchronized
    fun loadState(context: Context): DelayState {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) {
            val default = DelayState(
                globalDelaySeconds = 0,
                unlockSettingsUnlockTime = 0,
                requestedConfigUpdates = emptyList()
            )
            cachedState = default
            lastStateModified = 0L
            return default
        }
        val lastMod = file.lastModified()
        val mem = cachedState
        if (mem != null && lastMod == lastStateModified && lastMod > 0L) {
            return mem
        }
        return try {
            val json = JSONObject(file.readText())
            val delay = json.optInt("global_delay_seconds", 0)
            val unlockTime = json.optLong("unlock_time", 0L)

            val execAt = json.optLong("pending_delay_execute_at", 0L)
            val pendingSec = if (execAt > 0L && json.has("pending_delay_seconds")) {
                json.getInt("pending_delay_seconds")
            } else null
            
            val pendingArray = json.optJSONArray("pending_configs")
            val pendingList = mutableListOf<PendingConfigUpdate>()
            if (pendingArray != null) {
                for (i in 0 until pendingArray.length()) {
                    val obj = pendingArray.getJSONObject(i)
                    pendingList.add(PendingConfigUpdate(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        description = obj.optString("description", "Config change"),
                        newLimitsJson = obj.optString("config", ""),
                        executeAt = obj.getLong("execute_at"),
                        targetType = obj.optString("target_type", "FULL_CONFIG"),
                        targetKey = obj.optString("target_key", ""),
                        isDelete = obj.optBoolean("is_delete", false),
                        payloadJson = obj.optString("payload", obj.optString("config", ""))
                    ))
                }
            }

            val scheduleArray = json.optJSONArray("delay_schedule")
            val schedule = mutableListOf<DelayScheduleRule>()
            if (scheduleArray != null) {
                for (i in 0 until scheduleArray.length()) {
                    val obj = scheduleArray.getJSONObject(i)
                    val days = mutableListOf<Int>()
                    val daysRaw = obj.opt("allowed_days")
                    if (daysRaw is String && daysRaw == "*") {
                        days.addAll(0..6)
                    } else {
                        val arr = obj.optJSONArray("allowed_days")
                        if (arr != null) {
                            for (d in 0 until arr.length()) {
                                days.add(arr.getInt(d))
                            }
                        }
                    }
                    if (days.isEmpty()) {
                        days.addAll(0..6)
                    }

                    schedule.add(
                        DelayScheduleRule(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            startMinutes = obj.optInt("start_minutes", 0).coerceIn(0, 1439),
                            endMinutes = obj.optInt("end_minutes", 1440).coerceIn(0, 1440),
                            delaySeconds = obj.optInt("delay_seconds", 0).coerceAtLeast(0),
                            allowedDays = days.distinct().sorted()
                        )
                    )
                }
            }

            val result = DelayState(delay, unlockTime, pendingList, schedule, pendingSec, execAt)
            cachedState = result
            lastStateModified = lastMod
            result
        } catch (e: Exception) {
            Log.e(TAG, "Error reading delay_config.json: ${e.message}")
            DelayState(globalDelaySeconds = 0, unlockSettingsUnlockTime = 0, requestedConfigUpdates = emptyList())
        }
    }

    @Synchronized
    private fun saveState(context: Context, state: DelayState) {
        val file = File(context.filesDir, FILE_NAME)
        try {
            val json = JSONObject().apply {
                put("global_delay_seconds", state.globalDelaySeconds)
                put("unlock_time", state.unlockSettingsUnlockTime)
                val array = org.json.JSONArray()
                for (update in state.requestedConfigUpdates) {
                    val obj = JSONObject().apply {
                        put("id", update.id)
                        put("description", update.description)
                        put("config", update.newLimitsJson)
                        put("execute_at", update.executeAt)
                        put("target_type", update.targetType)
                        put("target_key", update.targetKey)
                        put("is_delete", update.isDelete)
                        put("payload", update.payloadJson)
                    }
                    array.put(obj)
                }
                put("pending_configs", array)
                val scheduleArray = org.json.JSONArray()
                for (rule in state.delaySchedule) {
                    val dayArr = if (rule.allowedDays.size == 7) {
                        "*"
                    } else {
                        org.json.JSONArray(rule.allowedDays)
                    }
                    val obj = JSONObject().apply {
                        put("id", rule.id)
                        put("start_minutes", rule.startMinutes)
                        put("end_minutes", rule.endMinutes)
                        put("delay_seconds", rule.delaySeconds)
                        put("allowed_days", dayArr)
                    }
                    scheduleArray.put(obj)
                }
                put("delay_schedule", scheduleArray)
                put("pending_delay_execute_at", state.pendingDelayExecuteAt)
                if (state.pendingDelaySeconds != null && state.pendingDelayExecuteAt > 0L) {
                    put("pending_delay_seconds", state.pendingDelaySeconds)
                } else {
                    remove("pending_delay_seconds")
                }
            }
            file.writeText(json.toString(2))
            cachedState = state
            lastStateModified = file.lastModified()
        } catch (e: Exception) {
            Log.e(TAG, "Error writing delay_config.json: ${e.message}")
        }
    }

    fun setGlobalDelay(context: Context, seconds: Int) {
        val state = loadState(context)
        saveState(
            context,
            state.copy(
                globalDelaySeconds = seconds,
                pendingDelaySeconds = null,
                pendingDelayExecuteAt = 0L
            )
        )
    }

    fun addScheduleRule(
        context: Context,
        startMinutes: Int,
        endMinutes: Int,
        delaySeconds: Int,
        allowedDays: List<Int>
    ) {
        val state = loadState(context)
        val newRule = DelayScheduleRule(
            id = UUID.randomUUID().toString(),
            startMinutes = startMinutes.coerceIn(0, 1439),
            endMinutes = endMinutes.coerceIn(0, 1440),
            delaySeconds = delaySeconds.coerceAtLeast(0),
            allowedDays = if (allowedDays.isEmpty()) (0..6).toList() else allowedDays.distinct().sorted()
        )
        saveState(context, state.copy(delaySchedule = state.delaySchedule + newRule))
    }

    fun removeScheduleRule(context: Context, ruleId: String) {
        val state = loadState(context)
        saveState(context, state.copy(delaySchedule = state.delaySchedule.filter { it.id != ruleId }))
    }

    private fun isInTimeWindow(nowMinutes: Int, start: Int, end: Int): Boolean {
        if (start == end) return false
        if (start < end) return nowMinutes >= start && nowMinutes < end
        return nowMinutes >= start || nowMinutes < end
    }

    private fun getEffectiveDelaySeconds(state: DelayState, nowMs: Long = System.currentTimeMillis()): Int {
        if (state.delaySchedule.isEmpty()) return state.globalDelaySeconds
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val day = cal.get(Calendar.DAY_OF_WEEK) - 1
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        var best = state.globalDelaySeconds
        for (rule in state.delaySchedule) {
            if (day !in rule.allowedDays) continue
            if (!isInTimeWindow(nowMinutes, rule.startMinutes, rule.endMinutes)) continue
            if (rule.delaySeconds > best) {
                best = rule.delaySeconds
            }
        }
        return best
    }

    fun getCurrentEffectiveDelaySeconds(context: Context): Int {
        val state = loadState(context)
        return getEffectiveDelaySeconds(state)
    }

    /**
     * Delay change: applied after current [globalDelaySeconds] (unless settings already unlocked / delay 0 handled by UI).
     */
    fun requestDelayChange(context: Context, newSeconds: Int) {
        val state = loadState(context)
        val effectiveDelaySeconds = getEffectiveDelaySeconds(state)
        val executeAt = System.currentTimeMillis() + effectiveDelaySeconds * 1000L
        saveState(
            context,
            state.copy(pendingDelaySeconds = newSeconds, pendingDelayExecuteAt = executeAt)
        )
        Log.i(TAG, "Delay change scheduled at $executeAt -> ${newSeconds}s")
    }

    fun cancelPendingDelayChange(context: Context) {
        val state = loadState(context)
        saveState(context, state.copy(pendingDelaySeconds = null, pendingDelayExecuteAt = 0L))
        Log.i(TAG, "Pending delay change cancelled")
    }

    fun applyPendingDelayIfReady(context: Context) {
        val state = loadState(context)
        val target = state.pendingDelaySeconds ?: return
        if (state.pendingDelayExecuteAt <= 0L) return
        if (System.currentTimeMillis() < state.pendingDelayExecuteAt) return
        saveState(
            context,
            state.copy(
                globalDelaySeconds = target,
                pendingDelaySeconds = null,
                pendingDelayExecuteAt = 0L
            )
        )
        Log.i(TAG, "Pending delay applied: ${target}s")
    }

    data class ConfiguredDelayItem(
        val title: String,
        val delaySeconds: Long,
        val isGlobal: Boolean = false,
        val description: String = ""
    )

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return "0s"
        val d = seconds / 86400L
        val h = (seconds % 86400L) / 3600L
        val m = (seconds % 3600L) / 60L
        val s = seconds % 60L
        return when {
            d > 0L -> if (h > 0L) "${d}d ${h}h" else "${d}d"
            h > 0L -> if (m > 0L) "${h}h ${m}m" else "${h}h"
            m > 0L -> if (s > 0L) "${m}m ${s}s" else "${m}m"
            else -> "${s}s"
        }
    }

    private fun getAppLabel(context: Context, pkg: String): String {
        return try {
            val pm = context.packageManager
            val ai = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(ai).toString()
        } catch (e: Exception) {
            pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    /**
     * Returns the list of all configured delays in the system:
     * - The general delay (always included)
     * - Any module or rule with a dedicated protection delay (if NOT aligned on global delay)
     * Sorted in descending order of duration.
     */
    fun getConfiguredDelays(context: Context): List<ConfiguredDelayItem> {
        val list = mutableListOf<ConfiguredDelayItem>()

        // 1. Global Delay
        val globalSec = getCurrentEffectiveDelaySeconds(context).toLong()
        list.add(
            ConfiguredDelayItem(
                title = "🌐 Global Delay",
                delaySeconds = globalSec,
                isGlobal = true,
                description = if (globalSec == 0L) "No delay (0s)" else formatDuration(globalSec)
            )
        )

        // 2. Whitelist Quarantine (only if active)
        try {
            val wlState = WhitelistManager.loadState(context)
            if (wlState.enabled) {
                val now = System.currentTimeMillis()
                val pendingDesc = if (wlState.pendingDisableExecuteAt > now) {
                    val rem = (wlState.pendingDisableExecuteAt - now) / 1000
                    " (⏳ Disabling in ${formatDuration(rem)})"
                } else ""

                if (!wlState.useGlobalDelay) {
                    val wlSec = wlState.quarantineDelayHours * 3600L
                    list.add(
                        ConfiguredDelayItem(
                            title = "🛡️ Whitelist Quarantine",
                            delaySeconds = wlSec,
                            isGlobal = false,
                            description = "${wlState.quarantineDelayHours}h (Dedicated)$pendingDesc"
                        )
                    )
                } else if (wlState.pendingDisableExecuteAt > now) {
                    list.add(
                        ConfiguredDelayItem(
                            title = "🛡️ Whitelist (Zero-Trust)",
                            delaySeconds = globalSec,
                            isGlobal = true,
                            description = "Aligned with global delay$pendingDesc"
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error reading Whitelist delay: ${e.message}")
        }

        // 3. ConfigManager rules (App Limits, Curfews, Install Blockers)
        try {
            val config = ConfigManager.loadConfig(context)

            val delayState = loadState(context)
            val pendingUpdates = delayState.requestedConfigUpdates

            // App limits
            for (limit in config.limits) {
                val sec = limit.protectionDelaySec
                val pendingInfo = getPendingAppLimit(context, limit.packageName)
                val pendingLimit = if (pendingInfo != null && !pendingInfo.second) pendingInfo.first else null
                val pendingSec = pendingLimit?.protectionDelaySec

                if (sec != null && sec > 0) {
                    val appName = getAppLabel(context, limit.packageName)
                    val desc = if (pendingSec != null && pendingSec != sec) {
                        "${formatDuration(sec.toLong())} (⏳ → ${formatDuration(pendingSec.toLong())})"
                    } else {
                        formatDuration(sec.toLong())
                    }
                    list.add(
                        ConfiguredDelayItem(
                            title = "📱 Limit: $appName",
                            delaySeconds = sec.toLong(),
                            isGlobal = false,
                            description = desc
                        )
                    )
                } else if (pendingSec != null && pendingSec > 0) {
                    val appName = getAppLabel(context, limit.packageName)
                    list.add(
                        ConfiguredDelayItem(
                            title = "📱 Limit: $appName",
                            delaySeconds = pendingSec.toLong(),
                            isGlobal = false,
                            description = "Global (⏳ → ${formatDuration(pendingSec.toLong())})"
                        )
                    )
                }
            }

            // Curfews
            for ((idx, rule) in config.periodBlocks.withIndex()) {
                val sec = rule.protectionDelaySec
                val targetApps = rule.packages.take(2).joinToString(", ") { getAppLabel(context, it) }
                val more = if (rule.packages.size > 2) " (+${rule.packages.size - 2})" else ""
                val label = if (targetApps.isNotBlank()) "🌙 Curfew ($targetApps$more)" else "🌙 Curfew #${idx + 1}"

                val pendingCurfew = pendingUpdates.find {
                    it.targetType == "CURFEW" && it.targetKey == rule.scheduleSignature() && !it.isDelete
                }?.let { runCatching { ConfigManager.parsePeriodBlockRule(JSONObject(it.payloadJson)) }.getOrNull() }
                val pendingSec = pendingCurfew?.protectionDelaySec

                if (sec != null && sec > 0) {
                    val desc = if (pendingSec != null && pendingSec != sec) {
                        "${formatDuration(sec.toLong())} (⏳ → ${formatDuration(pendingSec.toLong())})"
                    } else {
                        formatDuration(sec.toLong())
                    }
                    list.add(
                        ConfiguredDelayItem(
                            title = label,
                            delaySeconds = sec.toLong(),
                            isGlobal = false,
                            description = desc
                        )
                    )
                } else if (pendingSec != null && pendingSec > 0) {
                    list.add(
                        ConfiguredDelayItem(
                            title = label,
                            delaySeconds = pendingSec.toLong(),
                            isGlobal = false,
                            description = "Global (⏳ → ${formatDuration(pendingSec.toLong())})"
                        )
                    )
                }
            }

            // Install block groups
            for (group in config.installBlocks) {
                val sec = group.protectionDelaySec
                if (sec != null && sec > 0) {
                    list.add(
                        ConfiguredDelayItem(
                            title = "🚫 Blocker: ${group.name}",
                            delaySeconds = sec.toLong(),
                            isGlobal = false,
                            description = formatDuration(sec.toLong())
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error reading ConfigManager delays: ${e.message}")
        }

        // 4. Screen rules (ScreenRuleManager)
        try {
            val screenRules = ScreenRuleManager.load(context)
            for (r in screenRules) {
                val sec = r.protectionDelaySec
                val pendingTimer = ScreenRuleManager.pendingTimerChange(context, r.name)
                val pendingSec = pendingTimer?.targetDelaySec
                if (sec != null && sec > 0) {
                    val desc = if (pendingTimer != null) {
                        val targetLabel = if (pendingSec != null) formatDuration(pendingSec.toLong()) else "Global"
                        "${formatDuration(sec.toLong())} (⏳ → $targetLabel)"
                    } else {
                        formatDuration(sec.toLong())
                    }
                    list.add(
                        ConfiguredDelayItem(
                            title = "🔒 Screen: ${r.name}",
                            delaySeconds = sec.toLong(),
                            isGlobal = false,
                            description = desc
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error reading ScreenRuleManager delays: ${e.message}")
        }

        return list.sortedByDescending { it.delaySeconds }
    }

    /**
     * Checks whether the user is eligible to request an uninstallation / settings unlock.
     * Rules:
     * 1. No module or rule must have a custom / dedicated delay (all rules aligned to global).
     * 2. No delay reduction or pending delay execution must be in flight.
     * 3. The general delay must be 0.
     */
    fun checkUninstallEligibility(context: Context): Pair<Boolean, String?> {
        val now = System.currentTimeMillis()

        // 1. Check Whitelist (only if enabled)
        try {
            val wlState = WhitelistManager.loadState(context)
            if (wlState.enabled) {
                if (!wlState.useGlobalDelay) {
                    return false to "Whitelist uses a dedicated delay (${wlState.quarantineDelayHours}h). Align it with the global delay first."
                }
                if (wlState.pendingDelayExecuteAt > now) {
                    val rem = ((wlState.pendingDelayExecuteAt - now) / 1000)
                    return false to "A Whitelist delay change is still pending (${formatDuration(rem)} remaining)."
                }
                if (wlState.pendingDisableExecuteAt > now) {
                    val rem = ((wlState.pendingDisableExecuteAt - now) / 1000)
                    return false to "A Whitelist deactivation is still in progress (${formatDuration(rem)} remaining)."
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking Whitelist eligibility: ${e.message}")
        }

        // 2. Check ConfigManager rules (Limits, Curfews, Install Blockers)
        try {
            val config = ConfigManager.loadConfig(context)
            val customLimits = config.limits.filter { it.protectionDelaySec != null && it.protectionDelaySec > 0 }
            if (customLimits.isNotEmpty()) {
                val names = customLimits.joinToString(", ") { getAppLabel(context, it.packageName) }
                return false to "Some app limits have a dedicated protection delay ($names). Reset them to the global delay first."
            }

            val customCurfews = config.periodBlocks.filter { it.protectionDelaySec != null && it.protectionDelaySec > 0 }
            if (customCurfews.isNotEmpty()) {
                return false to "One or more curfews have a dedicated protection delay. Reset them to the global delay first."
            }

            val customGroups = config.installBlocks.filter { it.protectionDelaySec != null && it.protectionDelaySec > 0 }
            if (customGroups.isNotEmpty()) {
                val names = customGroups.joinToString(", ") { it.name }
                return false to "Some install-block groups have a dedicated delay ($names). Reset them to the global delay first."
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking ConfigManager eligibility: ${e.message}")
        }

        // 3. Check ScreenRuleManager
        try {
            val customScreenRules = ScreenRuleManager.load(context).filter { (it.protectionDelaySec ?: 0) > 0 }
            if (customScreenRules.isNotEmpty()) {
                val names = customScreenRules.joinToString(", ") { it.name }
                return false to "Some screen rules have a dedicated delay ($names). Reset them to the global delay first."
            }
            val pendingTimers = ScreenRuleManager.loadPendingTimerChanges(context).filter { it.executeAt > now }
            if (pendingTimers.isNotEmpty()) {
                return false to "Pending protection timer changes on screen rules are still active."
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking ScreenRuleManager eligibility: ${e.message}")
        }

        // 4. Check pending configuration or delay changes
        val delayState = loadState(context)
        if (delayState.requestedConfigUpdates.any { it.executeAt > now }) {
            return false to "Pending configuration changes are still waiting to take effect."
        }
        if (delayState.pendingDelayExecuteAt > now) {
            val rem = ((delayState.pendingDelayExecuteAt - now) / 1000)
            return false to "A global delay change is still pending (${formatDuration(rem)} remaining)."
        }

        // 5. Check that the global delay is 0
        val effectiveGlobalSec = getCurrentEffectiveDelaySeconds(context).toLong()
        if (effectiveGlobalSec > 0L) {
            return false to "Global delay must be set to 0 minutes (currently ${formatDuration(effectiveGlobalSec)})."
        }

        return true to null
    }

    // Unlocks settings temporarily to allow device admin removal / uninstallation
    fun requestSettingsUnlock(context: Context): Pair<Boolean, String?> {
        val eligibility = checkUninstallEligibility(context)
        if (!eligibility.first) {
            Log.w(TAG, "Settings unlock rejected: ${eligibility.second}")
            return eligibility
        }

        val state = loadState(context)
        val effectiveDelaySeconds = getEffectiveDelaySeconds(state)
        val unlockTime = System.currentTimeMillis() + (effectiveDelaySeconds * 1000L)
        saveState(context, state.copy(unlockSettingsUnlockTime = unlockTime))
        Log.i(TAG, "Settings unlock requested. Will unlock at: $unlockTime")
        return true to null
    }

    fun cancelSettingsUnlock(context: Context) {
        val state = loadState(context)
        saveState(context, state.copy(unlockSettingsUnlockTime = 0L))
        Log.i(TAG, "Settings unlock cancelled.")
    }

    fun isSettingsUnlocked(context: Context): Boolean {
        val state = loadState(context)
        if (state.unlockSettingsUnlockTime == 0L) return false
        return System.currentTimeMillis() >= state.unlockSettingsUnlockTime
    }
    
    fun getSettingsUnlockTime(context: Context): Long {
        return loadState(context).unlockSettingsUnlockTime
    }

    /**
     * Queue a config change behind the delay gate.
     *
     * [overrideDelaySeconds] lets the caller impose a per-rule `protection_delay_sec` instead of
     * the global effective delay — see `ConfigManager.requiredDefer`. Passing null keeps the
     * historical behaviour (global delay + active schedule rules).
     */
    fun requestConfigUpdate(
        context: Context,
        newConfigJson: String,
        description: String,
        overrideDelaySeconds: Int? = null
    ) {
        val state = loadState(context)
        val effectiveDelaySeconds = overrideDelaySeconds ?: getEffectiveDelaySeconds(state)
        val executeAt = System.currentTimeMillis() + (effectiveDelaySeconds * 1000L)

        val updatedList = state.requestedConfigUpdates.toMutableList()
        updatedList.add(
            PendingConfigUpdate(
                id = UUID.randomUUID().toString(),
                description = description,
                newLimitsJson = newConfigJson,
                executeAt = executeAt
            )
        )

        saveState(context, state.copy(requestedConfigUpdates = updatedList))
        Log.i(TAG, "Config update requested. Will apply at: $executeAt")
    }

    fun requestAppLimitUpdate(
        context: Context,
        pkg: String,
        newLimit: ConfigManager.AppLimit,
        description: String,
        overrideDelaySeconds: Int? = null
    ) {
        val state = loadState(context)
        val effectiveDelaySeconds = overrideDelaySeconds ?: getEffectiveDelaySeconds(state)
        val executeAt = System.currentTimeMillis() + (effectiveDelaySeconds * 1000L)

        // Remove any existing pending update for this same package
        val filtered = state.requestedConfigUpdates.filterNot {
            it.targetType == "APP_LIMIT" && it.targetKey == pkg
        }.toMutableList()

        val payload = ConfigManager.appLimitToJson(newLimit).toString()
        filtered.add(
            PendingConfigUpdate(
                id = UUID.randomUUID().toString(),
                description = description,
                newLimitsJson = payload,
                executeAt = executeAt,
                targetType = "APP_LIMIT",
                targetKey = pkg,
                isDelete = false,
                payloadJson = payload
            )
        )
        saveState(context, state.copy(requestedConfigUpdates = filtered))
        Log.i(TAG, "App limit update requested for $pkg. Will apply at: $executeAt")
    }

    fun requestAppLimitDelete(
        context: Context,
        pkg: String,
        description: String,
        overrideDelaySeconds: Int? = null
    ) {
        if (BuildConfig.PERMANENT_APP_LIMITS) {
            Log.w(TAG, "Refused app limit deletion request: flavor enforces PERMANENT_APP_LIMITS ($pkg)")
            return
        }
        val state = loadState(context)
        val effectiveDelaySeconds = overrideDelaySeconds ?: getEffectiveDelaySeconds(state)
        val executeAt = System.currentTimeMillis() + (effectiveDelaySeconds * 1000L)

        val filtered = state.requestedConfigUpdates.filterNot {
            it.targetType == "APP_LIMIT" && it.targetKey == pkg
        }.toMutableList()

        filtered.add(
            PendingConfigUpdate(
                id = UUID.randomUUID().toString(),
                description = description,
                newLimitsJson = "",
                executeAt = executeAt,
                targetType = "APP_LIMIT",
                targetKey = pkg,
                isDelete = true,
                payloadJson = ""
            )
        )
        saveState(context, state.copy(requestedConfigUpdates = filtered))
        Log.i(TAG, "App limit delete requested for $pkg. Will apply at: $executeAt")
    }

    fun cancelAppLimitUpdate(context: Context, pkg: String) {
        val state = loadState(context)
        val filtered = state.requestedConfigUpdates.filterNot {
            it.targetType == "APP_LIMIT" && it.targetKey == pkg
        }
        saveState(context, state.copy(requestedConfigUpdates = filtered))
    }

    fun getPendingAppLimit(context: Context, pkg: String): Pair<ConfigManager.AppLimit?, Boolean>? {
        val state = loadState(context)
        val now = System.currentTimeMillis()
        val update = state.requestedConfigUpdates
            .filter { it.targetType == "APP_LIMIT" && it.targetKey == pkg && it.executeAt > now }
            .maxByOrNull { it.executeAt } ?: return null
        if (update.isDelete) return Pair(null, true)
        return try {
            val limit = ConfigManager.parseAppLimit(JSONObject(update.payloadJson))
            Pair(limit, false)
        } catch (e: Exception) {
            null
        }
    }

    fun requestCurfewUpdate(
        context: Context,
        sig: String,
        newRule: ConfigManager.PeriodBlockRule,
        description: String,
        overrideDelaySeconds: Int? = null
    ) {
        val state = loadState(context)
        val effectiveDelaySeconds = overrideDelaySeconds ?: getEffectiveDelaySeconds(state)
        val executeAt = System.currentTimeMillis() + (effectiveDelaySeconds * 1000L)

        val filtered = state.requestedConfigUpdates.filterNot {
            it.targetType == "CURFEW" && it.targetKey == sig
        }.toMutableList()

        val payload = ConfigManager.periodBlockRuleToJson(newRule).toString()
        filtered.add(
            PendingConfigUpdate(
                id = UUID.randomUUID().toString(),
                description = description,
                newLimitsJson = payload,
                executeAt = executeAt,
                targetType = "CURFEW",
                targetKey = sig,
                isDelete = false,
                payloadJson = payload
            )
        )
        saveState(context, state.copy(requestedConfigUpdates = filtered))
    }

    fun requestCurfewDelete(
        context: Context,
        sig: String,
        description: String,
        overrideDelaySeconds: Int? = null
    ) {
        val state = loadState(context)
        val effectiveDelaySeconds = overrideDelaySeconds ?: getEffectiveDelaySeconds(state)
        val executeAt = System.currentTimeMillis() + (effectiveDelaySeconds * 1000L)

        val filtered = state.requestedConfigUpdates.filterNot {
            it.targetType == "CURFEW" && it.targetKey == sig
        }.toMutableList()

        filtered.add(
            PendingConfigUpdate(
                id = UUID.randomUUID().toString(),
                description = description,
                newLimitsJson = "",
                executeAt = executeAt,
                targetType = "CURFEW",
                targetKey = sig,
                isDelete = true,
                payloadJson = ""
            )
        )
        saveState(context, state.copy(requestedConfigUpdates = filtered))
    }

    fun requestInstallBlockUpdate(
        context: Context,
        groupName: String,
        newGroup: ConfigManager.InstallBlockGroup,
        description: String,
        overrideDelaySeconds: Int? = null
    ) {
        val state = loadState(context)
        val effectiveDelaySeconds = overrideDelaySeconds ?: getEffectiveDelaySeconds(state)
        val executeAt = System.currentTimeMillis() + (effectiveDelaySeconds * 1000L)

        val filtered = state.requestedConfigUpdates.filterNot {
            it.targetType == "INSTALL_BLOCK" && it.targetKey == groupName
        }.toMutableList()

        val payload = ConfigManager.installBlockGroupToJson(newGroup).toString()
        filtered.add(
            PendingConfigUpdate(
                id = UUID.randomUUID().toString(),
                description = description,
                newLimitsJson = payload,
                executeAt = executeAt,
                targetType = "INSTALL_BLOCK",
                targetKey = groupName,
                isDelete = false,
                payloadJson = payload
            )
        )
        saveState(context, state.copy(requestedConfigUpdates = filtered))
    }

    fun requestInstallBlockDelete(
        context: Context,
        groupName: String,
        description: String,
        overrideDelaySeconds: Int? = null
    ) {
        val state = loadState(context)
        val effectiveDelaySeconds = overrideDelaySeconds ?: getEffectiveDelaySeconds(state)
        val executeAt = System.currentTimeMillis() + (effectiveDelaySeconds * 1000L)

        val filtered = state.requestedConfigUpdates.filterNot {
            it.targetType == "INSTALL_BLOCK" && it.targetKey == groupName
        }.toMutableList()

        filtered.add(
            PendingConfigUpdate(
                id = UUID.randomUUID().toString(),
                description = description,
                newLimitsJson = "",
                executeAt = executeAt,
                targetType = "INSTALL_BLOCK",
                targetKey = groupName,
                isDelete = true,
                payloadJson = ""
            )
        )
        saveState(context, state.copy(requestedConfigUpdates = filtered))
    }

    fun cancelConfigUpdates(context: Context) {
        val state = loadState(context)
        saveState(context, state.copy(requestedConfigUpdates = emptyList()))
    }

    fun cancelConfigUpdate(context: Context, updateId: String) {
        val state = loadState(context)
        saveState(
            context,
            state.copy(requestedConfigUpdates = state.requestedConfigUpdates.filter { it.id != updateId })
        )
    }

    fun cancelCurfewUpdate(context: Context, sig: String) {
        val state = loadState(context)
        val filtered = state.requestedConfigUpdates.filterNot {
            it.targetType == "CURFEW" && it.targetKey == sig
        }
        saveState(context, state.copy(requestedConfigUpdates = filtered))
    }

    fun getLatestPendingConfigJson(context: Context): String? {
        val now = System.currentTimeMillis()
        return loadState(context).requestedConfigUpdates
            .filter { it.targetType == "FULL_CONFIG" && it.newLimitsJson.isNotBlank() && it.executeAt > now }
            .maxByOrNull { it.executeAt }
            ?.newLimitsJson
    }

    fun getEffectiveEditableConfig(context: Context): ConfigManager.Config {
        val now = System.currentTimeMillis()
        var activeConfig = ConfigManager.loadConfig(context)
        val pending = loadState(context).requestedConfigUpdates
            .filter { it.executeAt > now }
            .sortedBy { it.executeAt }

        for (update in pending) {
            activeConfig = when (update.targetType) {
                "APP_LIMIT" -> {
                    val pkg = update.targetKey
                    if (update.isDelete) {
                        activeConfig.copy(limits = activeConfig.limits.filter { it.packageName != pkg })
                    } else {
                        val newLimit = runCatching { ConfigManager.parseAppLimit(JSONObject(update.payloadJson)) }.getOrNull()
                        if (newLimit != null) {
                            activeConfig.copy(limits = activeConfig.limits.filter { it.packageName != pkg } + newLimit)
                        } else activeConfig
                    }
                }
                "CURFEW" -> {
                    val sig = update.targetKey
                    if (update.isDelete) {
                        activeConfig.copy(periodBlocks = activeConfig.periodBlocks.filter { it.scheduleSignature() != sig })
                    } else {
                        val newRule = runCatching { ConfigManager.parsePeriodBlockRule(JSONObject(update.payloadJson)) }.getOrNull()
                        if (newRule != null) {
                            activeConfig.copy(periodBlocks = activeConfig.periodBlocks.filter { it.scheduleSignature() != sig } + newRule)
                        } else activeConfig
                    }
                }
                "INSTALL_BLOCK" -> {
                    val name = update.targetKey
                    if (update.isDelete) {
                        activeConfig.copy(installBlocks = activeConfig.installBlocks.filter { it.name != name })
                    } else {
                        val newGroup = runCatching { ConfigManager.parseInstallBlockGroup(JSONObject(update.payloadJson)) }.getOrNull()
                        if (newGroup != null) {
                            activeConfig.copy(installBlocks = activeConfig.installBlocks.filter { it.name != name } + newGroup)
                        } else activeConfig
                    }
                }
                "FULL_CONFIG" -> {
                    ConfigManager.fromJsonString(update.newLimitsJson) ?: activeConfig
                }
                else -> activeConfig
            }
        }
        return activeConfig
    }

    // Called periodically by LimitService to check pending configs
    fun applyPendingConfigsIfReady(context: Context) {
        val state = loadState(context)
        if (state.requestedConfigUpdates.isEmpty()) return

        val now = System.currentTimeMillis()
        val readyUpdates = state.requestedConfigUpdates.filter { it.executeAt <= now }
        if (readyUpdates.isEmpty()) return

        var activeConfig = ConfigManager.loadConfig(context)

        for (update in readyUpdates.sortedBy { it.executeAt }) {
            activeConfig = when (update.targetType) {
                "APP_LIMIT" -> {
                    val pkg = update.targetKey
                    if (update.isDelete) {
                        activeConfig.copy(limits = activeConfig.limits.filter { it.packageName != pkg })
                    } else {
                        val newLimit = runCatching { ConfigManager.parseAppLimit(JSONObject(update.payloadJson)) }.getOrNull()
                        if (newLimit != null) {
                            val newLimits = activeConfig.limits.filter { it.packageName != pkg }.toMutableList()
                            newLimits.add(newLimit)
                            activeConfig.copy(limits = newLimits)
                        } else activeConfig
                    }
                }
                "CURFEW" -> {
                    val sig = update.targetKey
                    if (update.isDelete) {
                        if (BuildConfig.PERMANENT_CURFEW) {
                            Log.w(TAG, "Ignored pending curfew deletion: PERMANENT_CURFEW is true ($sig)")
                            activeConfig
                        } else {
                            activeConfig.copy(periodBlocks = activeConfig.periodBlocks.filter { it.scheduleSignature() != sig })
                        }
                    } else {
                        val newRule = runCatching { ConfigManager.parsePeriodBlockRule(JSONObject(update.payloadJson)) }.getOrNull()
                        if (newRule != null) {
                            val newRules = activeConfig.periodBlocks.filter { it.scheduleSignature() != sig }.toMutableList()
                            newRules.add(newRule)
                            activeConfig.copy(periodBlocks = newRules)
                        } else activeConfig
                    }
                }
                "INSTALL_BLOCK" -> {
                    val name = update.targetKey
                    if (update.isDelete) {
                        activeConfig.copy(installBlocks = activeConfig.installBlocks.filter { it.name != name })
                    } else {
                        val newGroup = runCatching { ConfigManager.parseInstallBlockGroup(JSONObject(update.payloadJson)) }.getOrNull()
                        if (newGroup != null) {
                            val newGroups = activeConfig.installBlocks.filter { it.name != name }.toMutableList()
                            newGroups.add(newGroup)
                            activeConfig.copy(installBlocks = newGroups)
                        } else activeConfig
                    }
                }
                else -> {
                    ConfigManager.fromJsonString(update.newLimitsJson) ?: activeConfig
                }
            }
        }

        ConfigManager.saveConfig(context, activeConfig)

        val remaining = state.requestedConfigUpdates.filter { it.executeAt > now }
        saveState(context, state.copy(requestedConfigUpdates = remaining))
        Log.i(TAG, "Applied ${readyUpdates.size} pending config updates.")
    }
}
