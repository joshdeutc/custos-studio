package com.jo.selfcontrol.ultimate

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Strict Whitelist (Zero-Trust) Engine for Device Owner / Admin flavors.
 *
 * Every 3rd-party application on the device MUST belong to the approved whitelist.
 * If an unauthorized application is present or installed (via Play Store, adb, sideload, etc.):
 *   1. Immediately hidden (`setApplicationHidden(true)`) — vanishes from the launcher
 *   2. Immediately suspended (`setPackagesSuspended(true)`) — frozen at the OS level
 *   3. Added to A11Y kill-switch (`AppWatcherService.blockedApps`) — instant HOME bounce
 *
 * Adding a new application to the whitelist requires an irrevocable quarantine delay (e.g. 24h / 48h).
 * Once the delay finishes, the application is automatically released (unhidden and unsuspended).
 * Removing an app from the whitelist locks it down immediately.
 */
object WhitelistManager {

    private const val TAG = "SelfControl.Whitelist"
    private const val STATE_FILE = "whitelist_state.json"
    private const val HIDDEN_STATE_FILE = "whitelist_hidden.json"
    const val DEFAULT_DELAY_HOURS = 24

    /**
     * Set to true if unauthorized apps should also be uninstalled silently.
     * Kept false for now to preserve application data while completely blocking access.
     */
    var SILENT_UNINSTALL_ENABLED = false

