package com.jo.selfcontrol.ultimate

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * Accessibility-driven foreground-time tracker (fallback for UsageStatsManager).
 *
 * Independent of [android.app.usage.UsageStatsManager], so daily quotas keep working reliably
 * even on devices where UsageStats lags, drops events, or is temporarily unavailable.
 * [AppWatcherService] feeds foreground transitions here; [LimitService] and [UsageQuery]
 * use max(usageStatsSeconds, trackerSeconds) while reconciling against healthy UsageStats
 * to prevent double-counting (v1.28 fix).
 */
object FallbackUsageTracker {

    private const val TAG = "SelfControl.FallbackUsage"
    private const val FILE_NAME = "fallback_usage.json"
    private const val PERSIST_INTERVAL_MS = 15_000L
    private const val BACKGROUND_RECONCILE_GRACE_MS = 3_000L

    private val lock = Any()
    private var loaded = false
    private var logicalDayStartMs = 0L
    private val usageMs = mutableMapOf<String, Long>()
    private val lastForegroundEndMs = mutableMapOf<String, Long>()
    private var currentPkg: String? = null
    private var currentSinceMs = 0L
    private var lastPersistMs = 0L

    private fun ensureLoaded(ctx: Context) {
        if (loaded) return
        try {
            val f = File(ctx.filesDir, FILE_NAME)
            if (f.exists()) {
                val j = JSONObject(f.readText())
                logicalDayStartMs = j.optLong("logical_day_start_ms", 0L)
                val u = j.optJSONObject("usage_ms")
                if (u != null) {
                    val ks = u.keys()
                    while (ks.hasNext()) {
                        val k = ks.next()
                        usageMs[k] = u.getLong(k)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "load failed: ${e.message}")
        }
        loaded = true
    }

    private fun rollDayIfNeeded(dayStartMs: Long) {
        if (dayStartMs != logicalDayStartMs) {
            logicalDayStartMs = dayStartMs
            usageMs.clear()
            lastForegroundEndMs.clear()
            currentPkg = null
            currentSinceMs = 0L
        }
    }

    private fun flushCurrent(nowMs: Long) {
        val p = currentPkg
        if (p != null && currentSinceMs in 1 until nowMs) {
            val start = maxOf(currentSinceMs, logicalDayStartMs)
            val delta = nowMs - start
            if (delta > 0) usageMs[p] = (usageMs[p] ?: 0L) + delta
            lastForegroundEndMs[p] = nowMs
        }
        currentSinceMs = nowMs
    }

    /** Called by AppWatcherService whenever the foreground package changes. */
    fun onForeground(ctx: Context, pkg: String, nowMs: Long, dayStartMs: Long) {
        if (pkg.isBlank()) return
        synchronized(lock) {
            ensureLoaded(ctx)
            rollDayIfNeeded(dayStartMs)
            if (pkg == currentPkg && currentSinceMs in 1 until nowMs) {
                return
            }
            flushCurrent(nowMs)
            currentPkg = pkg
            currentSinceMs = nowMs
            if (nowMs - lastPersistMs > PERSIST_INTERVAL_MS) {
                persist(ctx)
                lastPersistMs = nowMs
            }
        }
    }

    /** Closes any active foreground interval when the device screen is turned off. */
    fun onScreenOff(ctx: Context, nowMs: Long, dayStartMs: Long) {
        synchronized(lock) {
            if (currentPkg == null) return
            ensureLoaded(ctx)
            rollDayIfNeeded(dayStartMs)
            flushCurrent(nowMs)
            currentPkg = null
            currentSinceMs = 0L
            persist(ctx)
            lastPersistMs = nowMs
        }
    }

    /**
     * Synchronizes the closed-intervals floor with UsageStatsManager when UsageStats is healthy,
     * advancing [currentSinceMs] when adopting a higher UsageStats floor and reconciling down
     * in background after [BACKGROUND_RECONCILE_GRACE_MS] to prevent double-counting.
     */
    fun syncFloorFromUsageStats(ctx: Context, pkg: String, statsClosedSeconds: Int, nowMs: Long, dayStartMs: Long) {
        if (statsClosedSeconds <= 0) return
        synchronized(lock) {
            ensureLoaded(ctx)
            rollDayIfNeeded(dayStartMs)
            val statsMs = statsClosedSeconds * 1000L
            val closedMs = usageMs[pkg] ?: 0L
            if (currentPkg == pkg) {
                if (statsMs > closedMs) {
                    usageMs[pkg] = statsMs
                    if (currentSinceMs in 1 until nowMs) {
                        currentSinceMs = nowMs
                    }
                    if (nowMs - lastPersistMs > PERSIST_INTERVAL_MS) {
                        persist(ctx)
                        lastPersistMs = nowMs
                    }
                }
            } else {
                val leftAt = lastForegroundEndMs[pkg] ?: 0L
                val canReconcileDown = (nowMs - leftAt) >= BACKGROUND_RECONCILE_GRACE_MS &&
                    PermissionHelper.hasUsageStatsPermission(ctx)
                if (statsMs > closedMs || (canReconcileDown && statsMs != closedMs)) {
                    usageMs[pkg] = statsMs
                    persist(ctx)
                    lastPersistMs = nowMs
                }
            }
        }
    }

    /** Foreground seconds counted for [pkg] during the current logical day, including the live interval. */
    fun secondsFor(ctx: Context, pkg: String, nowMs: Long, dayStartMs: Long): Int {
        synchronized(lock) {
            ensureLoaded(ctx)
            rollDayIfNeeded(dayStartMs)
            var ms = usageMs[pkg] ?: 0L
            if (currentPkg == pkg && currentSinceMs in 1 until nowMs) {
                ms += nowMs - maxOf(currentSinceMs, logicalDayStartMs)
            }
            return (ms / 1000L).toInt().coerceAtLeast(0)
        }
    }

    private fun persist(ctx: Context) {
        try {
            val j = JSONObject()
            j.put("logical_day_start_ms", logicalDayStartMs)
            val u = JSONObject()
            for ((k, v) in usageMs) u.put(k, v)
            j.put("usage_ms", u)
            File(ctx.filesDir, FILE_NAME).writeText(j.toString())
        } catch (e: Exception) {
            Log.e(TAG, "persist failed: ${e.message}")
        }
    }
}
