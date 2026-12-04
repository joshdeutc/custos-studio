package com.jo.selfcontrol.ultimate

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Receives adb commands.
 *
 * Status:
 *   adb shell am broadcast -a com.custos.studio.app.STATUS
 *
 * Emergency backdoor:
 *   adb shell am broadcast -a com.custos.studio.app.REMOVE_OWNER
 *
 * Open a time-boxed install window. Defaults to InstallWindowManager.DEFAULT_MINUTES; the window
 * closes itself on the device's own clock, so adb dying in the meantime is a non-event:
 *   adb shell am broadcast -p com.custos.studio.app \
 *     -a com.custos.studio.app.ALLOW_INSTALL
 *   adb shell am broadcast -p com.custos.studio.app \
 *     -a com.custos.studio.app.ALLOW_INSTALL --ei minutes 30
 *
 * Close the window early. A hardening, so it always applies immediately:
 *   adb shell am broadcast -a com.custos.studio.app.BLOCK_INSTALL
 *
 * Recovery — force-unsuspend every package suspended by our DO admin.
 * Useful when an app is stuck "App paused" after a daily reset bug or service kill.
 *   adb shell am broadcast -p com.custos.studio.app -a com.custos.studio.app.UNSUSPEND_ALL
 *
 * Import an install blocklist CSV (group,package) pushed to the device.
 * Add-only merge, so it is a hardening and applies immediately — no delay gate.
 *
 * The file MUST land in our own external files dir. Scoped storage (Android 11+) denies us
 * /sdcard with EACCES since we hold no storage permission, while `adb push` can still write
 * there — so this is the one path that works for both sides:
 *   adb push blocklist.csv /sdcard/Android/data/com.jo.selfcontrol.ultimate/files/blocklist.csv
 *   adb shell am broadcast -p com.custos.studio.app \
 *     -a com.custos.studio.app.IMPORT_INSTALL_BLOCKS \
 *     --es path /sdcard/Android/data/com.jo.selfcontrol.ultimate/files/blocklist.csv
 */
class CommandReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            "com.custos.studio.app.STATUS" -> handleStatus(context)
            "com.custos.studio.app.REMOVE_OWNER" -> handleRemoveOwner(context)
            "com.custos.studio.app.ALLOW_INSTALL" -> handleAllowInstall(context, intent)
            "com.custos.studio.app.BLOCK_INSTALL" -> handleBlockInstall(context)
            "com.custos.studio.app.UNSUSPEND_ALL" -> handleUnsuspendAll(context)
            "com.custos.studio.app.LEARN_SCREEN" -> handleLearnScreen(
                intent.getStringExtra("pkg"), intent.getStringExtra("name")
            )
            "com.custos.studio.app.REMOVE_SCREEN_RULE" ->
                handleRemoveScreenRule(context, intent.getStringExtra("name"))
            "com.custos.studio.app.LIST_SCREEN_RULES" -> handleListScreenRules(context)
            "com.custos.studio.app.EXPORT_LOG" -> handleExportLog(context)
            "com.custos.studio.app.CLEAR_LOG" -> handleClearLog(context)
            "com.custos.studio.app.IMPORT_INSTALL_BLOCKS" ->
                handleImportInstallBlocks(context, intent.getStringExtra("path"))
            "com.custos.studio.app.UNINSTALL_RESULT" -> handleUninstallResult(context, intent)
            "com.custos.studio.app.STATUS_WHITELIST" -> handleStatusWhitelist(context)
            "com.custos.studio.app.SET_WHITELIST_ENABLED" -> handleSetWhitelistEnabled(context, intent)
            "com.custos.studio.app.SET_WHITELIST_DELAY" -> handleSetWhitelistDelay(context, intent)
            "com.custos.studio.app.ENFORCE_WHITELIST" -> handleEnforceWhitelist(context)
            "com.custos.studio.app.REQUEST_WHITELIST_APP" -> handleRequestWhitelistApp(context, intent)
            "com.custos.studio.app.CANCEL_WHITELIST_APP" -> handleCancelWhitelistApp(context, intent)
            "com.custos.studio.app.CANCEL_DISABLE_WHITELIST" -> handleCancelDisableWhitelist(context)
            "com.custos.studio.app.REMOVE_WHITELIST_APP" -> handleRemoveWhitelistApp(context, intent)
            "com.custos.studio.app.REMOVE_APP_LIMIT" -> handleRemoveAppLimit(context, intent)
            "com.custos.studio.app.SET_APP_LIMIT" -> handleSetAppLimit(context, intent)
            "com.custos.studio.app.REMOVE_CURFEW" -> handleRemoveCurfew(context, intent)
            "com.custos.studio.app.SET_CURFEW" -> handleSetCurfew(context, intent)
            "com.custos.studio.app.CHECK_WHITELIST_EXPIRATION" ->
                WhitelistManager.checkAndPromotePendingRequests(context)
            "com.custos.studio.app.SET_PRIVATE_DNS" -> handleSetPrivateDns(context, intent)
            "com.custos.studio.app.GET_PRIVATE_DNS" -> handleGetPrivateDns(context)
        }
    }

    private fun handleImportInstallBlocks(context: Context, path: String?) {
        if (path.isNullOrBlank()) {
            Log.e("SelfControl.Cmd", "IMPORT_INSTALL_BLOCKS: missing --es path")
            return
        }
        val text = InstallBlockManager.readCsvFile(path)
        if (text == null) {
            Log.e("SelfControl.Cmd", "IMPORT_INSTALL_BLOCKS: cannot read $path")
            return
        }
        val result = InstallBlockManager.parseCsv(text)
        if (result.entries.isEmpty()) {
            Log.e("SelfControl.Cmd", "IMPORT_INSTALL_BLOCKS: no valid row in $path")
            return
        }
        val current = ConfigManager.loadConfig(context)
        val merged = InstallBlockManager.mergeIntoConfig(current, result)
        ConfigManager.saveConfig(context, merged)
        val summary = "${result.packageCount} package(s) / ${result.groupCount} group(s)" +
            if (result.rejected.isEmpty()) "" else ", ${result.rejected.size} line(s) rejected"
        Log.w("SelfControl.Cmd", "=== IMPORT_INSTALL_BLOCKS → $summary ===")
        EventLog.log(context, "CMD", "IMPORT_INSTALL_BLOCKS $path → $summary")
    }

    private fun handleExportLog(context: Context) {
        val path = EventLog.exportToExternal(context)
        Log.w("SelfControl.Cmd", "=== EXPORT_LOG → $path ===")
        EventLog.log(context, "CMD", "EXPORT_LOG → $path")
    }

    private fun handleClearLog(context: Context) {
        Log.w("SelfControl.Cmd", "=== CLEAR_LOG ===")
        EventLog.clear(context)
        EventLog.log(context, "CMD", "log cleared")
    }

    /**
     * Start a guided screen-learning session. Driven from adb for now; the same entry point is what a
     * button in MainActivity would call, since everything after this happens on the floating overlay.
     */
    private fun handleLearnScreen(pkg: String?, name: String?) {
        if (pkg.isNullOrBlank()) {
            Log.e("SelfControl.Cmd", "LEARN_SCREEN: missing --es pkg")
            return
        }
        val svc = AppWatcherService.serviceInstance
        if (svc == null) {
            Log.e("SelfControl.Cmd", "LEARN_SCREEN: accessibility service not connected")
            return
        }
        Log.w("SelfControl.Cmd", "=== LEARN_SCREEN pkg=$pkg ===")
        ScreenLearnSession.start(svc, pkg, name?.takeIf { it.isNotBlank() } ?: "Rule $pkg")
    }

    /**
     * Developer escape hatch: remove a screen rule by name, bypassing the `me`-flavor permanence.
     * Reachable only over adb, which is the whole point — the phone UI keeps rules permanent while a
     * PC can still lift a bad one, without hand-editing the rules file.
     *   adb shell am broadcast -p com.custos.studio.app \
     *     -a com.custos.studio.app.REMOVE_SCREEN_RULE --es name "WhatsApp_Actus"
     */
    private fun handleRemoveScreenRule(context: Context, name: String?) {
        if (name.isNullOrBlank()) {
            Log.e("SelfControl.Cmd", "REMOVE_SCREEN_RULE: missing --es name")
            return
        }
        val removed = ScreenRuleManager.removeImmediate(context, name)
        Log.w("SelfControl.Cmd", "=== REMOVE_SCREEN_RULE '$name' → ${if (removed) "removed" else "not found"} ===")
    }

    /** List current screen rules to logcat, so the exact name for REMOVE_SCREEN_RULE is discoverable. */
    private fun handleListScreenRules(context: Context) {
        val rules = ScreenRuleManager.load(context)
        Log.w("SelfControl.Cmd", "=== SCREEN RULES (${rules.size}) ===")
        for (r in rules) {
            Log.w(
                "SelfControl.Cmd",
                "  '${r.name}' pkg=${r.packageName} markers=${r.blockedIds.size} " +
                    "ok=${r.successes} fail=${r.failures}"
            )
        }
    }

    private fun handleUnsuspendAll(context: Context) {
        Log.w("SelfControl.Cmd", "=== UNSUSPEND_ALL (manual) ===")
        DeviceOwnerHelper.clearAllStuckSuspensions(context)
        val hidden = WhitelistManager.loadHiddenState(context)
        for (pkg in hidden) {
            DeviceOwnerHelper.hideApp(context, pkg, false)
        }
        WhitelistManager.saveHiddenState(context, emptySet())
        WhitelistManager.enforce(context)
        Log.w("SelfControl.Cmd", "=== UNSUSPEND_ALL completed: un-hid ${hidden.size} apps ===")
    }

    private fun handleAllowInstall(context: Context, intent: Intent) {
        val minutes = intent.getIntExtra("minutes", InstallWindowManager.DEFAULT_MINUTES)
        Log.w("SelfControl.Cmd", "=== ALLOW_INSTALL ($minutes min requested) ===")
        InstallWindowManager.open(context, minutes)
    }

    private fun handleBlockInstall(context: Context) {
        Log.w("SelfControl.Cmd", "=== BLOCK_INSTALL ===")
        InstallWindowManager.close(context, "BLOCK_INSTALL")
    }

    private fun handleRemoveOwner(context: Context) {
        Log.w("SelfControl.Cmd", "=== EMERGENCY BACKDOOR TRIGGERED ===")
        // 1. Force unlock the settings immediately (bypasses any delay)
        val state = DelayManager.loadState(context)
        // Setting unlock time to 1 forces it to be unlocked immediately, preventing UI loops
        val file = java.io.File(context.filesDir, "delay_config.json")
        try {
            val json = org.json.JSONObject().apply {
                put("global_delay_seconds", state.globalDelaySeconds)
                put("unlock_time", 1L) // Instant unlock
                put("pending_configs", org.json.JSONArray())
                put("pending_delay_execute_at", 0L)
            }
            file.writeText(json.toString(2))
        } catch(e: Exception) {}

        Log.w("SelfControl.Cmd", "Settings protection unlocked.")

        // 2. Clear Device Owner / Device Admin so uninstall can proceed
        try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
            val adminComponent = ComponentName(context, AdminReceiver::class.java)
            if (DeviceOwnerHelper.isDeviceOwner(context)) {
                DeviceOwnerHelper.clearDeviceOwner(context)
            } else if (dpm.isAdminActive(adminComponent)) {
                dpm.removeActiveAdmin(adminComponent)
                Log.w("SelfControl.Cmd", "Device Admin disabled.")
            } else {
                Log.w("SelfControl.Cmd", "No device admin / owner active for this app.")
            }
        } catch (e: Exception) {
            Log.e("SelfControl.Cmd", "Failed to clear policy: ${e.message}", e)
        }
    }

    private fun handleStatus(context: Context) {
        Log.i("SelfControl.Cmd", "=== STATUS REPORT ===")
        val fgsRunning = LimitService.isRunning
        Log.i("SelfControl.Cmd", "LimitService running: $fgsRunning")
        
        val a11yBound = AppWatcherService.isBound
        Log.i("SelfControl.Cmd", "AccessibilityService bound: $a11yBound")

        val currentForeground = AppWatcherService.currentForegroundApp
        Log.i("SelfControl.Cmd", "Current App: $currentForeground")

        val limits = LimitService.getLimits()
        Log.i("SelfControl.Cmd", "Monitored apps: ${limits.size}")
        
        val usage = LimitService.getUsageData()
        Log.i("SelfControl.Cmd", "Usage tracking details: ${usage.size} apps tracked today")
        
        val blocked = LimitService.getBlockedApps()
        Log.i("SelfControl.Cmd", "Blocked apps: $blocked")

        val nuclear = LimitService.getNuclearState()
        if (nuclear != null && nuclear.active) {
            Log.i("SelfControl.Cmd", "NUCLEAR MODE ACTIVE until ${nuclear.endTimestamp}")
        }
        Log.i("SelfControl.Cmd", "======================")
    }

    private fun handleUninstallResult(context: Context, intent: Intent) {
        val status = intent.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -999)
        val msg = intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE)
        val pkg = intent.getStringExtra("pkg") ?: intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_PACKAGE_NAME) ?: "unknown"
        Log.w("SelfControl.Cmd", "=== UNINSTALL_RESULT for $pkg: status=$status msg=$msg ===")
        EventLog.log(context, "WHITELIST", "Uninstall result $pkg -> status=$status msg=$msg")
    }

    private fun handleStatusWhitelist(context: Context) {
        val state = WhitelistManager.loadState(context)
        val effectiveHours = WhitelistManager.getEffectiveQuarantineDelayHours(context)
        Log.w("SelfControl.Cmd", "=== WHITELIST STATUS ===")
        Log.w("SelfControl.Cmd", "  Enabled: ${state.enabled}")
        Log.w("SelfControl.Cmd", "  Effective quarantine delay: ${effectiveHours}h (globalDelay=${state.useGlobalDelay}, dedicated=${state.quarantineDelayHours}h)")
        if (state.pendingDelayExecuteAt > 0L) {
            val remainSec = (state.pendingDelayExecuteAt - System.currentTimeMillis()) / 1000
            Log.w("SelfControl.Cmd", "  Pending delay change: ${state.pendingDelayHours}h (global=${state.pendingDelayUseGlobal}) executes in ${remainSec}s")
        }
        if (state.pendingDisableExecuteAt > 0L) {
            val remainSec = (state.pendingDisableExecuteAt - System.currentTimeMillis()) / 1000
            Log.w("SelfControl.Cmd", "  Pending deactivation: executes in ${remainSec}s at ${java.util.Date(state.pendingDisableExecuteAt)}")
        }
        Log.w("SelfControl.Cmd", "  Allowed apps count: ${state.allowedPackages.size}")
        Log.w("SelfControl.Cmd", "  Pending requests: ${state.pendingRequests.size}")
        for (req in state.pendingRequests) {
            val remainMin = (req.availableAt - System.currentTimeMillis()) / 60000
            Log.w("SelfControl.Cmd", "    - ${req.packageName} (unlocks in ${remainMin}m at ${java.util.Date(req.availableAt)})")
        }
    }

    private fun handleCancelDisableWhitelist(context: Context) {
        val ok = WhitelistManager.cancelPendingDisable(context)
        Log.w("SelfControl.Cmd", "=== CANCEL_DISABLE_WHITELIST → ${if (ok) "CANCELED" else "NO PENDING DISABLE"} ===")
    }

    private fun handleSetWhitelistEnabled(context: Context, intent: Intent) {
        val enabled = intent.getBooleanExtra("enabled", false)
        val res = WhitelistManager.setWhitelistEnabled(context, enabled, fromAdb = true)
        Log.w("SelfControl.Cmd", "=== SET_WHITELIST_ENABLED ($enabled): $res ===")
    }

    private fun handleSetWhitelistDelay(context: Context, intent: Intent) {
        val hours = intent.getIntExtra("hours", -1)
        val global = intent.getBooleanExtra("global", false)
        if (!global && hours <= 0) {
            Log.e("SelfControl.Cmd", "SET_WHITELIST_DELAY: specify --ei hours <hours> or --ez global true")
            return
        }
        val res = WhitelistManager.setQuarantineDelay(context, if (hours > 0) hours else 24, global)
        Log.w("SelfControl.Cmd", "=== SET_WHITELIST_DELAY: $res ===")
    }

    private fun handleEnforceWhitelist(context: Context) {
        Log.w("SelfControl.Cmd", "=== ENFORCE_WHITELIST (manual) ===")
        WhitelistManager.enforce(context)
    }

    private fun handleRequestWhitelistApp(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra("pkg")
        if (pkg.isNullOrBlank()) {
            Log.e("SelfControl.Cmd", "REQUEST_WHITELIST_APP: missing --es pkg")
            return
        }
        val minDelay = WhitelistManager.getEffectiveQuarantineDelaySeconds(context)
        val requestedDelaySec = if (intent.hasExtra("delaySec")) {
            intent.getLongExtra("delaySec", 0L)
        } else if (intent.hasExtra("hours")) {
            intent.getIntExtra("hours", 24) * 3600L
        } else {
            minDelay
        }
        val canBypass = BuildConfig.ALLOW_ADB_WHITELIST_BYPASS || DelayManager.isSettingsUnlocked(context)
        val delaySec = if (canBypass) requestedDelaySec else maxOf(requestedDelaySec, minDelay)
        val ok = WhitelistManager.requestAppAddition(context, pkg, delaySec, fromAdb = true)
        val hours = delaySec / 3600L
        Log.w("SelfControl.Cmd", "=== REQUEST_WHITELIST_APP $pkg ($hours h / ${delaySec}s) → ${if (ok) "QUEUED" else "IGNORED"} ===")
    }

    private fun handleCancelWhitelistApp(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra("pkg")
        if (pkg.isNullOrBlank()) {
            Log.e("SelfControl.Cmd", "CANCEL_WHITELIST_APP: missing --es pkg")
            return
        }
        val ok = WhitelistManager.cancelPendingRequest(context, pkg)
        Log.w("SelfControl.Cmd", "=== CANCEL_WHITELIST_APP $pkg → ${if (ok) "CANCELED" else "NOT FOUND"} ===")
    }

    private fun handleRemoveWhitelistApp(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra("pkg")
        if (pkg.isNullOrBlank()) {
            Log.e("SelfControl.Cmd", "REMOVE_WHITELIST_APP: missing --es pkg")
            return
        }
        val ok = WhitelistManager.removePackageFromWhitelist(context, pkg)
        Log.w("SelfControl.Cmd", "=== REMOVE_WHITELIST_APP $pkg → ${if (ok) "REMOVED" else "NOT FOUND"} ===")
    }

    /**
     * Administrator escape hatch: remove an app limit by package name, bypassing UI permanence.
     *   adb shell am broadcast -p com.custos.studio.app \
     *     -a com.custos.studio.app.REMOVE_APP_LIMIT --es pkg "com.instagram.android"
     */
    private fun handleRemoveAppLimit(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra("pkg")
        if (pkg.isNullOrBlank()) {
            Log.e("SelfControl.Cmd", "REMOVE_APP_LIMIT: missing --es pkg")
            return
        }
        val cur = ConfigManager.loadConfig(context)
        val exists = cur.limits.any { it.packageName == pkg }
        if (!exists) {
            Log.w("SelfControl.Cmd", "=== REMOVE_APP_LIMIT '$pkg' → not found ===")
            return
        }
        val updatedLimits = cur.limits.filter { it.packageName != pkg }
        ConfigManager.saveConfig(context, cur.copy(limits = updatedLimits))
        DelayManager.cancelAppLimitUpdate(context, pkg)
        Log.w("SelfControl.Cmd", "=== REMOVE_APP_LIMIT '$pkg' → REMOVED ===")
        EventLog.log(context, "LIMIT", "App limit removed via ADB: $pkg")
    }

    /**
     * Administrator escape hatch: set or update an app limit by package name.
     *   adb shell am broadcast -p com.custos.studio.app \
     *     -a com.custos.studio.app.SET_APP_LIMIT --es pkg "com.instagram.android" --ei minutes 45
     */
    private fun handleSetAppLimit(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra("pkg")
        if (pkg.isNullOrBlank()) {
            Log.e("SelfControl.Cmd", "SET_APP_LIMIT: missing --es pkg")
            return
        }
        val minutes = intent.getIntExtra("minutes", -1)
        if (minutes < 0) {
            Log.e("SelfControl.Cmd", "SET_APP_LIMIT: missing or invalid --ei minutes <X>")
            return
        }
        val cur = ConfigManager.loadConfig(context)
        val existing = cur.limits.find { it.packageName == pkg }

        val sessionMin = if (intent.hasExtra("sessionMinutes")) intent.getIntExtra("sessionMinutes", 0) else null
        val cooldownMin = if (intent.hasExtra("cooldownMinutes")) intent.getIntExtra("cooldownMinutes", 60) else null
        val session = if (sessionMin != null && sessionMin > 0) {
            ConfigManager.SessionConfig(
                sessionDurationSec = sessionMin * 60,
                cooldownSec = (cooldownMin ?: 60) * 60,
                maxSessionsPerDay = intent.getIntExtra("maxSessions", existing?.session?.maxSessionsPerDay ?: 5)
            )
        } else if (intent.getBooleanExtra("removeSession", false)) {
            null
        } else {
            existing?.session
        }

        val newLimit = ConfigManager.AppLimit(
            packageName = pkg,
            maxMinutesPerDay = minutes,
            maxSecondsPerDay = minutes * 60,
            allowedDays = existing?.allowedDays ?: listOf(0, 1, 2, 3, 4, 5, 6),
            allowedHoursStart = existing?.allowedHoursStart ?: 0,
            allowedHoursEnd = existing?.allowedHoursEnd ?: 24 * 60,
            allDay = existing?.allDay ?: true,
            session = session,
            protectionDelaySec = existing?.protectionDelaySec,
            channelBlocks = existing?.channelBlocks ?: emptyList()
        )
        val updatedLimits = cur.limits.filter { it.packageName != pkg }.toMutableList()
        updatedLimits.add(newLimit)
        ConfigManager.saveConfig(context, cur.copy(limits = updatedLimits))
        DelayManager.cancelAppLimitUpdate(context, pkg)
        Log.w("SelfControl.Cmd", "=== SET_APP_LIMIT '$pkg' -> $minutes min/day ===")
        EventLog.log(context, "LIMIT", "App limit set via ADB: $pkg -> $minutes min/day")
    }

    /**
     * Administrator escape hatch: remove a curfew rule by index, package, signature, or all.
     *   adb shell am broadcast -p com.custos.studio.app \
     *     -a com.custos.studio.app.REMOVE_CURFEW --ei index 0
     */
    private fun handleRemoveCurfew(context: Context, intent: Intent) {
        val cur = ConfigManager.loadConfig(context)
        if (cur.periodBlocks.isEmpty()) {
            Log.w("SelfControl.Cmd", "=== REMOVE_CURFEW: no curfew rules active ===")
            return
        }
        val updatedRules: List<ConfigManager.PeriodBlockRule>
        if (intent.getBooleanExtra("all", false)) {
            updatedRules = emptyList()
            Log.w("SelfControl.Cmd", "=== REMOVE_CURFEW: all rules cleared ===")
        } else if (intent.hasExtra("index")) {
            val idx = intent.getIntExtra("index", -1)
            if (idx !in cur.periodBlocks.indices) {
                Log.e("SelfControl.Cmd", "REMOVE_CURFEW: invalid index $idx (total=${cur.periodBlocks.size})")
                return
            }
            val rule = cur.periodBlocks[idx]
            updatedRules = cur.periodBlocks.filterIndexed { i, _ -> i != idx }
            Log.w("SelfControl.Cmd", "=== REMOVE_CURFEW: rule at index $idx removed (${rule.packages}) ===")
        } else if (intent.hasExtra("pkg")) {
            val pkg = intent.getStringExtra("pkg") ?: ""
            updatedRules = cur.periodBlocks.filterNot { it.packages.contains(pkg) }
            Log.w("SelfControl.Cmd", "=== REMOVE_CURFEW: rules containing pkg '$pkg' removed ===")
        } else if (intent.hasExtra("signature")) {
            val sig = intent.getStringExtra("signature") ?: ""
            updatedRules = cur.periodBlocks.filterNot { it.scheduleSignature() == sig }
            Log.w("SelfControl.Cmd", "=== REMOVE_CURFEW: rule with signature '$sig' removed ===")
        } else {
            Log.e("SelfControl.Cmd", "REMOVE_CURFEW: specify --ei index <X>, --es pkg <pkg>, --es signature <sig>, or --ez all true")
            return
        }
        ConfigManager.saveConfig(context, cur.copy(periodBlocks = updatedRules))
        EventLog.log(context, "CURFEW", "Curfew rule removed via ADB")
    }

    /**
     * Administrator escape hatch: set or add a curfew rule via ADB.
     *   adb shell am broadcast -p com.custos.studio.app \
     *     -a com.custos.studio.app.SET_CURFEW --es pkgs "com.instagram.android" --ei startHour 22 --ei endHour 7
     */
    private fun handleSetCurfew(context: Context, intent: Intent) {
        val pkgsStr = intent.getStringExtra("pkgs") ?: intent.getStringExtra("pkg")
        if (pkgsStr.isNullOrBlank()) {
            Log.e("SelfControl.Cmd", "SET_CURFEW: missing --es pkgs <comma-separated pkgs>")
            return
        }
        val pkgs = pkgsStr.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val startMin = if (intent.hasExtra("startHour")) {
            intent.getIntExtra("startHour", 22) * 60 + intent.getIntExtra("startMin", 0)
        } else {
            intent.getIntExtra("start", 22 * 60)
        }
        val endMin = if (intent.hasExtra("endHour")) {
            intent.getIntExtra("endHour", 7) * 60 + intent.getIntExtra("endMin", 0)
        } else {
            intent.getIntExtra("end", 7 * 60)
        }
        val days = intent.getStringExtra("days")?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: (0..6).toList()
        val mute = intent.getBooleanExtra("mute", false)

        val newRule = ConfigManager.PeriodBlockRule(
            packages = pkgs,
            blockedStartMinutes = startMin,
            blockedEndMinutes = endMin,
            allowedDays = days,
            muteNotifications = mute
        )
        val cur = ConfigManager.loadConfig(context)
        val updated = cur.periodBlocks + newRule
        ConfigManager.saveConfig(context, cur.copy(periodBlocks = updated))
        Log.w("SelfControl.Cmd", "=== SET_CURFEW: added curfew for $pkgs ($startMin -> $endMin) ===")
        EventLog.log(context, "CURFEW", "Curfew rule added via ADB: $pkgs")
    }

    private fun handleSetPrivateDns(context: Context, intent: Intent) {
        val host = intent.getStringExtra("host") ?: DeviceOwnerHelper.DEFAULT_PRIVATE_DNS
        val pendingResult = goAsync()
        Thread {
            try {
                val ok = DeviceOwnerHelper.setPrivateDns(context, host)
                Log.w("SelfControl.Cmd", "=== SET_PRIVATE_DNS host=$host -> success=$ok ===")
                EventLog.log(context, "DNS", "SET_PRIVATE_DNS host=$host ok=$ok")
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    private fun handleGetPrivateDns(context: Context) {
        val host = DeviceOwnerHelper.getPrivateDnsHost(context)
        Log.w("SelfControl.Cmd", "=== GET_PRIVATE_DNS host=$host ===")
        EventLog.log(context, "DNS", "GET_PRIVATE_DNS host=$host")
    }
}