    private val HARD_GUARDS = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.google.android.gms",
        "com.android.permissioncontroller",
        "com.android.vending",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.providers.telephony",
        "com.google.android.dialer",
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.google.android.inputmethod.latin",
        "com.google.android.GoogleCamera",
        "com.google.android.apps.photos",
        "com.google.android.calendar",
        "com.google.android.contacts",
        "com.google.android.gm",
        "com.google.android.deskclock",
        "com.google.android.calculator",
        "com.tailscale.ipn"
    )

    /**
     * Pre-populated with the user's initial legitimate 3rd-party apps across tested devices.
     * Note: com.paris.velib is deliberately excluded for testing.
     */
    val INITIAL_ALLOWED_PACKAGES = setOf(
        "com.jo.lycee",
        "com.waze",
        "fr.gouv.franceidentite",
        "com.shazam.android",
        "com.app.tgtg",
        "com.azure.authenticator",
        "com.memrise.android.memrisecompanion",
        "ch.protonmail.android",
        "com.google.android.apps.docs.editors.docs",
        "com.enki.Enki750g",
        "com.tribab.tricount.android",
        "com.jo.notubeplayer",
        "air.com.unit9.bkFrApp",
        "com.jo.selfcontrol.ultimate",
        "com.guardian",
        "com.vsct.vsc.mobile.horaireetresa.android",
        "cc.dreamspark.intervaltimer",
        "com.lexilize.fc",
        "com.jo.discordpersonal",
        "com.microsoft.skydrive",
        "com.sportigoaccess",
        "com.ttxapps.autosync",
        "fr.epiconcept.pdfnoteskiosk",
        "com.jo.community",
        "com.google.android.apps.translate",
        "fr.iledefrance.labaz",
        "com.passbolt.mobile.android",
        "com.eurotalk.uTalk",
        "fr.bouyguestelecom.ecm.android",
        "com.voxsquare.voxpay.android",
        "coop.up.beneficiaire",
        "co.feeld",
        "tv.arte.plus7",
        "com.whatsapp",
        "com.intsig.camscanner",
        "fr.doctolib.www",
        "com.google.android.contactkeys",
        "com.bambuna.podcastaddict",
        "in.krosbits.musicolet",
        "mobi.societegenerale.mobile.lappli",
        "fr.icdc.sl6.app",
        "com.boursorama.android.clients",
        "com.shotguntheapp.android",
        "com.completude.professeur",
        "com.chyrpe.chyrpe",
        "com.fabernovel.ratp",
        "com.google.android.keep",
        "com.english.progress.learn",
        "com.google.android.safetycore",
        "com.ttxapps.drivesync",
        "com.google.android.apps.authenticator2",
        "com.chess",
        // Additional apps from user devices (Redmi, etc.)
        "com.discord",
        "com.snapchat.android",
        "deezer.android.app",
        "fr.leboncoin",
        "fr.vinted",
        "com.facebook.katana",
        "com.duolingo",
        "com.amazon.mShop.android.shopping",
        "com.booking",
        "com.linkedin.android",
        "com.audible.application",
        "com.google.android.apps.youtube.music",
        "com.google.android.apps.tachyon",
        "com.google.android.apps.docs",
        "com.google.android.apps.magazines",
        "com.google.android.apps.podcasts",
        "com.google.android.videos",
        "com.agoda.mobile.consumer",
        "cn.wps.xiaomi.abroad.lite",
        "com.xiaomi.midrop",
        "com.xiaomi.scanner",
        "com.xiaomi.smarthome",
        "com.miui.calculator",
        "com.miui.weather2",
        "com.miui.notes",
        "com.miui.screenrecorder",
        "com.miui.mediaeditor",
        "com.miui.compass",
        "com.miui.android.fashiongallery",
        "com.duokan.phone.remotecontroller",
        "com.amazon.appmanager",
        "com.amazon.avod.thirdpartyclient",
        "com.google.ar.core",
        "com.android.soundrecorder",
        "com.opera.preinstall",
        "com.mi.global.shop",
        "com.mi.global.bbs",
        "com.tailscale.ipn"
    )

    /**
     * Cleans an input which may either be a plain package name (e.g. "com.spotify.music")
     * or a full Play Store URL (e.g. "https://play.google.com/store/apps/details?id=com.spotify.music&hl=fr").
     */
    fun sanitizePackageName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.contains("id=")) {
            val regex = Regex("[?&]id=([a-zA-Z0-9._]+)")
            val match = regex.find(trimmed)
            if (match != null) {
                return match.groupValues[1]
            }
        }
        return trimmed.substringBefore("&").substringBefore("?").trim()
    }

    /**
     * Collects all currently installed non-system packages on the device so that an initial
     * installation on a new phone does not lock out existing legitimate applications.
     */
    fun getInitialAllowedPackages(ctx: Context): Set<String> {
        val result = if (BuildConfig.WHITELIST_ADB_ONLY) {
            mutableSetOf<String>()
        } else {
            INITIAL_ALLOWED_PACKAGES.filterNot { isGuarded(ctx, it) }.toMutableSet()
        }
        try {
            val pm = ctx.packageManager
            val installed = pm.getInstalledPackages(0)
            for (info in installed) {
                if (info.packageName == ctx.packageName) continue
                if (isGuarded(ctx, info)) continue
                result.add(info.packageName)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error discovering initial installed packages: ${e.message}")
        }
        return result.filterNot { isGuarded(ctx, it) }.toSet()
    }

    private const val PRE_APPROVED_GRACE_MS = 24L * 3600_000L

    data class PendingRequest(
        val packageName: String,
        val requestedAt: Long,
        val availableAt: Long
    )

    data class WhitelistState(
        val enabled: Boolean = false,
        val allowedPackages: Set<String> = INITIAL_ALLOWED_PACKAGES,
        val pendingRequests: List<PendingRequest> = emptyList(),
        val quarantineDelayHours: Int = DEFAULT_DELAY_HOURS,
        val useGlobalDelay: Boolean = false,
        val pendingDelayHours: Int? = null,
        val pendingDelayUseGlobal: Boolean = false,
        val pendingDelayExecuteAt: Long = 0L,
        val pendingDisableExecuteAt: Long = 0L,
        val preApprovedUntil: Map<String, Long> = emptyMap()
    )

    @Volatile private var cachedState: WhitelistState? = null
    @Volatile private var lastStateModified: Long = 0L

    @Synchronized
    fun loadState(ctx: Context): WhitelistState {
        return checkAndPromotePendingRequests(ctx)
    }

    @Synchronized
    fun loadStateInternal(ctx: Context): WhitelistState {
        val file = File(ctx.filesDir, STATE_FILE)
        if (!file.exists()) {
            val initialAllowed = getInitialAllowedPackages(ctx)
            val defaultState = WhitelistState(enabled = false, allowedPackages = initialAllowed)
            saveState(ctx, defaultState)
            return defaultState
        }
        val lastMod = file.lastModified()
        val mem = cachedState
        if (mem != null && lastMod == lastStateModified && lastMod > 0L) {
            return mem
        }
        return try {
            val json = JSONObject(file.readText())
            val enabled = json.optBoolean("enabled", false)
            val allowedArr = json.optJSONArray("allowed_packages") ?: JSONArray()
            val rawAllowed = (0 until allowedArr.length()).map { allowedArr.getString(it) }.toSet()
            // Clean up any guarded/system packages if present
            val hasGuarded = rawAllowed.any { isGuarded(ctx, it) }
            val allowed = if (hasGuarded) rawAllowed.filterNot { isGuarded(ctx, it) }.toSet() else rawAllowed

            val pendingArr = json.optJSONArray("pending_requests") ?: JSONArray()
            val pending = (0 until pendingArr.length()).mapNotNull { i ->
                val obj = pendingArr.optJSONObject(i) ?: return@mapNotNull null
                val pkg = obj.optString("package")
                val reqAt = obj.optLong("requested_at")
                val availAt = obj.optLong("available_at")
                if (pkg.isNotBlank()) PendingRequest(pkg, reqAt, availAt) else null
            }

            val quarantineHours = json.optInt("quarantine_delay_hours", DEFAULT_DELAY_HOURS)
            val useGlobal = json.optBoolean("use_global_delay", false)
            val pendingDelayHours = if (json.has("pending_delay_hours") && !json.isNull("pending_delay_hours")) json.getInt("pending_delay_hours") else null
            val pendingDelayUseGlobal = json.optBoolean("pending_delay_use_global", false)
            val pendingDelayExecuteAt = json.optLong("pending_delay_execute_at", 0L)
            val pendingDisableExecuteAt = json.optLong("pending_disable_execute_at", 0L)
            val preApproved = mutableMapOf<String, Long>()
            val preObj = json.optJSONObject("pre_approved_until")
            if (preObj != null) {
                val keys = preObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = preObj.optLong(k, 0L)
                    if (v > 0L) preApproved[k] = v
                }
            }

            val state = WhitelistState(
                enabled = enabled,
                allowedPackages = allowed,
                pendingRequests = pending,
                quarantineDelayHours = quarantineHours,
                useGlobalDelay = useGlobal,
                pendingDelayHours = pendingDelayHours,
                pendingDelayUseGlobal = pendingDelayUseGlobal,
                pendingDelayExecuteAt = pendingDelayExecuteAt,
                pendingDisableExecuteAt = pendingDisableExecuteAt,
                preApprovedUntil = preApproved
            )
            cachedState = state
            lastStateModified = lastMod

            if (hasGuarded) {
                Log.i(TAG, "Pruned ${rawAllowed.size - allowed.size} system packages from whitelist state (remaining: ${allowed.size})")
                saveState(ctx, state)
            }
            state
        } catch (e: Exception) {
            Log.e(TAG, "Error reading $STATE_FILE: ${e.message}", e)
            WhitelistState()
        }
    }

    /**
     * Checks if any pending requests or quarantine delay changes have expired.
     * Automatically promotes ready applications to the whitelist, releases them
     * from OS hide/suspend, and notifies the user.
     */
    @Synchronized
    fun checkAndPromotePendingRequests(ctx: Context): WhitelistState {
        var state = loadStateInternal(ctx)
        if (!state.enabled) return state

        val now = System.currentTimeMillis()
        var modified = false

        // -1. Check pending whitelist deactivation
        if (state.pendingDisableExecuteAt in 1..now) {
            state = state.copy(
                enabled = false,
                pendingDisableExecuteAt = 0L
            )
            saveState(ctx, state)
            val hidden = loadHiddenState(ctx)
            for (pkg in hidden) {
                release(ctx, pkg)
            }
            saveHiddenState(ctx, emptySet())
            Log.w(TAG, "Pending whitelist disable executed -> Whitelist DISABLED")
            EventLog.log(ctx, "WHITELIST", "Pending deactivation executed -> Whitelist DISABLED")
            notifyWhitelistDisabled(ctx)
            return state
        }

        // 0. Check pending delay change
        if (state.pendingDelayExecuteAt in 1..now && state.pendingDelayHours != null) {
            val newHours = state.pendingDelayHours!!
            val useGlobal = state.pendingDelayUseGlobal
            state = state.copy(
                quarantineDelayHours = newHours,
                useGlobalDelay = useGlobal,
                pendingDelayHours = null,
                pendingDelayUseGlobal = false,
                pendingDelayExecuteAt = 0L
            )
            modified = true
            Log.w(TAG, "Applied pending whitelist delay change -> ${newHours}h (global=$useGlobal)")
            EventLog.log(ctx, "WHITELIST", "Applied pending delay change: ${newHours}h (global=$useGlobal)")
        }

        // 1. Check pending requests that reached their unlock time
        val ready = state.pendingRequests.filter { it.availableAt <= now }
        if (ready.isNotEmpty()) {
            val newlyAllowed = ready.map { it.packageName }.toSet()
            val updatedPending = state.pendingRequests.filter { it.availableAt > now }
            val updatedAllowed = state.allowedPackages + newlyAllowed
            val updatedPreApproved = state.preApprovedUntil.toMutableMap()
            for (pkg in newlyAllowed) {
                val installedNow = try {
                    ctx.packageManager.getPackageInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                    true
                } catch (_: Exception) {
                    false
                }
                if (!installedNow) {
                    updatedPreApproved[pkg] = now + PRE_APPROVED_GRACE_MS
                } else {
                    updatedPreApproved.remove(pkg)
                }
            }
            state = state.copy(
                allowedPackages = updatedAllowed,
                pendingRequests = updatedPending,
                preApprovedUntil = updatedPreApproved
            )
            modified = true
            Log.w(TAG, "Pending whitelist delay completed for: $newlyAllowed -> Added to whitelist")
            EventLog.log(ctx, "WHITELIST", "Quarantine delay expired: added $newlyAllowed to whitelist")

            // Release the packages immediately: unhide + unsuspend + remove from blockedApps
            val hidden = loadHiddenState(ctx).toMutableSet()
            for (pkg in newlyAllowed) {
                release(ctx, pkg)
                hidden.remove(pkg)
                notifyAppUnlocked(ctx, pkg)
            }
            saveHiddenState(ctx, hidden)
        }

        if (modified) {
            saveState(ctx, state)
        }

        scheduleNextUnlockAlarm(ctx)
        return state
    }

    fun scheduleNextUnlockAlarm(ctx: Context) {
        val state = loadStateInternal(ctx)
        val now = System.currentTimeMillis()
        val nextPending = state.pendingRequests.map { it.availableAt }.filter { it > now }.minOrNull()
        val nextDelay = if (state.pendingDelayExecuteAt > now) state.pendingDelayExecuteAt else null
        val nextDisable = if (state.pendingDisableExecuteAt > now) state.pendingDisableExecuteAt else null

        val candidateTimes = listOfNotNull(nextPending, nextDelay, nextDisable)
        if (candidateTimes.isEmpty()) return
        val targetTime = candidateTimes.min()

        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(ctx, CommandReceiver::class.java).apply {
                action = "com.jo.selfcontrol.ultimate.CHECK_WHITELIST_EXPIRATION"
            }
            val pi = PendingIntent.getBroadcast(
                ctx,
                8888,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, targetTime, pi)
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, targetTime, pi)
            }
            Log.i(TAG, "Scheduled whitelist unlock alarm for ${java.util.Date(targetTime)}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule unlock alarm: ${e.message}")
        }
    }

    fun notifyAppUnlocked(ctx: Context, pkg: String) {
        try {
            ensureNotificationChannel(ctx)
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val appLabel = try {
                val ai = ctx.packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                ctx.packageManager.getApplicationLabel(ai).toString()
            } catch (e: Exception) {
                pkg.substringAfterLast('.')
            }

            val launchIntent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: Intent(ctx, MainActivity::class.java)
            val pi = PendingIntent.getActivity(
                ctx,
                pkg.hashCode() + 2,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notif = NotificationCompat.Builder(ctx, NOTIF_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("🎉 Application autorisée : $appLabel")
                .setContentText("Le délai de quarantaine est terminé. L'application est utilisable.")
                .setStyle(NotificationCompat.BigTextStyle().bigText(
                    "L'application \"$appLabel\" a terminé sa période de quarantaine.\n" +
                    "Elle a été intégrée à la Whitelist et est maintenant débloquée et visible !"
                ))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()

            nm.notify(300000 + pkg.hashCode(), notif)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post unlocked notification for $pkg: ${e.message}")
        }
    }

    private fun notifyWhitelistDisabled(ctx: Context) {
        try {
            ensureNotificationChannel(ctx)
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val launchIntent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                ctx,
                99991,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notif = NotificationCompat.Builder(ctx, NOTIF_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("🛡️ Whitelist désactivée")
                .setContentText("Le délai est terminé. Le mode permissif est maintenant actif.")
                .setStyle(NotificationCompat.BigTextStyle().bigText(
                    "Le délai d'attente est écoulé.\n" +
                    "La Whitelist a été désactivée. Toutes les applications sont à nouveau accessibles."
                ))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()

            nm.notify(300099, notif)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post whitelist disabled notification: ${e.message}")
        }
    }

    @Synchronized
    fun saveState(ctx: Context, state: WhitelistState) {
        val file = File(ctx.filesDir, STATE_FILE)
        try {
            val json = JSONObject().apply {
                put("enabled", state.enabled)
                put("allowed_packages", JSONArray(state.allowedPackages.sorted()))
                val pendingArr = JSONArray()
                state.pendingRequests.forEach { req ->
                    pendingArr.put(JSONObject().apply {
                        put("package", req.packageName)
                        put("requested_at", req.requestedAt)
                        put("available_at", req.availableAt)
                    })
                }
                put("pending_requests", pendingArr)
                put("quarantine_delay_hours", state.quarantineDelayHours)
                put("use_global_delay", state.useGlobalDelay)
                if (state.pendingDelayHours != null) {
                    put("pending_delay_hours", state.pendingDelayHours)
                } else {
                    put("pending_delay_hours", JSONObject.NULL)
                }
                put("pending_delay_use_global", state.pendingDelayUseGlobal)
                put("pending_delay_execute_at", state.pendingDelayExecuteAt)
                put("pending_disable_execute_at", state.pendingDisableExecuteAt)
                put("pre_approved_until", JSONObject().apply {
                    for ((k, v) in state.preApprovedUntil) {
                        put(k, v)
                    }
                })
            }
            file.writeText(json.toString(2))
            cachedState = state
            lastStateModified = file.lastModified()
        } catch (e: Exception) {
            Log.e(TAG, "Error saving $STATE_FILE: ${e.message}", e)
        }
    }

    @Synchronized
    fun loadHiddenState(ctx: Context): Set<String> {
        val file = File(ctx.filesDir, HIDDEN_STATE_FILE)
        if (!file.exists()) return emptySet()
        return try {
            val arr = JSONObject(file.readText()).optJSONArray("hidden") ?: return emptySet()
            (0 until arr.length()).map { arr.getString(it) }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    @Synchronized
    fun saveHiddenState(ctx: Context, packages: Set<String>) {
        val file = File(ctx.filesDir, HIDDEN_STATE_FILE)
        try {
            val json = JSONObject().apply {
                put("hidden", JSONArray(packages.sorted()))
            }
            file.writeText(json.toString(2))
        } catch (e: Exception) {
            Log.e(TAG, "Error saving $HIDDEN_STATE_FILE: ${e.message}")
        }
    }

    /**
     * Returns the effective quarantine delay in seconds.
     * If [useGlobalDelay] is enabled, queries DelayManager's active protection delay.
     */
    fun getEffectiveQuarantineDelaySeconds(ctx: Context): Long {
        val state = loadState(ctx)
        return if (state.useGlobalDelay) {
            DelayManager.getCurrentEffectiveDelaySeconds(ctx).toLong().coerceAtLeast(60L)
        } else {
            (state.quarantineDelayHours * 3600L).coerceAtLeast(60L)
        }
    }

    /**
     * Returns the effective quarantine delay formatted as an integer number of hours.
     */
    fun getEffectiveQuarantineDelayHours(ctx: Context): Int {
        val sec = getEffectiveQuarantineDelaySeconds(ctx)
        return (sec / 3600L).toInt().coerceAtLeast(1)
    }

    /**
     * Sets the quarantine delay.
     * Hardening rules:
     * - If increasing the delay (or if settings are unlocked via DelayManager): immediate.
     * - If reducing the delay: deferred by the current delay duration to prevent impulse relaxation.
     */
    fun setQuarantineDelay(ctx: Context, newHours: Int, useGlobal: Boolean = false): String {
        val state = loadState(ctx)
        val currentSec = getEffectiveQuarantineDelaySeconds(ctx)
        val newSec = if (useGlobal) {
            DelayManager.getCurrentEffectiveDelaySeconds(ctx).toLong().coerceAtLeast(60L)
        } else {
            (newHours * 3600L).coerceAtLeast(60L)
        }

        val now = System.currentTimeMillis()
        val desc = if (useGlobal) "aligné sur le délai général" else "$newHours heure(s)"

        if (newSec >= currentSec || DelayManager.isSettingsUnlocked(ctx)) {
            val updated = state.copy(
                quarantineDelayHours = if (newHours > 0) newHours else state.quarantineDelayHours,
                useGlobalDelay = useGlobal,
                pendingDelayHours = null,
                pendingDelayUseGlobal = false,
                pendingDelayExecuteAt = 0L
            )
            saveState(ctx, updated)
            Log.w(TAG, "Quarantine delay set immediately to $desc")
            EventLog.log(ctx, "WHITELIST", "Quarantine delay set immediately to $desc")
            return "Délai de quarantaine mis à jour : $desc"
        } else {
            val executeAt = now + currentSec * 1000L
            val updated = state.copy(
                pendingDelayHours = newHours,
                pendingDelayUseGlobal = useGlobal,
                pendingDelayExecuteAt = executeAt
            )
            saveState(ctx, updated)
            val waitDesc = if (currentSec >= 3600) "${currentSec / 3600}h" else "${currentSec / 60}m"
            Log.w(TAG, "Quarantine delay reduction to $desc scheduled for ${java.util.Date(executeAt)}")
            EventLog.log(ctx, "WHITELIST", "Quarantine delay reduction to $desc scheduled in $waitDesc")
            return "Réduction vers $desc programmée dans $waitDesc (anti-impulsion)"
        }
    }

    /**
     * Cancels any pending reduction of the quarantine delay. Hardening action, applies immediately.
     */
    fun cancelPendingDelayChange(ctx: Context): Boolean {
        val state = loadState(ctx)
        if (state.pendingDelayExecuteAt > 0L) {
            saveState(ctx, state.copy(
                pendingDelayHours = null,
                pendingDelayUseGlobal = false,
                pendingDelayExecuteAt = 0L
            ))
            Log.w(TAG, "Canceled pending whitelist delay change")
            EventLog.log(ctx, "WHITELIST", "Canceled pending whitelist delay change")
            return true
        }
        return false
    }

    /**
     * Enables or disables the whitelist.
     * When enabled, enforcement runs across installed packages and any pending deactivation is cleared.
     * When disabled, if fromAdb, settings unlocked, or delay <= 0, packages are immediately released.
     * Otherwise, schedules pending deactivation behind effective quarantine delay.
     */
    fun setWhitelistEnabled(ctx: Context, enabled: Boolean, fromAdb: Boolean = false): Boolean {
        if (BuildConfig.WHITELIST_ADB_ONLY && !fromAdb) {
            Log.w(TAG, "Refused UI whitelist toggle: flavor requires ADB")
            return false
        }
        synchronized(this) {
            val state = loadState(ctx)
            if (enabled) {
                if (state.enabled && state.pendingDisableExecuteAt == 0L) return true
                saveState(ctx, state.copy(enabled = true, pendingDisableExecuteAt = 0L))
                enforce(ctx)
                Log.w(TAG, "Whitelist ENABLED")
                EventLog.log(ctx, "WHITELIST", "Whitelist ENABLED")
                return true
            } else {
                if (!state.enabled) return true
                val delaySec = getEffectiveQuarantineDelaySeconds(ctx)
                val canBypass = (fromAdb && BuildConfig.ALLOW_ADB_WHITELIST_BYPASS) || DelayManager.isSettingsUnlocked(ctx) || delaySec <= 0L
                if (canBypass) {
                    saveState(ctx, state.copy(enabled = false, pendingDisableExecuteAt = 0L))
                    val hidden = loadHiddenState(ctx)
                    for (pkg in hidden) {
                        release(ctx, pkg)
                    }
                    saveHiddenState(ctx, emptySet())
                    Log.w(TAG, "Whitelist DISABLED immediately")
                    EventLog.log(ctx, "WHITELIST", "Whitelist DISABLED immediately (fromAdb=$fromAdb)")
                    return true
                } else {
                    requestDisableWhitelist(ctx, fromAdb = fromAdb)
                    return false
                }
            }
        }
    }

    /**
     * Requests deactivation of the whitelist.
     * - Immediate if (fromAdb and ALLOW_ADB_WHITELIST_BYPASS), settings unlocked, or delay <= 0.
     * - Otherwise deferred by the effective quarantine delay.
     */
    fun requestDisableWhitelist(ctx: Context, fromAdb: Boolean = false): Pair<Boolean, String> {
        if (BuildConfig.WHITELIST_ADB_ONLY && !fromAdb) {
            return false to "Action refusée : cette version requiert ADB."
        }
        val state = loadState(ctx)
        if (!state.enabled) {
            return true to "La Whitelist est déjà désactivée."
        }
        val delaySec = getEffectiveQuarantineDelaySeconds(ctx)
        val now = System.currentTimeMillis()
        val canBypass = (fromAdb && BuildConfig.ALLOW_ADB_WHITELIST_BYPASS) || DelayManager.isSettingsUnlocked(ctx) || delaySec <= 0L

        if (canBypass) {
            setWhitelistEnabled(ctx, false, fromAdb = fromAdb)
            return true to "Whitelist désactivée immédiatement."
        }

        val executeAt = now + delaySec * 1000L
        saveState(ctx, state.copy(pendingDisableExecuteAt = executeAt))
        scheduleNextUnlockAlarm(ctx)

        val durationDesc = DelayManager.formatDuration(delaySec)
        Log.w(TAG, "Whitelist deactivation scheduled for ${java.util.Date(executeAt)} (in $durationDesc)")
        EventLog.log(ctx, "WHITELIST", "Whitelist deactivation scheduled in $durationDesc")
        return false to "Désactivation programmée dans $durationDesc (anti-impulsion)"
    }

    /**
     * Cancels any pending deactivation of the whitelist.
     * Hardening action, applies immediately.
     */
    fun cancelPendingDisable(ctx: Context): Boolean {
        val state = loadState(ctx)
        if (state.pendingDisableExecuteAt > 0L) {
            saveState(ctx, state.copy(pendingDisableExecuteAt = 0L))
            scheduleNextUnlockAlarm(ctx)
            Log.w(TAG, "Canceled pending whitelist deactivation")
            EventLog.log(ctx, "WHITELIST", "Canceled pending whitelist deactivation")
            return true
        }
        return false
    }

    fun isWhitelisted(ctx: Context, pkg: String): Boolean {
        val cleanPkg = sanitizePackageName(pkg)
        if (cleanPkg in HARD_GUARDS) return true
        if (cleanPkg == ctx.packageName) return true
        if (isGuarded(ctx, cleanPkg)) return true
        val state = loadState(ctx)
        return cleanPkg in state.allowedPackages
    }

    private val guardedCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    @Volatile private var cachedLauncherPackages: Set<String> = emptySet()
    @Volatile private var lastLauncherCheck: Long = 0L
    @Volatile private var cachedImePackages: Set<String> = emptySet()
    @Volatile private var lastImeCheck: Long = 0L

    fun isGuarded(ctx: Context, pkgInfo: PackageInfo): Boolean {
        val pkg = pkgInfo.packageName
        guardedCache[pkg]?.let { return it }
        if (pkg in HARD_GUARDS || pkg == ctx.packageName) {
            guardedCache[pkg] = true
            return true
        }
        val appInfo = pkgInfo.applicationInfo
        val isSys = if (appInfo != null) {
            ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) || ((appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
        } else false
        if (isSys) {
            guardedCache[pkg] = true
            return true
        }
        if (pkg in launcherPackages(ctx) || pkg in inputMethodPackages(ctx)) {
            guardedCache[pkg] = true
            return true
        }
        guardedCache[pkg] = false
        return false
    }

    fun isGuarded(ctx: Context, pkg: String): Boolean {
        guardedCache[pkg]?.let { return it }
        if (pkg in HARD_GUARDS || pkg == ctx.packageName) {
            guardedCache[pkg] = true
            return true
        }
        val pm = ctx.packageManager
        val isSys = try {
            val appInfo = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) || ((appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
        } catch (e: Exception) {
            false
        }
        if (isSys) {
            guardedCache[pkg] = true
            return true
        }
        if (pkg in launcherPackages(ctx) || pkg in inputMethodPackages(ctx)) {
            guardedCache[pkg] = true
            return true
        }
        guardedCache[pkg] = false
        return false
    }

    private fun launcherPackages(ctx: Context): Set<String> {
        val now = System.currentTimeMillis()
        if (cachedLauncherPackages.isNotEmpty() && (now - lastLauncherCheck < 60_000L)) {
            return cachedLauncherPackages
        }
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val set = ctx.packageManager.queryIntentActivities(intent, 0)
                .map { it.activityInfo.packageName }
                .toSet()
            cachedLauncherPackages = set
            lastLauncherCheck = now
            set
        } catch (e: Exception) {
            cachedLauncherPackages
        }
    }

    private fun inputMethodPackages(ctx: Context): Set<String> {
        val now = System.currentTimeMillis()
        if (cachedImePackages.isNotEmpty() && (now - lastImeCheck < 60_000L)) {
            return cachedImePackages
        }
        return try {
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            val set = imm?.enabledInputMethodList?.map { it.packageName }?.toSet() ?: emptySet()
            cachedImePackages = set
            lastImeCheck = now
            set
        } catch (e: Exception) {
            cachedImePackages
        }
    }

    /**
     * Enforces the whitelist across all installed packages.
     * Promotes expired pending requests, unhides newly allowed apps, and locks unauthorized apps.
     */
    fun enforce(ctx: Context) {
        var state = checkAndPromotePendingRequests(ctx)
        if (!state.enabled) return

        // 1. Un-hide / release any packages that are now allowed OR are system/guarded apps
        val hidden = loadHiddenState(ctx).toMutableSet()
        val toRelease = hidden.filter { pkg ->
            pkg in state.allowedPackages || isGuarded(ctx, pkg)
        }.toSet()
        for (pkg in toRelease) {
            release(ctx, pkg)
            hidden.remove(pkg)
            Log.i(TAG, "Released guarded/allowed app: $pkg")
        }

        // 2. Scan installed packages
        val pm = ctx.packageManager
        val installed = try {
            pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get installed packages: ${e.message}")
            return
        }

        val installedSet = installed.map { it.packageName }.toSet()
        val nowMs = System.currentTimeMillis()
        val cleanedPreApproved = state.preApprovedUntil.filter { (pkg, until) ->
            pkg !in installedSet && until > nowMs
        }

        // 2b. Reconcile ghost packages: prune any 3rd-party allowed package that is no longer installed
        // on the device, except freshly pre-approved packages still within their 24h install grace window.
        val ghostAllowed = state.allowedPackages.filter {
            it !in installedSet &&
                !isGuarded(ctx, it) &&
                it != ctx.packageName &&
                it !in HARD_GUARDS &&
                (cleanedPreApproved[it] ?: 0L) <= nowMs
        }.toSet()
        if (ghostAllowed.isNotEmpty() || cleanedPreApproved != state.preApprovedUntil) {
            val prunedAllowed = state.allowedPackages - ghostAllowed
            state = state.copy(allowedPackages = prunedAllowed, preApprovedUntil = cleanedPreApproved)
            saveState(ctx, state)
            if (ghostAllowed.isNotEmpty()) {
                Log.w(TAG, "Pruned ${ghostAllowed.size} uninstalled ghost app(s) from whitelist: $ghostAllowed")
                EventLog.log(ctx, "WHITELIST", "Pruned uninstalled ghost app(s): $ghostAllowed")
            }
        }

        for (pkgInfo in installed) {
            val pkg = pkgInfo.packageName
            if (isGuarded(ctx, pkgInfo)) continue

            if (pkg !in state.allowedPackages) {
                val wasAlreadyHidden = pkg in hidden
                Log.w(TAG, "🚨 UNAUTHORIZED APP DETECTED on device: $pkg -> Blocking access!")
                EventLog.log(ctx, "WHITELIST", "Unauthorized app $pkg detected -> Blocked access")
                neutralize(ctx, pkg)
                hidden.add(pkg)
                if (!wasAlreadyHidden) {
                    notifyAppQuarantined(ctx, pkg)
                }
            }
        }

        saveHiddenState(ctx, hidden)
    }

    /**
     * Fast-path hook invoked from ACTION_PACKAGE_ADDED / ACTION_PACKAGE_REPLACED receiver.
     */
    fun onPackageAdded(ctx: Context, pkg: String) {
        val state = loadState(ctx)
        if (!state.enabled) return
        if (pkg == ctx.packageName) return
        if (pkg in HARD_GUARDS) return
        if (isGuarded(ctx, pkg)) {
            Log.i(TAG, "Installed package $pkg is system or guarded app. Allowed.")
            return
        }
        if (pkg in state.allowedPackages) {
            if (pkg in state.preApprovedUntil) {
                saveState(ctx, state.copy(preApprovedUntil = state.preApprovedUntil - pkg))
            }
            Log.i(TAG, "Installed package $pkg is in whitelist. Allowed.")
            return
        }

        Log.w(TAG, "🚨 UNAUTHORIZED APP INSTALLED: $pkg -> Neutralizing immediately!")
        EventLog.log(ctx, "WHITELIST", "Blocked on sight: $pkg installed without whitelist approval")
        neutralize(ctx, pkg)
        val hidden = loadHiddenState(ctx) + pkg
        saveHiddenState(ctx, hidden)
        if (state.pendingRequests.none { it.packageName == pkg }) {
            notifyAppQuarantined(ctx, pkg)
        }
    }

    /**
     * Fast-path hook invoked from ACTION_PACKAGE_REMOVED / ACTION_PACKAGE_FULLY_REMOVED receiver.
     * When an app is uninstalled, it is purged from the whitelist so that any future
     * reinstallation will strictly require passing through the quarantine delay again.
     */
    fun onPackageRemoved(ctx: Context, pkg: String) {
        val isStillInstalledOnDisk = try {
            val ai = ctx.packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            !ai.sourceDir.isNullOrBlank() && File(ai.sourceDir).exists()
        } catch (e: Exception) {
            false
        }
        if (isStillInstalledOnDisk) return
        if (pkg == ctx.packageName) return
        if (pkg in HARD_GUARDS || isGuarded(ctx, pkg)) return

        synchronized(this) {
            val state = loadState(ctx)
            val wasAllowed = pkg in state.allowedPackages

            if (!wasAllowed) {
                val hidden = loadHiddenState(ctx) - pkg
                saveHiddenState(ctx, hidden)
                return
            }

            // Preserve pendingRequests so uninstalling/reinstalling an APK during quarantine
            // does not cancel an active countdown.
            val updatedAllowed = state.allowedPackages - pkg
            val updatedPreApproved = state.preApprovedUntil - pkg

            saveState(ctx, state.copy(allowedPackages = updatedAllowed, preApprovedUntil = updatedPreApproved))

            val hidden = loadHiddenState(ctx) - pkg
            saveHiddenState(ctx, hidden)

            Log.w(TAG, "🗑️ App uninstalled from device: $pkg -> Purged from whitelist (re-install will require quarantine)")
            EventLog.log(ctx, "WHITELIST", "App uninstalled: $pkg -> Purged from whitelist")
        }
    }

    private const val NOTIF_CHANNEL_ID = "whitelist_quarantine_alerts"

    private fun ensureNotificationChannel(ctx: Context) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                NOTIF_CHANNEL_ID,
                "Alertes Whitelist & Nouvelles Applications",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications pour demander l'ajout d'une nouvelle application à la Whitelist"
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }
    }

    /**
     * Posts an interactive system notification when an unauthorized app is installed.
     * Tapping opens MainActivity directly to the quarantine confirmation dialog.
     */
    fun notifyAppQuarantined(ctx: Context, pkg: String) {
        try {
            ensureNotificationChannel(ctx)
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val appLabel = try {
                val ai = ctx.packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                ctx.packageManager.getApplicationLabel(ai).toString()
            } catch (e: Exception) {
                pkg.substringAfterLast('.')
            }

            val delaySec = getEffectiveQuarantineDelaySeconds(ctx)
            val delayText = if (delaySec >= 3600) "${delaySec / 3600}h" else "${delaySec / 60}m"

            val intent = Intent(ctx, MainActivity::class.java).apply {
                action = "com.jo.selfcontrol.ultimate.ACTION_WHITELIST_PROMPT"
                putExtra("extra_package", pkg)
                putExtra("extra_label", appLabel)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }

            val pi = PendingIntent.getActivity(
                ctx,
                pkg.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val title: String
            val contentText: String
            val bigText: String
            if (BuildConfig.WHITELIST_ADB_ONLY) {
                title = "🔒 Application bloquée : $appLabel"
                contentText = "Non autorisée — Déblocage via ADB uniquement"
                bigText = "L'application \"$appLabel\" ($pkg) a été installée mais ne figure pas dans la Whitelist.\n\n" +
                    "Elle a été masquée et bloquée.\n" +
                    "Sur cette version, les applications ne peuvent être autorisées que par l'administrateur via commande ADB."
            } else {
                title = "📥 Nouvelle application : $appLabel"
                contentText = "Toucher pour demander l'ajout à la Whitelist ($delayText)"
                bigText = "L'application \"$appLabel\" ($pkg) a été installée et immédiatement isolée.\n\n" +
                    "Touchez ici pour demander son ajout à la Whitelist (délai de quarantaine : $delayText)."
            }

            val notif = NotificationCompat.Builder(ctx, NOTIF_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(title)
                .setContentText(contentText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()

            nm.notify(200000 + pkg.hashCode(), notif)
            Log.i(TAG, "Notification posted for quarantined app $pkg ($appLabel)")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post quarantined notification for $pkg: ${e.message}", e)
        }
    }

    /**
     * Blocks access to an unauthorized package:
     * 1. OS Hide (removes launcher icon immediately)
     * 2. OS Suspend (greys out, blocks launch at OS level)
     * 3. A11Y kill switch (HOME spam if foregrounded)
     * 4. Optional: Device Owner silent uninstallation
     */
    private fun neutralize(ctx: Context, pkg: String) {
        AppWatcherService.blockedApps.add(pkg)
        DeviceOwnerHelper.hideApp(ctx, pkg, true)
        DeviceOwnerHelper.suspendApp(ctx, pkg)

        if (SILENT_UNINSTALL_ENABLED && DeviceOwnerHelper.isDeviceOwner(ctx)) {
            val uninstalled = DeviceOwnerHelper.uninstallAppSilently(ctx, pkg)
            Log.w(TAG, "Silent uninstall issued for $pkg: result=$uninstalled")
        } else {
            Log.w(TAG, "Access blocked for $pkg (hidden + suspended + A11Y)")
        }
    }

    /**
     * Releases an authorized package from lockdown.
     */
    fun release(ctx: Context, pkg: String) {
        Log.i(TAG, "Releasing $pkg from whitelist lockdown")
        DeviceOwnerHelper.hideApp(ctx, pkg, false)
        DeviceOwnerHelper.unsuspendApp(ctx, pkg)
        AppWatcherService.blockedApps.remove(pkg)
    }

    /**
     * Request adding an app to the whitelist. Must wait [delaySeconds] before it becomes active.
     */
    fun requestAppAddition(
        ctx: Context,
        pkg: String,
        delaySeconds: Long = getEffectiveQuarantineDelaySeconds(ctx),
        fromAdb: Boolean = false
    ): Boolean {
        if (BuildConfig.WHITELIST_ADB_ONLY && !fromAdb) {
            Log.w(TAG, "Refused UI whitelist request: flavor requires ADB ($pkg)")
            return false
        }
        val cleanPkg = sanitizePackageName(pkg)
        if (cleanPkg.isBlank()) return false
        val state = loadState(ctx)
        if (cleanPkg in state.allowedPackages) {
            Log.i(TAG, "App $cleanPkg already in whitelist.")
            return false
        }
        val now = System.currentTimeMillis()
        val canBypass = (BuildConfig.ALLOW_ADB_WHITELIST_BYPASS && fromAdb) || DelayManager.isSettingsUnlocked(ctx)
        val minDelay = getEffectiveQuarantineDelaySeconds(ctx)
        val effectiveDelay = if (canBypass) delaySeconds else maxOf(delaySeconds, minDelay)

        if (effectiveDelay <= 0L) {
            val updated = state.allowedPackages + cleanPkg
            val filteredPending = state.pendingRequests.filterNot { it.packageName == cleanPkg }
            saveState(ctx, state.copy(allowedPackages = updated, pendingRequests = filteredPending))
            release(ctx, cleanPkg)
            val hidden = loadHiddenState(ctx).toMutableSet()
            hidden.remove(cleanPkg)
            saveHiddenState(ctx, hidden)
            Log.w(TAG, "Immediately added $cleanPkg to whitelist (delaySec=0)")
            EventLog.log(ctx, "WHITELIST", "Immediately added $cleanPkg to whitelist (fromAdb=$fromAdb)")
            return true
        }
        val existing = state.pendingRequests.find { it.packageName == cleanPkg }
        if (existing != null) {
            Log.i(TAG, "App $cleanPkg already pending until ${java.util.Date(existing.availableAt)}")
            return false
        }
        val availableAt = now + effectiveDelay * 1000L
        val newPending = state.pendingRequests + PendingRequest(cleanPkg, now, availableAt)
        saveState(ctx, state.copy(pendingRequests = newPending))
        scheduleNextUnlockAlarm(ctx)
        val hours = effectiveDelay / 3600L
        Log.w(TAG, "Added $cleanPkg to quarantine. Available in ${effectiveDelay}s / ${hours}h (at ${java.util.Date(availableAt)})")
        EventLog.log(ctx, "WHITELIST", "Requested $cleanPkg addition with ${effectiveDelay}s delay (fromAdb=$fromAdb)")
        return true
    }

    fun requestAppAddition(ctx: Context, pkg: String, delayHours: Int, fromAdb: Boolean = false): Boolean {
        return requestAppAddition(ctx, pkg, delayHours * 3600L, fromAdb)
    }

    /**
     * Removes an app from the whitelist.
     * This is a hardening action: it takes effect immediately, locking and hiding the app on-the-fly.
     */
    fun removePackageFromWhitelist(ctx: Context, pkg: String): Boolean {
        val cleanPkg = sanitizePackageName(pkg)
        val state = loadState(ctx)
        if (cleanPkg !in state.allowedPackages) return false
        val updated = state.allowedPackages - cleanPkg
        saveState(ctx, state.copy(allowedPackages = updated))
        neutralize(ctx, cleanPkg)
        val hidden = loadHiddenState(ctx) + cleanPkg
        saveHiddenState(ctx, hidden)
        Log.w(TAG, "Removed $cleanPkg from whitelist. Locked down immediately.")
        EventLog.log(ctx, "WHITELIST", "Removed $cleanPkg from whitelist -> Locked down")
        return true
    }

    /**
     * Cancels a pending addition request. Hardening action, applies immediately.
     */
    fun cancelPendingRequest(ctx: Context, pkg: String): Boolean {
        val cleanPkg = sanitizePackageName(pkg)
        val state = loadState(ctx)
        val filtered = state.pendingRequests.filterNot { it.packageName == cleanPkg }
        if (filtered.size != state.pendingRequests.size) {
            saveState(ctx, state.copy(pendingRequests = filtered))
            scheduleNextUnlockAlarm(ctx)
            Log.w(TAG, "Canceled pending whitelist request for $cleanPkg")
            EventLog.log(ctx, "WHITELIST", "Canceled pending request for $cleanPkg")
            return true
        }
        return false
    }
}
