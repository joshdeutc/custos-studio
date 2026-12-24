package com.jo.selfcontrol.ultimate

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.widget.*
import org.json.JSONObject
import java.util.Calendar
class MainActivity : Activity() {

    companion object {
        private const val TAG = "SelfControl.Main"
        private const val REQ_IMPORT_CSV = 2001
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var rootContainer: FrameLayout
    private lateinit var setupScreenManager: SetupScreenManager
    private lateinit var setupView: View
    private var isSetupShowing = false
    private var isManualGuideOpen = false
    private lateinit var dashboardContainer: LinearLayout
    private lateinit var delayContainer: LinearLayout
    private lateinit var adBannerHost: LinearLayout
    private lateinit var hubProPill: TextView
    private lateinit var nuclearStatusContainer: LinearLayout
    private lateinit var nuclearSetupContainer: LinearLayout
    private lateinit var nuclearCountdownText: TextView
    private lateinit var nuclearBlockedListText: TextView
    private lateinit var serviceStatusText: TextView
    private lateinit var periodBlocksContainer: LinearLayout
    private lateinit var installBlocksContainer: LinearLayout
    private lateinit var requestWhitelistAppButton: Button
    private lateinit var partialAccessContainer: LinearLayout

    private lateinit var zoomCanvas: com.jo.selfcontrol.ultimate.ui.ZoomableCanvasView
    private lateinit var securityCircle: com.jo.selfcontrol.ultimate.ui.FeatureCircleView
    private lateinit var appLimitsCircle: com.jo.selfcontrol.ultimate.ui.FeatureCircleView
    private lateinit var curfewCircle: com.jo.selfcontrol.ultimate.ui.FeatureCircleView
    private lateinit var installBlocklistCircle: com.jo.selfcontrol.ultimate.ui.FeatureCircleView
    private lateinit var nuclearCircle: com.jo.selfcontrol.ultimate.ui.FeatureCircleView
    private lateinit var partialAccessCircle: com.jo.selfcontrol.ultimate.ui.FeatureCircleView

    private val selectedNuclearApps = mutableSetOf<String>()
    private var selectedDurationMs = 30 * 60 * 1000L

    private var lastRenderedAllowed = emptySet<String>()
    private var lastRenderedEnabled: Boolean? = null
    private var lastRenderedPending = emptyList<WhitelistManager.PendingRequest>()
    private var lastRenderedDelayHours = -1
    private var lastRenderedUseGlobal = false
    private var lastRenderedPendingDelayAt = 0L
    private var lastRenderedPendingDisableAt = 0L
    private var lastPendingUpdateSecond = 0L

    private val appNameCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val appIconCache = java.util.concurrent.ConcurrentHashMap<String, Drawable>()

    @Volatile private var cachedInstalledPackages: Set<String> = emptySet()
    @Volatile private var lastInstalledPackagesCheck: Long = 0L

    private fun getCachedInstalledPackages(): Set<String> {
        val now = System.currentTimeMillis()
        if (cachedInstalledPackages.isNotEmpty() && (now - lastInstalledPackagesCheck < 15_000L)) {
            return cachedInstalledPackages
        }
        val set = try {
            packageManager.getInstalledPackages(0).map { it.packageName }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
        cachedInstalledPackages = set
        lastInstalledPackagesCheck = now
        return set
    }

    private val refreshRunnable = object : Runnable {
        override fun run() {
            refreshPermissions()
            refreshDashboard()
            refreshDelayUI()
            refreshNuclearStatus()
            refreshPeriodBlocksUI()
            refreshInstallBlocksUI()
            refreshPartialAccessUI()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        Log.i(TAG, "MainActivity started")
        LimitService.start(this)
        val rootView = buildUI().apply {
            fitsSystemWindows = true
            setBackgroundColor(Color.parseColor("#09090B"))
        }
        setContentView(rootView)
        enforceDarkSystemBars()
        registerBackNavigationHandler()
        Thread {
            try {
                getInstalledLaunchableApps()
            } catch (_: Exception) {}
        }.start()
        handleIncomingIntent(intent)
    }

    private fun enforceDarkSystemBars() {
        window.statusBarColor = Color.parseColor("#09090B")
        window.navigationBarColor = Color.parseColor("#09090B")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.decorView.post {
                window.insetsController?.setSystemBarsAppearance(
                    0,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enforceDarkSystemBars()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return

        if (action == "com.custos.studio.app.ACTION_WHITELIST_PROMPT") {
            val pkg = intent.getStringExtra("extra_package") ?: return
            val label = intent.getStringExtra("extra_label") ?: getAppName(pkg)
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(200000 + pkg.hashCode())
            if (::zoomCanvas.isInitialized) {
                zoomCanvas.resetToOverview()
            }
            confirmRequestAddition(pkg, label)
        } else if (action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val pkg = WhitelistManager.sanitizePackageName(text)
            if (pkg.isNotBlank()) {
                if (::zoomCanvas.isInitialized) {
                    zoomCanvas.resetToOverview()
                }
                confirmRequestAddition(pkg, getAppName(pkg))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        cachedLaunchableApps = null
        refreshPermissions()
        MonetizationManager.init(this) {
            runOnUiThread {
                if (::delayContainer.isInitialized) refreshDelayUI()
            }
        }
        if (::zoomCanvas.isInitialized) {
            zoomCanvas.startFloatingAnimation()
        }
        handler.removeCallbacks(refreshRunnable)
        handler.post(refreshRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refreshRunnable)
        if (::zoomCanvas.isInitialized) {
            zoomCanvas.stopFloatingAnimation(animateToZero = false)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(refreshRunnable)
    }

    private fun registerBackNavigationHandler() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) {
                if (!handleBackNavigation()) {
                    finish()
                }
            }
        }
    }

    private fun handleBackNavigation(): Boolean {
        if (isSetupShowing) {
            if (isManualGuideOpen) {
                dismissSetupScreen()
                return true
            }
            return false
        }
        if (::zoomCanvas.isInitialized && zoomCanvas.zoomedCircle != null) {
            zoomCanvas.zoomOut()
            return true
        }
        return false
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (!handleBackNavigation()) {
            super.onBackPressed()
        }
    }

    // ──────────────────────────────────────
    //  Build UI
    // ──────────────────────────────────────

    private fun buildUI(): View {
        rootContainer = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#09090B"))
        }

        zoomCanvas = com.jo.selfcontrol.ultimate.ui.ZoomableCanvasView(this)

        val createContainer = { -> LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }

        // =============================================
        //  CENTRAL HUB: Delay & Limits (the big one)
        // =============================================
        securityCircle = com.jo.selfcontrol.ultimate.ui.FeatureCircleView(this).apply {
            setFeatureTitle("Delay")
            setSummaryText("Protection active")
            setFeatureIcon(
                R.drawable.ic_node_lock,
                Color.parseColor("#EF4444"),
                Color.parseColor("#2A1215"),
                Color.parseColor("#7F1D1D")
            )
            onClickListener = { zoomCanvas.zoomInto(this) }
        }
        delayContainer = createContainer()
        securityCircle.addContent(sectionTitleWithHelp("Security & Delay", HELP_DELAY))
        securityCircle.addContent(delayContainer)

        // =============================================
        //  SATELLITE 1: App Limits (top-left)
        // =============================================
        appLimitsCircle = com.jo.selfcontrol.ultimate.ui.FeatureCircleView(this).apply {
            setFeatureTitle("App Limits")
            setSummaryText("Manage apps")
            setFeatureIcon(
                R.drawable.ic_node_clock,
                Color.parseColor("#EF4444"),
                Color.parseColor("#2A1215")
            )
            onClickListener = { zoomCanvas.zoomInto(this) }
        }
        appLimitsCircle.addContent(sectionTitleWithHelp("App Limits", HELP_APP_LIMITS))
        appLimitsCircle.addContent(android.widget.Button(this@MainActivity).apply {
            text = "+ Add app limit"
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBackground(Color.parseColor("#DC2626"))
            setOnClickListener { showAddAppDialog() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(46)
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(10)
            }
        })
        dashboardContainer = createContainer()
        appLimitsCircle.addContent(dashboardContainer)

        // =============================================
        //  SATELLITE 2: Curfew (top-right)
        // =============================================
        curfewCircle = com.jo.selfcontrol.ultimate.ui.FeatureCircleView(this).apply {
            setFeatureTitle("Curfew")
            setSummaryText("Sleep hours")
            setFeatureIcon(
                R.drawable.ic_node_moon_star,
                Color.parseColor("#EF4444"),
                Color.parseColor("#2A1215")
            )
            onClickListener = { zoomCanvas.zoomInto(this) }
        }
        val curfewHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        curfewHeader.addView(android.widget.Button(this@MainActivity).apply {
            text = "+ Add curfew rule"
            setTextColor(Color.WHITE)
            background = roundedBackground(Color.parseColor("#DC2626"))
            setOnClickListener { showAddCurfewRuleDialog() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        curfewCircle.addContent(sectionTitleWithHelp("Curfew", HELP_CURFEW))
        curfewCircle.addContent(TextView(this).apply {
            text = "Block selected apps during sleeping hours."
            textSize = 13f
            setTextColor(Color.parseColor("#F4F4F5"))
            setPadding(dp(4), 0, dp(4), dp(8))
        })
        curfewCircle.addContent(curfewHeader)
        periodBlocksContainer = createContainer()
        curfewCircle.addContent(periodBlocksContainer)

        // =============================================
        //  SATELLITE 3: Whitelist (bottom-left)
        // =============================================
        installBlocklistCircle = com.jo.selfcontrol.ultimate.ui.FeatureCircleView(this).apply {
            setFeatureTitle("Whitelist")
            setSummaryText("Zero-Trust apps")
            setFeatureIcon(
                R.drawable.ic_node_shield_check,
                Color.parseColor("#22C55E"),
                Color.parseColor("#0F2418")
            )
            onClickListener = {
                zoomCanvas.zoomInto(this)
                postDelayed({
                    if (zoomCanvas.zoomedCircle == this) {
                        refreshInstallBlocksUI(force = true)
                    }
                }, 350)
            }
        }
        val installHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        requestWhitelistAppButton = android.widget.Button(this@MainActivity).apply {
            if (BuildConfig.WHITELIST_ADB_ONLY) {
                text = "🔒 Whitelist managed via ADB"
                setTextColor(Color.parseColor("#A1A1AA"))
                background = roundedBackground(Color.parseColor("#1C1C21"))
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Whitelist managed via ADB")
                        .setMessage("On this build, allowed apps are configured exclusively by the administrator from a computer via ADB.")
                        .setPositiveButton("Got it", null)
                        .show()
                }
            } else {
                val sec = WhitelistManager.getEffectiveQuarantineDelaySeconds(this@MainActivity)
                val hours = WhitelistManager.getEffectiveQuarantineDelayHours(this@MainActivity)
                val tag = when {
                    sec <= 0L -> "instant"
                    sec >= 3600L -> "${hours}h"
                    else -> "${sec / 60}m"
                }
                text = "+ Request an app ($tag)"
                setTextColor(Color.WHITE)
                background = roundedBackground(Color.parseColor("#DC2626"))
                setOnClickListener { showRequestWhitelistAppDialog() }
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        installHeader.addView(requestWhitelistAppButton)
        installBlocklistCircle.addContent(sectionTitleWithHelp("App Whitelist", HELP_WHITELIST))
        installBlocklistCircle.addContent(installHeader)
        installBlocksContainer = createContainer()
        installBlocklistCircle.addContent(installBlocksContainer)

        // =============================================
        //  SATELLITE 4: Nuclear Mode (bottom-right)
        // =============================================
        nuclearCircle = com.jo.selfcontrol.ultimate.ui.FeatureCircleView(this).apply {
            setFeatureTitle("Focus")
            setSummaryText("Deep work lock")
            setFeatureIcon(
                R.drawable.ic_node_flame,
                Color.parseColor("#EF4444"),
                Color.parseColor("#2A1215")
            )
            onClickListener = { zoomCanvas.zoomInto(this) }
        }
        nuclearCircle.addContent(sectionTitleWithHelp("Focus Mode", HELP_NUCLEAR))
        nuclearStatusContainer = createContainer().apply { visibility = View.GONE }
        nuclearCountdownText = TextView(this).apply {
            textSize = 22f
            setTextColor(Color.RED)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        nuclearStatusContainer.addView(nuclearCountdownText)
        nuclearBlockedListText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#F4F4F5"))
            setPadding(dp(8), 0, dp(8), dp(12))
        }
        nuclearStatusContainer.addView(nuclearBlockedListText)
        nuclearCircle.addContent(nuclearStatusContainer)

        nuclearSetupContainer = createContainer().apply { visibility = View.VISIBLE }
        nuclearSetupContainer.addView(android.widget.Button(this@MainActivity).apply {
            text = "Activate Focus Mode"
            textSize = 16f
            setTextColor(Color.WHITE)
            background = roundedBackground(Color.RED)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { startNuclearActivationFlow() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        nuclearSetupContainer.addView(android.widget.Button(this@MainActivity).apply {
            text = "Manage Presets"
            textSize = 14f
            setTextColor(Color.WHITE)
            background = roundedBackground(Color.parseColor("#DC2626"))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { showManagePresetsDialog() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        nuclearCircle.addContent(nuclearSetupContainer)

        // =============================================
        //  SATELLITE 5: Partial Access
        // =============================================
        partialAccessCircle = com.jo.selfcontrol.ultimate.ui.FeatureCircleView(this).apply {
            setFeatureTitle("Partial Access")
            setSummaryText("In-app channels")
            setFeatureIcon(
                R.drawable.ic_node_scissors,
                Color.parseColor("#F87171"),
                Color.parseColor("#2A1215")
            )
            onClickListener = { zoomCanvas.zoomInto(this) }
        }
        partialAccessCircle.addContent(sectionTitleWithHelp("Partial Access", HELP_PARTIAL_ACCESS))
        partialAccessCircle.addContent(android.widget.Button(this@MainActivity).apply {
            text = "+ Add partial access rule"
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBackground(Color.parseColor("#DC2626"))
            setOnClickListener { startScreenRuleLearning() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(46)
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(10)
            }
        })
        partialAccessContainer = createContainer()
        partialAccessCircle.addContent(partialAccessContainer)

        // =============================================
        //  LAYOUT: Central hub + 5 satellites (Pentagon)
        //  Position relative to screen size
        // =============================================
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels
        val baseW = minOf(screenW, screenH)

        val hubSize = (baseW * 0.42f).toInt()
        val satSize = (baseW * 0.235f).toInt()

        val hubCenterX = screenW / 2f
        val hubCenterY = screenH / 2f - dp(26)

        val hubX = (hubCenterX - hubSize / 2f).toInt()
        val hubY = (hubCenterY - hubSize / 2f).toInt()

        // Distance from hub center to satellite center
        val distance = (hubSize / 2f) + (satSize / 2f) + dp(12)

        // Calculate 5 points of a pentagon. Angles: 270 (top), 342, 54, 126, 198
        // Using standard trig: x = cx + dist * cos(a), y = cy + dist * sin(a)
        fun calcX(angleDeg: Float): Int = (hubCenterX + distance * Math.cos(Math.toRadians(angleDeg.toDouble()))).toInt() - satSize / 2
        fun calcY(angleDeg: Float): Int = (hubCenterY + distance * Math.sin(Math.toRadians(angleDeg.toDouble()))).toInt() - satSize / 2

        val sat1X = calcX(270f)
        val sat1Y = calcY(270f)
        val sat2X = calcX(342f)
        val sat2Y = calcY(342f)
        val sat3X = calcX(54f)
        val sat3Y = calcY(54f)
        val sat4X = calcX(126f)
        val sat4Y = calcY(126f)
        val sat5X = calcX(198f)
        val sat5Y = calcY(198f)

        // Add hub FIRST (it's circles[0] = the connection hub)
        zoomCanvas.addView(securityCircle, FrameLayout.LayoutParams(hubSize, hubSize).apply {
            leftMargin = hubX; topMargin = hubY
        })
        zoomCanvas.addView(appLimitsCircle, FrameLayout.LayoutParams(satSize, satSize).apply {
            leftMargin = sat1X; topMargin = sat1Y
        })
        zoomCanvas.addView(curfewCircle, FrameLayout.LayoutParams(satSize, satSize).apply {
            leftMargin = sat2X; topMargin = sat2Y
        })
        zoomCanvas.addView(installBlocklistCircle, FrameLayout.LayoutParams(satSize, satSize).apply {
            leftMargin = sat3X; topMargin = sat3Y
        })
        zoomCanvas.addView(nuclearCircle, FrameLayout.LayoutParams(satSize, satSize).apply {
            leftMargin = sat4X; topMargin = sat4Y
        })
        zoomCanvas.addView(partialAccessCircle, FrameLayout.LayoutParams(satSize, satSize).apply {
            leftMargin = sat5X; topMargin = sat5Y
        })

        val circles = listOf(securityCircle, appLimitsCircle, curfewCircle, installBlocklistCircle, nuclearCircle, partialAccessCircle)

        // Hidden status texts (still needed by refresh methods)
        serviceStatusText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#888888"))
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        zoomCanvas.addView(serviceStatusText)

        rootContainer.addView(zoomCanvas)

        // Top-left "🔓 Uninstall" pill on the Hub (1-tap access, auto-hidden when zoomed in)
        val uninstallHubBtn = TextView(this).apply {
            text = "🔓  Uninstall"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F4F4F5"))
            background = roundedBackground(Color.parseColor("#1C1C21"))
            setPadding(dp(14), dp(8), dp(14), dp(8))
            elevation = 6f * resources.displayMetrics.density
            setOnClickListener { showHowToUninstallDialog() }
        }
        zoomCanvas.addView(uninstallHubBtn, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            topMargin = dp(14)
            marginStart = dp(16)
        })

        // Top-right "ⓘ Guide" pill on the Hub (auto-hidden when zoomed in)
        val guideBtn = TextView(this).apply {
            text = "ⓘ  Guide"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F4F4F5"))
            background = roundedBackground(Color.parseColor("#1C1C21"))
            setPadding(dp(14), dp(8), dp(14), dp(8))
            elevation = 6f * resources.displayMetrics.density
            setOnClickListener { showFullWalkthroughDialog() }
        }
        zoomCanvas.addView(guideBtn, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = dp(14)
            marginEnd = dp(16)
        })

        // Bottom Hub dock: discreet "✨ Upgrade to Pro" pill + AdMob banner outside Delay
        val hubBottomDock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            elevation = 6f * resources.displayMetrics.density
        }
        hubProPill = TextView(this).apply {
            text = "✨  Upgrade to Pro"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F4F4F5"))
            background = roundedBackground(Color.parseColor("#1C1C21"))
            setPadding(dp(16), dp(7), dp(16), dp(7))
            setOnClickListener { showProAndAdsDialog() }
        }
        hubBottomDock.addView(hubProPill, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(6) })

        adBannerHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        hubBottomDock.addView(adBannerHost)

        zoomCanvas.addView(hubBottomDock, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(8)
        })

        zoomCanvas.onZoomStateChanged = { isZoomed ->
            val vis = if (isZoomed) View.GONE else View.VISIBLE
            uninstallHubBtn.visibility = vis
            guideBtn.visibility = vis
            hubBottomDock.visibility = vis
        }

        setupScreenManager = SetupScreenManager(this) {
            dismissSetupScreen()
        }
        setupView = setupScreenManager.buildView()
        rootContainer.addView(setupView)

        val isMandatoryDone = PermissionHelper.isMandatorySetupComplete(this)
        if (isMandatoryDone) {
            setupView.visibility = View.GONE
            zoomCanvas.visibility = View.VISIBLE
            isSetupShowing = false
            zoomCanvas.post { zoomCanvas.startEntryAnimation() }
        } else {
            setupView.visibility = View.VISIBLE
            zoomCanvas.visibility = View.GONE
            isSetupShowing = true
        }

        return rootContainer
    }

    private fun dismissSetupScreen() {
        if (!isSetupShowing) return
        isSetupShowing = false
        isManualGuideOpen = false
        zoomCanvas.visibility = View.VISIBLE
        zoomCanvas.startEntryAnimation()
        zoomCanvas.startFloatingAnimation()
        setupView.animate()
            .alpha(0f)
            .setDuration(350)
            .withEndAction {
                setupView.visibility = View.GONE
                setupView.alpha = 1f
            }
    }

    // ──────────────────────────────────────
    //  Permissions Refresh
    // ──────────────────────────────────────

    private fun refreshPermissions() {
        if (::setupScreenManager.isInitialized) {
            setupScreenManager.refresh()
        }

        val isMandatoryDone = PermissionHelper.isMandatorySetupComplete(this)
        if (!isMandatoryDone) {
            if (!isSetupShowing && ::setupView.isInitialized) {
                isSetupShowing = true
                isManualGuideOpen = false
                setupView.alpha = 1f
                setupView.visibility = View.VISIBLE
                zoomCanvas.visibility = View.GONE
            }
        } else {
            if (isSetupShowing && !isManualGuideOpen) {
                dismissSetupScreen()
            }
        }
    }

    // ──────────────────────────────────────
    //  Delay Configuration & Unlock Settings
    // ──────────────────────────────────────

    private fun refreshDelayUI() {
        delayContainer.removeAllViews()
        val delayState = DelayManager.loadState(this)
        val effectiveDelay = DelayManager.getCurrentEffectiveDelaySeconds(this)
        val now = System.currentTimeMillis()

        if (delayState.unlockSettingsUnlockTime > 0) {
            if (now >= delayState.unlockSettingsUnlockTime) {
                securityCircle.setSummaryText("🔓 Unlocked", Color.parseColor("#4CAF50"))
            } else {
                val remaining = ((delayState.unlockSettingsUnlockTime - now) / 1000).toInt().coerceAtLeast(0)
                securityCircle.setSummaryText("Unlock: ${formatShortDuration(remaining)}", Color.parseColor("#FF9800"))
            }
        } else if (effectiveDelay > 0) {
            securityCircle.setSummaryText("Delay: ${formatShortDuration(effectiveDelay)}")
        } else {
            securityCircle.setSummaryText("No delay")
        }
        
        // Sync Hub Pro pill + AdMob banner (kept outside Delay screen)
        val isPro = MonetizationManager.isPro(this)
        if (::hubProPill.isInitialized) {
            hubProPill.text = if (isPro) "✅  Custos Pro" else "✨  Upgrade to Pro"
            hubProPill.setTextColor(Color.parseColor(if (isPro) "#4ADE80" else "#F4F4F5"))
        }
        if (::adBannerHost.isInitialized) {
            MonetizationManager.syncBannerInto(this, adBannerHost)
        }

        // 1. Unified interactive Delay Hero Card (displays current delay + opens Delay & Schedule config)
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1C1C21"))
                setStroke(dp(1).coerceAtLeast(1), Color.parseColor("#7F1D1D"))
                cornerRadius = 14f * resources.displayMetrics.density
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4); bottomMargin = dp(10) }
            isClickable = true
            isFocusable = true
            setOnClickListener { showUnifiedDelayDialog() }

            addView(TextView(this@MainActivity).apply {
                text = "GLOBAL DELAY"
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#EF4444"))
            })
            addView(TextView(this@MainActivity).apply {
                val mainVal = if (effectiveDelay <= 0) "0s (Instant)" else formatTime(effectiveDelay)
                val baseSuffix = if (effectiveDelay != delayState.globalDelaySeconds) {
                    "  ·  base ${formatTime(delayState.globalDelaySeconds)}"
                } else ""
                text = "$mainVal$baseSuffix"
                textSize = 22f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#F4F4F5"))
                setPadding(0, dp(3), 0, dp(4))
            })
            addView(TextView(this@MainActivity).apply {
                text = "Tap to change delay or add schedule →"
                textSize = 12.5f
                setTextColor(Color.parseColor("#A1A1AA"))
            })
        }
        delayContainer.addView(heroCard)

        if (delayState.delaySchedule.isNotEmpty()) {
            delayContainer.addView(TextView(this).apply {
                text = "Scheduled delay rules"
                setTextColor(Color.parseColor("#F59E0B"))
                textSize = 14f
                setPadding(0, dp(12), 0, dp(8))
            })
            for (rule in delayState.delaySchedule) {
                val start = "%02d:%02d".format(rule.startMinutes / 60, rule.startMinutes % 60)
                val end = "%02d:%02d".format((rule.endMinutes % 1440) / 60, (rule.endMinutes % 1440) % 60)
                val days = formatDays(rule.allowedDays)
                delayContainer.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    background = roundedBackground(Color.parseColor("#141417"))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                    addView(TextView(this@MainActivity).apply {
                        text = "$days | $start -> $end | ${formatTime(rule.delaySeconds)}"
                        setTextColor(Color.parseColor("#F4F4F5"))
                    })
                    addView(Button(this@MainActivity).apply {
                        text = "Delete delay rule"
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#D32F2F"))
                        setOnClickListener { DelayManager.removeScheduleRule(this@MainActivity, rule.id) }
                    })
                })
            }
        }

        // Pending Configs UI
        if (delayState.requestedConfigUpdates.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val pending = delayState.requestedConfigUpdates
                .filter { it.executeAt > now }
                .sortedBy { it.executeAt }
            if (pending.isNotEmpty()) {
                delayContainer.addView(TextView(this).apply {
                    text = "Pending config changes"
                    setTextColor(Color.parseColor("#F4F4F5"))
                    textSize = 14f
                    setPadding(0, dp(16), 0, dp(8))
                })
                for (update in pending) {
                    val remaining = ((update.executeAt - now) / 1000).toInt()
                    delayContainer.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(12), dp(12), dp(12), dp(12))
                        background = roundedBackground(Color.parseColor("#141417"))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(8) }

                        val currentConfig = ConfigManager.loadConfig(this@MainActivity)
                        val cardTitle: String
                        val diffLines: List<String>

                        if (update.targetType == "APP_LIMIT") {
                            val pkg = update.targetKey
                            val appName = getAppName(pkg)
                            if (update.isDelete) {
                                cardTitle = "Delete limit: $appName"
                                diffLines = listOf("  • [DELETED] $appName")
                            } else {
                                cardTitle = update.description.ifBlank { "Edit limit: $appName" }
                                val activeLimit = currentConfig.limits.find { it.packageName == pkg }
                                val pendingLimit = runCatching { ConfigManager.parseAppLimit(JSONObject(update.payloadJson)) }.getOrNull()
                                diffLines = if (pendingLimit != null) describeSingleAppDiff(activeLimit, pendingLimit) else listOf("  • $appName modified")
                            }
                        } else if (update.targetType == "CURFEW") {
                            if (update.isDelete) {
                                cardTitle = update.description.ifBlank { "Delete curfew" }
                                diffLines = listOf("  • [DELETED] ${update.description.ifBlank { "Curfew" }}")
                            } else {
                                val pendingRule = runCatching { ConfigManager.parsePeriodBlockRule(JSONObject(update.payloadJson)) }.getOrNull()
                                val apps = pendingRule?.packages?.take(3)?.joinToString(", ") { getAppName(it) }.orEmpty()
                                cardTitle = update.description.ifBlank { if (apps.isNotEmpty()) "Edit curfew ($apps)" else "Edit curfew" }
                                diffLines = if (pendingRule != null) {
                                    val start = "%02d:%02d".format(pendingRule.blockedStartMinutes / 60, pendingRule.blockedStartMinutes % 60)
                                    val end = "%02d:%02d".format(pendingRule.blockedEndMinutes / 60, pendingRule.blockedEndMinutes % 60)
                                    listOf("  • Curfew ($apps) → $start-$end (${formatDays(pendingRule.allowedDays)})")
                                } else {
                                    listOf("  • ${update.description}")
                                }
                            }
                        } else if (update.targetType == "INSTALL_BLOCK") {
                            val groupName = update.targetKey
                            if (update.isDelete) {
                                cardTitle = update.description.ifBlank { "Delete blocker: $groupName" }
                                diffLines = listOf("  • [DELETED] Blocker $groupName")
                            } else {
                                cardTitle = update.description.ifBlank { "Edit blocker: $groupName" }
                                diffLines = listOf("  • ${update.description.ifBlank { "Blocker $groupName modified" }}")
                            }
                        } else {
                            // Show detailed diff and descriptive title for legacy FULL_CONFIG updates only
                            val pendingConfig = ConfigManager.fromJsonString(update.newLimitsJson)
                            diffLines = if (pendingConfig != null) describeConfigDiff(currentConfig, pendingConfig) else emptyList()

                            cardTitle = when {
                                update.description.isNotBlank() && update.description != "Update config" && update.description != "Mise à jour configuration" && update.description != "Config update" -> update.description
                                diffLines.isNotEmpty() -> {
                                    val firstItem = diffLines.firstOrNull { it.trim().startsWith("•") || it.trim().startsWith("[") }
                                        ?: diffLines.first()
                                    firstItem.trim().removePrefix("•").removePrefix("  •").trim()
                                }
                                pendingConfig?.limits?.isNotEmpty() == true -> {
                                    val appNames = pendingConfig.limits.joinToString(", ") { getAppName(it.packageName) }
                                    "Limit: $appNames"
                                }
                                pendingConfig?.periodBlocks?.isNotEmpty() == true -> "Curfew"
                                pendingConfig?.installBlocks?.isNotEmpty() == true -> "Install blocker"
                                else -> "Pending change"
                            }
                        }

                        addView(TextView(this@MainActivity).apply {
                            text = "📝 $cardTitle — ${formatTime(remaining)}"
                            setTextColor(Color.parseColor("#F4F4F5"))
                            textSize = 14f
                            typeface = Typeface.DEFAULT_BOLD
                        })

                        if (diffLines.isNotEmpty()) {
                            addView(TextView(this@MainActivity).apply {
                                text = diffLines.joinToString("\n")
                                setTextColor(Color.parseColor("#F4F4F5"))
                                textSize = 13f
                                setPadding(0, dp(6), 0, dp(6))
                            })
                        } else {
                            addView(TextView(this@MainActivity).apply {
                                text = update.description
                                setTextColor(Color.parseColor("#F4F4F5"))
                                textSize = 13f
                                setPadding(0, dp(4), 0, dp(4))
                            })
                        }

                        addView(Button(this@MainActivity).apply {
                            text = "Cancel this change"
                            setTextColor(Color.WHITE)
                            background = roundedBackground(Color.parseColor("#D32F2F"))
                            setOnClickListener { DelayManager.cancelConfigUpdate(this@MainActivity, update.id) }
                        })
                    })
                }

                delayContainer.addView(Button(this).apply {
                    text = "Cancel all pending changes"
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.parseColor("#5C1E1E"))
                    setOnClickListener { DelayManager.cancelConfigUpdates(this@MainActivity) }
                })
            }
        }

        if (delayState.pendingDelayExecuteAt > 0L && delayState.pendingDelaySeconds != null) {
            val nowPending = System.currentTimeMillis()
            if (delayState.pendingDelayExecuteAt > nowPending) {
                val remaining = ((delayState.pendingDelayExecuteAt - nowPending) / 1000).toInt()
                delayContainer.addView(TextView(this).apply {
                    text =
                        "Delay change pending... ${formatTime(remaining)} (→ ${formatTime(delayState.pendingDelaySeconds)})"
                    setTextColor(Color.parseColor("#F59E0B"))
                    textSize = 14f
                    setPadding(0, dp(12), 0, dp(8))
                })
                delayContainer.addView(Button(this).apply {
                    text = "Cancel delay change"
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.parseColor("#D32F2F"))
                    setOnClickListener { DelayManager.cancelPendingDelayChange(this@MainActivity) }
                })
            }
        }

        // Pending Whitelist quarantine requests
        val whitelistState = WhitelistManager.loadState(this)
        if (whitelistState.pendingRequests.isNotEmpty()) {
            delayContainer.addView(TextView(this).apply {
                text = "⏳ Whitelist Quarantine (${whitelistState.pendingRequests.size})"
                setTextColor(Color.parseColor("#FF9800"))
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(16), 0, dp(8))
            })

            for (req in whitelistState.pendingRequests) {
                val remainingSec = ((req.availableAt - now) / 1000).toInt().coerceAtLeast(0)
                val appLabel = getAppName(req.packageName)

                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = roundedBackground(Color.parseColor("#141417"))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }

                    val row = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL

                        val iconView = ImageView(this@MainActivity).apply {
                            setImageDrawable(getAppIcon(req.packageName))
                            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(8) }
                        }
                        addView(iconView)

                        val txt = LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            addView(TextView(this@MainActivity).apply {
                                text = appLabel
                                textSize = 14f
                                typeface = Typeface.DEFAULT_BOLD
                                setTextColor(Color.parseColor("#F4F4F5"))
                            })
                            addView(TextView(this@MainActivity).apply {
                                text = "Unlocks in ${formatTime(remainingSec)}"
                                textSize = 12f
                                setTextColor(Color.parseColor("#E65100"))
                            })
                        }
                        addView(txt)
                    }
                    addView(row)

                    val cancelBtn = Button(this@MainActivity).apply {
                        text = "Cancel request"
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#D32F2F"))
                        val lp = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(8) }
                        layoutParams = lp
                        setOnClickListener {
                            WhitelistManager.cancelPendingRequest(this@MainActivity, req.packageName)
                            Toast.makeText(this@MainActivity, "Request cancelled", Toast.LENGTH_SHORT).show()
                            refreshDelayUI()
                            refreshInstallBlocksUI(force = true)
                        }
                    }
                    addView(cancelBtn)
                }
                delayContainer.addView(card)
            }
        }

        // Pending Whitelist delay reduction
        if (whitelistState.pendingDelayExecuteAt > 0L && whitelistState.pendingDelayHours != null) {
            val nowPending = System.currentTimeMillis()
            if (whitelistState.pendingDelayExecuteAt > nowPending) {
                val remainingSec = ((whitelistState.pendingDelayExecuteAt - nowPending) / 1000).toInt()
                val targetText = if (whitelistState.pendingDelayUseGlobal) "Aligned with global delay" else "${whitelistState.pendingDelayHours}h"
                delayContainer.addView(TextView(this).apply {
                    text = "⏳ Whitelist delay change pending: ${formatTime(remainingSec)} (→ $targetText)"
                    setTextColor(Color.parseColor("#F59E0B"))
                    textSize = 14f
                    setPadding(0, dp(12), 0, dp(8))
                })
                delayContainer.addView(Button(this).apply {
                    text = "Cancel Whitelist delay change"
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.parseColor("#D32F2F"))
                    setOnClickListener {
                        WhitelistManager.cancelPendingDelayChange(this@MainActivity)
                        Toast.makeText(this@MainActivity, "Change cancelled", Toast.LENGTH_SHORT).show()
                        refreshDelayUI()
                        refreshInstallBlocksUI(force = true)
                    }
                })
            }
        }

        val hasAnyPending = delayState.requestedConfigUpdates.isNotEmpty() ||
            (delayState.pendingDelaySeconds != null && delayState.pendingDelayExecuteAt > 0L) ||
            (delayState.unlockSettingsUnlockTime > now) ||
            WhitelistManager.loadState(this).let {
                it.pendingRequests.isNotEmpty() || it.pendingDelayExecuteAt > 0L || it.pendingDisableExecuteAt > 0L
            }
        if (!hasAnyPending) {
            delayContainer.addView(TextView(this).apply {
                text = "⏳ Pending changes: None"
                textSize = 13f
                setTextColor(Color.parseColor("#71717A"))
                setPadding(dp(4), dp(8), dp(4), dp(12))
            })
        }

        // 2. Single unified Uninstall & Active Delays button
        val isUnlocked = delayState.unlockSettingsUnlockTime > 0 && now >= delayState.unlockSettingsUnlockTime
        val isUnlockPending = delayState.unlockSettingsUnlockTime > now
        val uninstallBtnLabel = when {
            isUnlocked -> "🔓 Settings Unlocked — Tap to Uninstall"
            isUnlockPending -> {
                val rem = ((delayState.unlockSettingsUnlockTime - now) / 1000).toInt().coerceAtLeast(0)
                "⏳ Uninstall Unlock Pending (${formatTime(rem)})"
            }
            else -> "🔓 Uninstall & Active Delays"
        }
        val uninstallBtnColor = when {
            isUnlocked -> Color.parseColor("#166534")
            isUnlockPending -> Color.parseColor("#78350F")
            else -> Color.parseColor("#27272A")
        }
        delayContainer.addView(Button(this).apply {
            text = uninstallBtnLabel
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = roundedBackground(uninstallBtnColor)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply { topMargin = dp(8); bottomMargin = dp(8) }
            setOnClickListener { showHowToUninstallDialog() }
        })
    }

    private fun showUnifiedDelayDialog() {
        val delayState = DelayManager.loadState(this)
        val effective = DelayManager.getCurrentEffectiveDelaySeconds(this)
        val options = arrayOf(
            "⏱️ Change Global Delay (currently ${formatTime(delayState.globalDelaySeconds)})",
            "📅 Add Scheduled Delay Rule (effective now: ${formatTime(effective)})"
        )
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Configure Delay")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showChangeDelayDialog()
                    1 -> showAddDelayScheduleRuleDialog()
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showProAndAdsDialog() {
        val isPro = MonetizationManager.isPro(this)
        val priceLabel = MonetizationManager.getFormattedPrice()
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(10))
        }
        wrap.addView(TextView(this).apply {
            text = if (isPro) "✅ Custos Pro Active — All Ads Removed" else "✨ Custos Free Edition"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(if (isPro) "#4ADE80" else "#F4F4F5"))
        })
        wrap.addView(TextView(this).apply {
            text = if (isPro) {
                "Thank you for supporting Custos! All self-control features and ad-free mode are permanently unlocked."
            } else {
                "Every self-control feature is 100% free. Upgrade once to remove all ad banners permanently."
            }
            textSize = 13.5f
            setTextColor(Color.parseColor("#A1A1AA"))
            setPadding(0, dp(6), 0, dp(14))
        })

        var dialogRef: AlertDialog? = null

        if (!isPro) {
            wrap.addView(Button(this).apply {
                text = if (priceLabel != null) "Upgrade to Pro ($priceLabel)" else "Upgrade to Pro"
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = roundedBackground(Color.parseColor("#DC2626"))
                setOnClickListener {
                    dialogRef?.dismiss()
                    MonetizationManager.launchProPurchase(this@MainActivity)
                }
            })
            if (MonetizationManager.isPrivacyOptionsRequired()) {
                wrap.addView(Button(this).apply {
                    text = "Ad Privacy Choices (GDPR)"
                    isAllCaps = false
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.parseColor("#27272A"))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                    setOnClickListener {
                        dialogRef?.dismiss()
                        MonetizationManager.showPrivacyOptionsForm(this@MainActivity)
                    }
                })
            }
        }
        if (BuildConfig.DEBUG) {
            wrap.addView(Button(this).apply {
                text = if (isPro) "[DEBUG] Switch to Free (Test Ads)" else "[DEBUG] Simulate Pro Unlock"
                isAllCaps = false
                setTextColor(Color.parseColor("#EF4444"))
                background = roundedBackground(Color.parseColor("#1C1C21"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
                setOnClickListener {
                    MonetizationManager.toggleDebugProOverride(this@MainActivity)
                    refreshDelayUI()
                    dialogRef?.dismiss()
                }
            })
        }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Custos Pro")
            .setView(wrap)
            .setPositiveButton("Close", null)
            .create()
        dialogRef = dialog
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun openCustosAppDetailsSettings() {
        try {
            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.parse("package:$packageName")
            })
        } catch (e: Exception) {
            Toast.makeText(this, "Open Android Settings > Apps > Custos > Uninstall", Toast.LENGTH_LONG).show()
        }
    }

    private fun showHowToUninstallDialog() {
        val delayState = DelayManager.loadState(this)
        val now = System.currentTimeMillis()
        val isUnlocked = delayState.unlockSettingsUnlockTime > 0 && now >= delayState.unlockSettingsUnlockTime
        val isUnlockPending = delayState.unlockSettingsUnlockTime > now
        val eligibility = DelayManager.checkUninstallEligibility(this)
        val configuredDelays = DelayManager.getConfiguredDelays(this)

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(12))
        }

        // 1. Animated 3-step mini-smartphone walkthrough
        content.addView(com.jo.selfcontrol.ultimate.ui.TutorialDemoView(this).apply {
            demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.UNINSTALL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        })

        // 2. Live status + 1-click primary action button
        var dialogRef: AlertDialog? = null
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(
                when {
                    isUnlocked || eligibility.first -> Color.parseColor("#0F2418")
                    isUnlockPending -> Color.parseColor("#2A1A05")
                    else -> Color.parseColor("#2A1215")
                }
            )
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }

            addView(TextView(this@MainActivity).apply {
                text = when {
                    isUnlocked -> "🔓 Settings & Uninstall are UNLOCKED"
                    isUnlockPending -> {
                        val rem = ((delayState.unlockSettingsUnlockTime - now) / 1000).toInt().coerceAtLeast(0)
                        "⏳ Unlock countdown running: ${formatTime(rem)}"
                    }
                    eligibility.first -> "✅ Ready to uninstall right now!"
                    else -> "🔒 Uninstall currently protected"
                }
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(
                    when {
                        isUnlocked || eligibility.first -> Color.parseColor("#4ADE80")
                        isUnlockPending -> Color.parseColor("#FFB74D")
                        else -> Color.parseColor("#F87171")
                    }
                )
            })

            addView(TextView(this@MainActivity).apply {
                text = when {
                    isUnlocked -> "Protection is unlocked. Tap below to open Android App Info and tap Uninstall."
                    isUnlockPending -> "Wait for the timer to finish, or cancel if you changed your mind."
                    eligibility.first -> "All rules are aligned and global delay is 0. Tap below to unlock and open Android's Uninstall page in 1 click."
                    else -> eligibility.second ?: "Align all custom rule timers to 'Global delay' and set global delay to 0 first."
                }
                textSize = 12.5f
                setTextColor(Color.parseColor("#E4E4E7"))
                setPadding(0, dp(4), 0, dp(10))
            })

            when {
                isUnlocked -> {
                    addView(Button(this@MainActivity).apply {
                        text = "Open App Info & Uninstall →"
                        isAllCaps = false
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#16A34A"))
                        setOnClickListener {
                            dialogRef?.dismiss()
                            openCustosAppDetailsSettings()
                        }
                    })
                    addView(Button(this@MainActivity).apply {
                        text = "Re-lock Settings"
                        isAllCaps = false
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#27272A"))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(6) }
                        setOnClickListener {
                            DelayManager.cancelSettingsUnlock(this@MainActivity)
                            refreshDelayUI()
                            dialogRef?.dismiss()
                        }
                    })
                }
                isUnlockPending -> {
                    addView(Button(this@MainActivity).apply {
                        text = "Cancel Unlock Request"
                        isAllCaps = false
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#DC2626"))
                        setOnClickListener {
                            DelayManager.cancelSettingsUnlock(this@MainActivity)
                            refreshDelayUI()
                            dialogRef?.dismiss()
                        }
                    })
                }
                eligibility.first -> {
                    addView(Button(this@MainActivity).apply {
                        text = "Unlock & Uninstall Now →"
                        isAllCaps = false
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#16A34A"))
                        setOnClickListener {
                            val res = DelayManager.requestSettingsUnlock(this@MainActivity)
                            refreshDelayUI()
                            if (res.first) {
                                dialogRef?.dismiss()
                                if (DelayManager.isSettingsUnlocked(this@MainActivity)) {
                                    openCustosAppDetailsSettings()
                                } else {
                                    Toast.makeText(this@MainActivity, "Unlock timer started!", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                Toast.makeText(this@MainActivity, res.second ?: "Unlock denied", Toast.LENGTH_LONG).show()
                            }
                        }
                    })
                }
                else -> {
                    addView(Button(this@MainActivity).apply {
                        text = "Set Global Delay →"
                        isAllCaps = false
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#27272A"))
                        setOnClickListener {
                            dialogRef?.dismiss()
                            showChangeDelayDialog()
                        }
                    })
                }
            }
        }
        content.addView(statusCard)

        // 3. Embedded Active Delays Overview right below!
        content.addView(TextView(this).apply {
            text = "📊 Active Delays Overview"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F4F4F5"))
            setPadding(0, dp(2), 0, dp(6))
        })

        for (item in configuredDelays) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = roundedBackground(Color.parseColor("#141417"))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }
            row.addView(TextView(this).apply {
                text = item.title
                textSize = 13f
                setTextColor(Color.parseColor("#E4E4E7"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                val dur = when {
                    item.description.isNotBlank() -> item.description
                    item.delaySeconds <= 0L -> "0m (Aligned)"
                    else -> DelayManager.formatDuration(item.delaySeconds)
                }
                text = dur
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (item.delaySeconds <= 0L) Color.parseColor("#4ADE80") else Color.parseColor("#FFB74D"))
            })
            content.addView(row)
        }

        scroll.addView(content)
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Uninstall & Active Delays")
            .setView(scroll)
            .setPositiveButton("Close", null)
            .create()
        dialogRef = dialog
        styleDialogForDarkTheme(dialog)
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun showDelaysOverviewDialog() {
        val configuredDelays = DelayManager.getConfiguredDelays(this)
        val maxDelaySec = configuredDelays.maxOfOrNull { it.delaySeconds }?.coerceAtLeast(1L) ?: 1L
        val eligibility = DelayManager.checkUninstallEligibility(this)

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        scroll.addView(content)

        // Subtitle explanation
        content.addView(TextView(this).apply {
            text = "Overview of all active and configured protection delays on this device (longest first):"
            textSize = 13f
            setTextColor(Color.parseColor("#A1A1AA"))
            setPadding(0, 0, 0, dp(14))
        })

        // Items list
        for (item in configuredDelays) {
            val itemRow = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = roundedBackground(Color.parseColor("#141417"))
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                layoutParams = lp
            }

            // Title & duration
            val infoRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )

                addView(TextView(this@MainActivity).apply {
                    text = item.title
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })

                addView(TextView(this@MainActivity).apply {
                    val durationStr = if (item.description.isNotBlank()) {
                        item.description
                    } else if (item.delaySeconds <= 0L) {
                        "0m (None)"
                    } else {
                        DelayManager.formatDuration(item.delaySeconds)
                    }
                    text = durationStr
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(if (item.delaySeconds == 0L) Color.parseColor("#4CAF50") else Color.parseColor("#F59E0B"))
                })
            }
            itemRow.addView(infoRow)

            // Minimalist horizontal bar
            val barContainer = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = roundedBackground(Color.parseColor("#EF4444"))
                val bLp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(8)
                ).apply { topMargin = dp(6) }
                layoutParams = bLp
            }

            val ratio = if (maxDelaySec > 0L && item.delaySeconds > 0L) {
                (item.delaySeconds.toFloat() / maxDelaySec.toFloat()).coerceIn(0.05f, 1f)
            } else 0f

            if (ratio > 0f) {
                val barFill = View(this).apply {
                    background = roundedBackground(
                        if (item.isGlobal) Color.parseColor("#0284C7") else Color.parseColor("#FF9800")
                    )
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, ratio)
                }
                barContainer.addView(barFill)
                if (ratio < 1f) {
                    val barEmpty = View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - ratio)
                    }
                    barContainer.addView(barEmpty)
                }
            } else {
                val zeroFill = View(this).apply {
                    background = roundedBackground(Color.parseColor("#4CAF50"))
                    layoutParams = LinearLayout.LayoutParams(dp(16), ViewGroup.LayoutParams.MATCH_PARENT)
                }
                barContainer.addView(zeroFill)
            }
            itemRow.addView(barContainer)
            content.addView(itemRow)
        }

        // Status Card at bottom
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = roundedBackground(
                if (eligibility.first) Color.parseColor("#0F2418") else Color.parseColor("#291D0A")
            )
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            layoutParams = lp

            addView(TextView(this@MainActivity).apply {
                text = if (eligibility.first) "🟢 Uninstall Status: Eligible" else "🔒 Uninstall Status: Locked"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (eligibility.first) Color.parseColor("#22C55E") else Color.parseColor("#FFB74D"))
            })

            addView(TextView(this@MainActivity).apply {
                text = if (eligibility.first) {
                    "All modules are aligned with the global delay and the global delay is set to 0. You can now request a settings unlock to uninstall the app."
                } else {
                    eligibility.second ?: "Conditions not met."
                }
                textSize = 12f
                setTextColor(Color.parseColor("#D4D4D8"))
                setPadding(0, dp(4), 0, 0)
            })
        }
        content.addView(statusCard)

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("📊 Delays Overview")
            .setView(scroll)
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showChangeDelayDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }

        val picker = NumberPicker(this).apply {
            minValue = 0
            maxValue = 1440
            value = DelayManager.loadState(this@MainActivity).globalDelaySeconds / 60
            wrapSelectorWheel = false
        }
        layout.addView(picker)
        layout.addView(TextView(this).apply {
            text = " minutes"
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(8), 0, 0, 0)
        })

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Set Global Protection Delay")
            .setView(layout)
            .setMessage("All configuration changes and uninstalls will require waiting this amount of time.")
            .setPositiveButton("Save") { _, _ ->
                val newSeconds = picker.value * 60
                val currentSeconds = DelayManager.loadState(this).globalDelaySeconds
                when {
                    newSeconds == currentSeconds -> {
                        Toast.makeText(this, "Delay unchanged.", Toast.LENGTH_SHORT).show()
                    }
                    newSeconds > currentSeconds -> {
                        // Increasing delay → immediate (stricter)
                        DelayManager.setGlobalDelay(this, newSeconds)
                        Toast.makeText(this, "Delay increased.", Toast.LENGTH_SHORT).show()
                    }
                    else -> {
                        // Decreasing delay → must wait (loosening control)
                        if (currentSeconds == 0 || DelayManager.isSettingsUnlocked(this)) {
                            DelayManager.setGlobalDelay(this, newSeconds)
                            Toast.makeText(this, "Delay updated.", Toast.LENGTH_SHORT).show()
                        } else {
                            DelayManager.requestDelayChange(this, newSeconds)
                            Toast.makeText(
                                this,
                                "Delay decrease will apply after the current waiting period.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showAddDelayScheduleRuleDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        fun addTimeRow(label: String, defaultHour: Int, defaultMinute: Int): Pair<NumberPicker, NumberPicker> {
            wrap.addView(TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
            })
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val h = NumberPicker(this).apply {
                minValue = 0
                maxValue = 23
                value = defaultHour
            }
            val m = NumberPicker(this).apply {
                minValue = 0
                maxValue = 59
                value = defaultMinute
            }
            row.addView(h)
            row.addView(TextView(this).apply {
                text = " : "
                setTextColor(Color.WHITE)
            })
            row.addView(m)
            wrap.addView(row)
            return h to m
        }

        val (startH, startM) = addTimeRow("Apply delay from", 17, 0)
        val (endH, endM) = addTimeRow("Until", 9, 0)

        val delayMinutesPicker = NumberPicker(this).apply {
            minValue = 0
            maxValue = 720
            value = 300
        }
        wrap.addView(TextView(this).apply {
            text = "Delay minutes during this window"
            setTextColor(Color.WHITE)
            setPadding(0, dp(8), 0, 0)
        })
        wrap.addView(delayMinutesPicker)

        val selectedDays = mutableSetOf<Int>()
        val dayLabels = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val dayChecked = BooleanArray(dayLabels.size) { true }
        selectedDays.addAll(0..6)

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Delay schedule days")
            .setMultiChoiceItems(dayLabels, dayChecked) { _, which, isChecked ->
                if (isChecked) selectedDays.add(which) else selectedDays.remove(which)
            }
            .setPositiveButton("Next") { _, _ ->
                if (selectedDays.isEmpty()) {
                    Toast.makeText(this, "Select at least one day", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                val innerDialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Add scheduled delay")
                    .setView(wrap)
                    .setPositiveButton("Save") { _, _ ->
                        val start = startH.value * 60 + startM.value
                        val end = endH.value * 60 + endM.value
                        if (start == end) {
                            Toast.makeText(this, "Start and end must differ.", Toast.LENGTH_SHORT).show()
                        } else {
                            DelayManager.addScheduleRule(
                                this,
                                start,
                                end,
                                delayMinutesPicker.value * 60,
                                selectedDays.sorted()
                            )
                            Toast.makeText(this, "Scheduled delay rule added.", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .create()
                styleDialogForDarkTheme(innerDialog)
                innerDialog.show()
            }
            .setNegativeButton("Cancel", null)
            .create().also { styleDialogForDarkTheme(it); it.show() }
    }

    // ──────────────────────────────────────
    //  In-App Config Editor 
    // ──────────────────────────────────────

    private fun showAddAppDialog() {
        val apps = getInstalledLaunchableApps(forceRefresh = true)
        if (apps.isEmpty()) {
            Toast.makeText(this, "No apps detected.", Toast.LENGTH_SHORT).show()
            return
        }
        var selectedIdx = 0

        val listView = buildAppRadioListView(apps) { idx -> selectedIdx = idx }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Select App to Limit")
            .setView(listView)
            .setPositiveButton("Next") { _, _ ->
                showEditAppDialog(apps[selectedIdx].packageName)
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showEditAppDialog(pkg: String) {
        val activeConfig = ConfigManager.loadConfig(this)
        val activeLimit = activeConfig.limits.find { it.packageName == pkg }

        // If there is a pending edit for this app, pre-fill with the pending values so user sees their pending change
        val pendingInfo = DelayManager.getPendingAppLimit(this, pkg)
        val existingLimit = if (pendingInfo != null && !pendingInfo.second) pendingInfo.first else activeLimit

        val mins = existingLimit?.maxMinutesPerDay ?: 30
        val existingSession = existingLimit?.session
        val initialSessionMin = (existingSession?.sessionDurationSec ?: 300) / 60
        val initialCooldownMin = (existingSession?.cooldownSec ?: 3600) / 60
        val initialMaxSessions = existingSession?.maxSessionsPerDay ?: 5

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }

        // ── Daily quota ──────────────────────────────
        root.addView(TextView(this).apply {
            text = "Daily quota"
            textSize = 14f
            setTextColor(Color.parseColor("#A1A1AA"))
            setPadding(0, 0, 0, dp(4))
        })
        val dailyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dailyPicker = NumberPicker(this).apply {
            minValue = 0
            maxValue = 1440
            value = mins
            wrapSelectorWheel = false
        }
        dailyRow.addView(dailyPicker)
        dailyRow.addView(TextView(this).apply {
            text = " mins/day"
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(8), 0, 0, 0)
        })
        root.addView(dailyRow)

        // ── Session limit (optional) ─────────────────
        val sessionToggle = CheckBox(this).apply {
            text = "Session limit (Discord/NoTube style)"
            setTextColor(Color.WHITE)
            isChecked = existingSession != null
            setPadding(0, dp(20), 0, dp(4))
        }
        root.addView(sessionToggle)

        root.addView(TextView(this).apply {
            text = "Each app open = one session. After session duration → cooldown. Lower priority than curfew + daily quota."
            textSize = 12f
            setTextColor(Color.parseColor("#888888"))
            setPadding(0, 0, 0, dp(8))
        })

        val sessionFields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (existingSession != null) View.VISIBLE else View.GONE
        }
        val durationPicker = NumberPicker(this).apply { minValue = 1; maxValue = 180; value = initialSessionMin; wrapSelectorWheel = false }
        val cooldownPicker = NumberPicker(this).apply { minValue = 1; maxValue = 1440; value = initialCooldownMin; wrapSelectorWheel = false }
        val maxSessionsPicker = NumberPicker(this).apply { minValue = 1; maxValue = 100; value = initialMaxSessions; wrapSelectorWheel = false }
        sessionFields.addView(buildSessionRow("Session duration:", durationPicker, "min"))
        sessionFields.addView(buildSessionRow("Cooldown:", cooldownPicker, "min"))
        sessionFields.addView(buildSessionRow("Max sessions/day:", maxSessionsPicker, ""))
        root.addView(sessionFields)
        sessionToggle.setOnCheckedChangeListener { _, checked ->
            sessionFields.visibility = if (checked) View.VISIBLE else View.GONE
        }

        // ── Allowed hours window ────────────────
        val hasCustomHours = existingLimit != null && !existingLimit.allDay
        val hoursToggle = CheckBox(this).apply {
            text = "Restrict allowed hours"
            setTextColor(Color.WHITE)
            isChecked = hasCustomHours
            setPadding(0, dp(8), 0, dp(4))
        }
        root.addView(hoursToggle)

        val initStartMin = existingLimit?.allowedHoursStart ?: 8 * 60
        val initEndMin = existingLimit?.allowedHoursEnd ?: 22 * 60
        val allowStartH = NumberPicker(this).apply { minValue = 0; maxValue = 23; value = (initStartMin / 60).coerceIn(0, 23); wrapSelectorWheel = true }
        val allowStartM = NumberPicker(this).apply { minValue = 0; maxValue = 59; value = (initStartMin % 60).coerceIn(0, 59); wrapSelectorWheel = true }
        val allowEndH = NumberPicker(this).apply { minValue = 0; maxValue = 23; value = (initEndMin / 60).coerceIn(0, 23); wrapSelectorWheel = true }
        val allowEndM = NumberPicker(this).apply { minValue = 0; maxValue = 59; value = (initEndMin % 60).coerceIn(0, 59); wrapSelectorWheel = true }

        val hoursFields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (hasCustomHours) View.VISIBLE else View.GONE
            addView(TextView(this@MainActivity).apply {
                text = "App is only usable during this window:"
                textSize = 12f
                setTextColor(Color.parseColor("#888888"))
                setPadding(0, dp(2), 0, dp(4))
            })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply { text = "From "; setTextColor(Color.parseColor("#F4F4F5")) })
                addView(allowStartH)
                addView(TextView(this@MainActivity).apply { text = ":"; setTextColor(Color.parseColor("#F4F4F5")); setPadding(dp(2), 0, dp(2), 0) })
                addView(allowStartM)
                addView(TextView(this@MainActivity).apply { text = "  To "; setTextColor(Color.parseColor("#F4F4F5")) })
                addView(allowEndH)
                addView(TextView(this@MainActivity).apply { text = ":"; setTextColor(Color.parseColor("#F4F4F5")); setPadding(dp(2), 0, dp(2), 0) })
                addView(allowEndM)
            })
        }
        root.addView(hoursFields)
        hoursToggle.setOnCheckedChangeListener { _, checked ->
            hoursFields.visibility = if (checked) View.VISIBLE else View.GONE
        }

        // ── Per-rule protection timer ────────────────
        var protectionDelaySec = existingLimit?.protectionDelaySec
        root.addView(buildProtectionTimerRow(protectionDelaySec, activeLimit?.protectionDelaySec) { protectionDelaySec = it })
        root.addView(TextView(this).apply {
            text = "Overrides the global delay for this app only. A huge value makes this limit " +
                "practically impossible to loosen on impulse."
            textSize = 12f
            setTextColor(Color.parseColor("#888888"))
            setPadding(0, 0, 0, dp(8))
        })

        val scroll = ScrollView(this).apply { addView(root) }

        val builder = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Set Limit for ${getAppName(pkg)}")
            .setView(scroll)
            .setPositiveButton("Save") { _, _ ->
                val newMins = dailyPicker.value
                val session = if (sessionToggle.isChecked) {
                    ConfigManager.SessionConfig(
                        sessionDurationSec = durationPicker.value * 60,
                        cooldownSec = cooldownPicker.value * 60,
                        maxSessionsPerDay = maxSessionsPicker.value
                    )
                } else null

                if (BuildConfig.PERMANENT_APP_LIMITS && activeLimit != null) {
                    if (newMins > activeLimit.maxMinutesPerDay) {
                        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("Increase restricted")
                            .setMessage(
                                "On this build, app limits are permanent. Only reducing the daily quota is allowed from the device.\n\n" +
                                "To increase the quota, use this ADB command:\n" +
                                "adb shell am broadcast -p com.custos.studio.app -a com.custos.studio.app.SET_APP_LIMIT --es pkg \"$pkg\" --ei minutes $newMins"
                            )
                            .setPositiveButton("OK", null)
                            .create().also { styleDialogForDarkTheme(it); it.show() }
                        return@setPositiveButton
                    }
                    if (activeLimit.session != null && session == null) {
                        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("Session restricted")
                            .setMessage(
                                "On this build, you cannot disable an active session limit from the device.\n\n" +
                                "To modify or remove this rule, use ADB."
                            )
                            .setPositiveButton("OK", null)
                            .create().also { styleDialogForDarkTheme(it); it.show() }
                        return@setPositiveButton
                    }
                    if (activeLimit.session != null && session != null) {
                        val relaxed = session.sessionDurationSec > activeLimit.session.sessionDurationSec ||
                                session.cooldownSec < activeLimit.session.cooldownSec ||
                                session.maxSessionsPerDay > activeLimit.session.maxSessionsPerDay
                        if (relaxed) {
                            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setTitle("Relaxation restricted")
                                .setMessage(
                                    "On this build, you cannot relax the session limit (longer duration, shorter cooldown, or more sessions) from the device.\n\n" +
                                    "To relax this rule, use ADB."
                                )
                                .setPositiveButton("OK", null)
                                .create().also { styleDialogForDarkTheme(it); it.show() }
                            return@setPositiveButton
                        }
                    }
                }

                val useAllDay = !hoursToggle.isChecked
                val startMinutes = if (useAllDay) 0 else allowStartH.value * 60 + allowStartM.value
                val endMinutes = if (useAllDay) 24 * 60 else allowEndH.value * 60 + allowEndM.value

                val newLimit = ConfigManager.AppLimit(
                    packageName = pkg,
                    maxMinutesPerDay = newMins,
                    maxSecondsPerDay = newMins * 60,
                    allowedDays = existingLimit?.allowedDays ?: listOf(0,1,2,3,4,5,6),
                    allowedHoursStart = startMinutes,
                    allowedHoursEnd = endMinutes,
                    allDay = useAllDay,
                    session = session,
                    protectionDelaySec = protectionDelaySec,
                    channelBlocks = existingLimit?.channelBlocks ?: emptyList()
                )

                val globalDelay = DelayManager.getCurrentEffectiveDelaySeconds(this)
                val requirement = ConfigManager.requiredDeferForAppLimit(activeLimit, newLimit, globalDelay)
                val unlockApplies = !requirement.fromExplicitTimer && DelayManager.isSettingsUnlocked(this)
                val mustDefer = requirement.mustDefer && !unlockApplies

                if (!mustDefer) {
                    val cur = ConfigManager.loadConfig(this)
                    val updatedLimits = cur.limits.filter { it.packageName != pkg }.toMutableList()
                    updatedLimits.add(newLimit)
                    ConfigManager.saveConfig(this, cur.copy(limits = updatedLimits))
                    DelayManager.cancelAppLimitUpdate(this, pkg)
                    refreshDashboard()
                    Toast.makeText(this, "Limit updated for ${getAppName(pkg)}.", Toast.LENGTH_SHORT).show()
                } else {
                    DelayManager.requestAppLimitUpdate(
                        this,
                        pkg,
                        newLimit,
                        describeSingleAppChange(activeLimit, newLimit),
                        overrideDelaySeconds = requirement.seconds
                    )
                    val scope = if (requirement.fromExplicitTimer) "rule timer" else "global delay"
                    Toast.makeText(
                        this,
                        "Change queued for ${formatLongDuration(requirement.seconds)} ($scope — ${requirement.reason}).",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            .setNegativeButton("Cancel", null)

        if (existingLimit != null || activeLimit != null) {
            if (BuildConfig.PERMANENT_APP_LIMITS) {
                builder.setNeutralButton("🔒 Delete via ADB") { _, _ ->
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Protected deletion")
                        .setMessage(
                            "On this build, app limits are permanent and cannot be deleted from the device.\n\n" +
                            "To delete this limit, connect the phone via ADB and run:\n\n" +
                            "adb shell am broadcast -p com.custos.studio.app -a com.custos.studio.app.REMOVE_APP_LIMIT --es pkg \"$pkg\""
                        )
                        .setPositiveButton("OK", null)
                        .create().also { styleDialogForDarkTheme(it); it.show() }
                }
            } else {
                builder.setNeutralButton("Delete timer") { _, _ ->
                    val globalDelay = DelayManager.getCurrentEffectiveDelaySeconds(this)
                    val requirement = ConfigManager.requiredDeferForAppLimit(activeLimit, null, globalDelay)
                    val unlockApplies = !requirement.fromExplicitTimer && DelayManager.isSettingsUnlocked(this)
                    val mustDefer = requirement.mustDefer && !unlockApplies

                    if (!mustDefer) {
                        val cur = ConfigManager.loadConfig(this)
                        val updatedLimits = cur.limits.filter { it.packageName != pkg }
                        ConfigManager.saveConfig(this, cur.copy(limits = updatedLimits))
                        DelayManager.cancelAppLimitUpdate(this, pkg)
                        refreshDashboard()
                        Toast.makeText(this, "Limit deleted for ${getAppName(pkg)}.", Toast.LENGTH_SHORT).show()
                    } else {
                        DelayManager.requestAppLimitDelete(
                            this,
                            pkg,
                            "Delete limit: ${getAppName(pkg)}",
                            overrideDelaySeconds = requirement.seconds
                        )
                        val scope = if (requirement.fromExplicitTimer) "rule timer" else "global delay"
                        Toast.makeText(
                            this,
                            "Deletion queued for ${formatLongDuration(requirement.seconds)} ($scope — ${requirement.reason}).",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }

        val dialog = builder.create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun buildSessionRow(label: String, picker: NumberPicker, suffix: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 14f
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(picker)
            if (suffix.isNotEmpty()) {
                addView(TextView(this@MainActivity).apply {
                    text = " $suffix"
                    textSize = 14f
                    setTextColor(Color.WHITE)
                    setPadding(dp(4), 0, 0, 0)
                })
            }
        }
    }

    private fun saveConfigWithDelay(newConfig: ConfigManager.Config) {
        val old = loadEditableConfig()

        if (BuildConfig.PERMANENT_CURFEW && newConfig.periodBlocks.size < old.periodBlocks.size) {
            Toast.makeText(this, "Curfew deletion is restricted on this build.", Toast.LENGTH_SHORT).show()
            return
        }

        // Use the EFFECTIVE delay, not the base one. The old gate tested globalDelaySeconds > 0,
        // so with a base delay of 0 every relaxation slipped through instantly even while a
        // "Scheduled Delay Rule" was active — the rule only ever influenced executeAt.
        val globalDelay = DelayManager.getCurrentEffectiveDelaySeconds(this)
        val requirement = ConfigManager.requiredDefer(old, newConfig, globalDelay)

        // A rule's own protection timer outranks the global delay *and* the settings unlock —
        // that is what "priority over the general timer" means. A 30-day curfew must not be
        // defusable through a 1h unlock. Rules without an explicit timer keep the old behaviour.
        val unlockApplies = !requirement.fromExplicitTimer && DelayManager.isSettingsUnlocked(this)
        val mustDefer = requirement.mustDefer && !unlockApplies

        if (!mustDefer) {
            ConfigManager.saveConfig(this, newConfig)
            Toast.makeText(this, "Config updated.", Toast.LENGTH_SHORT).show()
        } else {
            DelayManager.requestConfigUpdate(
                this,
                ConfigManager.configToJsonString(newConfig),
                describeConfigChange(old, newConfig),
                overrideDelaySeconds = requirement.seconds
            )
            val scope = if (requirement.fromExplicitTimer) "rule timer" else "global delay"
            Toast.makeText(
                this,
                "Change queued for ${formatLongDuration(requirement.seconds)} " +
                    "($scope — ${requirement.reason}).",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun refreshPeriodBlocksUI() {
        periodBlocksContainer.removeAllViews()
        val cfg = ConfigManager.loadConfig(this)
        val activeSigs = cfg.periodBlocks.map { it.scheduleSignature() }.toSet()

        val pendingUpdates = DelayManager.loadState(this).requestedConfigUpdates
            .filter { it.executeAt > System.currentTimeMillis() }

        val pendingNewRules = mutableListOf<Pair<ConfigManager.PeriodBlockRule, DelayManager.PendingConfigUpdate>>()
        for (update in pendingUpdates) {
            if (update.targetType == "CURFEW" && !update.isDelete && update.payloadJson.isNotEmpty() && update.targetKey !in activeSigs) {
                val rule = runCatching { ConfigManager.parsePeriodBlockRule(JSONObject(update.payloadJson)) }.getOrNull()
                if (rule != null && rule.scheduleSignature() !in activeSigs && pendingNewRules.none { it.first.scheduleSignature() == rule.scheduleSignature() }) {
                    pendingNewRules.add(rule to update)
                }
            } else if (update.targetType == "FULL_CONFIG" && update.newLimitsJson.isNotEmpty()) {
                val fullCfg = ConfigManager.fromJsonString(update.newLimitsJson)
                fullCfg?.periodBlocks?.forEach { pendingRule ->
                    if (pendingRule.scheduleSignature() !in activeSigs && pendingNewRules.none { it.first.scheduleSignature() == pendingRule.scheduleSignature() }) {
                        pendingNewRules.add(pendingRule to update)
                    }
                }
            }
        }

        val totalRules = cfg.periodBlocks.size + pendingNewRules.size
        if (totalRules == 0) {
            curfewCircle.setSummaryText("No curfew")
            periodBlocksContainer.addView(TextView(this).apply {
                text = "No curfew rules."
                textSize = 14f
                setTextColor(Color.parseColor("#888888"))
                setPadding(dp(8), dp(8), dp(8), dp(8))
            })
            return
        }

        val cal = Calendar.getInstance()
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK) - 1
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val isNowActive = cfg.periodBlocks.any { rule ->
            dayOfWeek in rule.allowedDays && ConfigManager.isInBlockedWindow(nowMin, rule.blockedStartMinutes, rule.blockedEndMinutes)
        }

        if (isNowActive) {
            curfewCircle.setSummaryText("Active now", Color.parseColor("#E53935"))
        } else if (pendingNewRules.isNotEmpty()) {
            curfewCircle.setSummaryText("${cfg.periodBlocks.size} active · ${pendingNewRules.size} pending", Color.parseColor("#E65100"))
        } else {
            val r = cfg.periodBlocks[0]
            val start = "%02d:%02d".format(r.blockedStartMinutes / 60, r.blockedStartMinutes % 60)
            val end = "%02d:%02d".format(r.blockedEndMinutes / 60, r.blockedEndMinutes % 60)
            if (cfg.periodBlocks.size == 1) {
                curfewCircle.setSummaryText("$start - $end")
            } else {
                curfewCircle.setSummaryText("${cfg.periodBlocks.size} rules · $start")
            }
        }

        cfg.periodBlocks.forEachIndexed { index, rule ->
            periodBlocksContainer.addView(buildPeriodRuleRow(rule, index))
        }

        pendingNewRules.forEach { (rule, update) ->
            periodBlocksContainer.addView(buildPendingNewPeriodRuleRow(rule, update))
        }
    }

    private fun buildPendingNewPeriodRuleRow(
        rule: ConfigManager.PeriodBlockRule,
        update: DelayManager.PendingConfigUpdate
    ): LinearLayout {
        val start = "%02d:%02d".format(
            rule.blockedStartMinutes / 60,
            rule.blockedStartMinutes % 60
        )
        val end = "%02d:%02d".format(
            rule.blockedEndMinutes / 60,
            rule.blockedEndMinutes % 60
        )
        val names = rule.packages.joinToString(", ") { getAppName(it) }
        val days = formatDays(rule.allowedDays)
        val rem = ((update.executeAt - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = roundedBackground(Color.parseColor("#FFF3E0"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }

            addView(TextView(this@MainActivity).apply {
                text = "⏳ Pending curfew addition (${formatTime(rem)})"
                setTextColor(Color.parseColor("#E65100"))
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, 0, 0, dp(4))
            })

            addView(TextView(this@MainActivity).apply {
                text = "$days\n$start -> $end\n$names"
                textSize = 14f
                setTextColor(Color.parseColor("#F4F4F5"))
            })

            rule.protectionDelaySec?.let { sec ->
                addView(TextView(this@MainActivity).apply {
                    text = "🔒 Protection configured: ${formatLongDuration(sec)}"
                    textSize = 12f
                    setTextColor(Color.parseColor("#555555"))
                    setPadding(0, dp(2), 0, 0)
                })
            }

            val buttonRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }

            buttonRow.addView(Button(this@MainActivity).apply {
                text = "Cancel addition"
                setTextColor(Color.WHITE)
                background = roundedBackground(Color.parseColor("#D32F2F"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                setOnClickListener {
                    DelayManager.cancelConfigUpdate(this@MainActivity, update.id)
                    Toast.makeText(this@MainActivity, "Pending curfew addition cancelled.", Toast.LENGTH_SHORT).show()
                    refreshPeriodBlocksUI()
                    refreshDashboard()
                }
            })
            addView(buttonRow)
        }
    }

    private fun buildPeriodRuleRow(
        rule: ConfigManager.PeriodBlockRule,
        index: Int
    ): LinearLayout {
        val start = "%02d:%02d".format(
            rule.blockedStartMinutes / 60,
            rule.blockedStartMinutes % 60
        )
        val end = "%02d:%02d".format(
            rule.blockedEndMinutes / 60,
            rule.blockedEndMinutes % 60
        )
        val names = rule.packages.joinToString(", ") { getAppName(it) }
        val days = formatDays(rule.allowedDays)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = roundedBackground(Color.parseColor("#141417"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            addView(TextView(this@MainActivity).apply {
                text = "$days\n$start -> $end\n$names"
                textSize = 14f
                setTextColor(Color.parseColor("#F4F4F5"))
            })
            if (BuildConfig.PERMANENT_CURFEW) {
                addView(TextView(this@MainActivity).apply {
                    text = "🔒 Permanent (ADB removal only)"
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.parseColor("#7B1FA2"))
                })
            } else {
                rule.protectionDelaySec?.let { sec ->
                    addView(TextView(this@MainActivity).apply {
                        text = "🔒 Protected — ${formatLongDuration(sec)} to change"
                        textSize = 12f
                        setTextColor(Color.parseColor("#F4F4F5"))
                    })
                }
            }

            val pendingUpdates = DelayManager.loadState(this@MainActivity).requestedConfigUpdates
            val pendingCurfewUpdate = pendingUpdates.find {
                it.targetType == "CURFEW" && it.targetKey == rule.scheduleSignature()
            }
            if (pendingCurfewUpdate != null) {
                if (pendingCurfewUpdate.isDelete) {
                    val rem = ((pendingCurfewUpdate.executeAt - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)
                    addView(TextView(this@MainActivity).apply {
                        text = "⏳ Pending curfew deletion (${formatTime(rem)})"
                        setTextColor(Color.parseColor("#D32F2F"))
                        textSize = 12f
                        typeface = Typeface.DEFAULT_BOLD
                        setPadding(0, dp(4), 0, 0)
                    })
                } else {
                    val pendingRule = runCatching { ConfigManager.parsePeriodBlockRule(JSONObject(pendingCurfewUpdate.payloadJson)) }.getOrNull()
                    if (pendingRule != null) {
                        val pStart = "%02d:%02d".format(pendingRule.blockedStartMinutes / 60, pendingRule.blockedStartMinutes % 60)
                        val pEnd = "%02d:%02d".format(pendingRule.blockedEndMinutes / 60, pendingRule.blockedEndMinutes % 60)
                        val pDays = formatDays(pendingRule.allowedDays)
                        val rem = ((pendingCurfewUpdate.executeAt - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)
                        val changes = mutableListOf<String>()
                        if (pendingRule.packages.toSet() != rule.packages.toSet()) {
                            changes.add("${pendingRule.packages.size} app(s)")
                        }
                        if (pStart != start || pEnd != end) changes.add("$pStart -> $pEnd")
                        if (pDays != days) changes.add(pDays)
                        if (pendingRule.protectionDelaySec != rule.protectionDelaySec) {
                            val pSec = pendingRule.protectionDelaySec?.let { formatLongDuration(it) } ?: "Global"
                            changes.add("delay: $pSec")
                        }
                        if (changes.isNotEmpty()) {
                            addView(TextView(this@MainActivity).apply {
                                text = "⏳ Pending: ${changes.joinToString(" · ")} (${formatTime(rem)})"
                                setTextColor(Color.parseColor("#E65100"))
                                textSize = 12f
                                typeface = Typeface.DEFAULT_BOLD
                                setPadding(0, dp(4), 0, 0)
                            })
                        }
                    }
                }
            }
            val buttonRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            if (BuildConfig.PERMANENT_CURFEW) {
                buttonRow.addView(Button(this@MainActivity).apply {
                    text = "🔒 Delete via ADB"
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.parseColor("#7B1FA2"))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    setOnClickListener {
                        val apps = rule.packages.joinToString(", ") { getAppName(it) }
                        AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("Permanent curfew")
                            .setMessage(
                                "On this build, curfew rules are permanent and cannot be deleted or modified from the device.\n\n" +
                                "Rule: $apps ($start -> $end)\n\n" +
                                "To delete it via ADB, connect your phone to a PC and run:\n\n" +
                                "adb shell am broadcast -p com.custos.studio.app -a com.custos.studio.app.REMOVE_CURFEW --ei index $index"
                            )
                            .setPositiveButton("OK", null)
                            .create().also { styleDialogForDarkTheme(it); it.show() }
                    }
                })
            } else {
                buttonRow.addView(Button(this@MainActivity).apply {
                    text = "Edit"
                    isAllCaps = false
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.parseColor("#27272A"))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(4)
                    }
                    setOnClickListener { showEditCurfewRuleDialog(index, rule) }
                })
                if (pendingCurfewUpdate != null && pendingCurfewUpdate.isDelete) {
                    buttonRow.addView(Button(this@MainActivity).apply {
                        text = "Cancel deletion"
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#2E7D32"))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginStart = dp(4)
                        }
                        setOnClickListener {
                            DelayManager.cancelConfigUpdate(this@MainActivity, pendingCurfewUpdate.id)
                            Toast.makeText(this@MainActivity, "Deletion cancelled.", Toast.LENGTH_SHORT).show()
                            refreshPeriodBlocksUI()
                            refreshDashboard()
                            refreshDelayUI()
                        }
                    })
                } else {
                    buttonRow.addView(Button(this@MainActivity).apply {
                        text = "Delete"
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#D32F2F"))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginStart = dp(4)
                        }
                        setOnClickListener {
                            if (BuildConfig.PERMANENT_CURFEW) {
                                Toast.makeText(this@MainActivity, "Curfew deletion is restricted on this build.", Toast.LENGTH_SHORT).show()
                                return@setOnClickListener
                            }
                            val cur = ConfigManager.loadConfig(this@MainActivity)
                            val targetSig = rule.scheduleSignature()
                            val newList = cur.periodBlocks.filterIndexed { i, r ->
                                !(i == index && r.scheduleSignature() == targetSig)
                            }.let { filtered ->
                                if (filtered.size == cur.periodBlocks.size) {
                                    cur.periodBlocks.filter { it.scheduleSignature() != targetSig }
                                } else filtered
                            }
                            val globalDelay = DelayManager.getCurrentEffectiveDelaySeconds(this@MainActivity)
                            val requirement = ConfigManager.requiredDefer(
                                ConfigManager.Config(emptyList(), cur.periodBlocks, emptyList()),
                                ConfigManager.Config(emptyList(), newList, emptyList()),
                                globalDelay
                            )
                            val unlockApplies = !requirement.fromExplicitTimer && DelayManager.isSettingsUnlocked(this@MainActivity)
                            val mustDefer = requirement.mustDefer && !unlockApplies
                            val appsSummary = rule.packages.take(2).joinToString(", ") { getAppName(it) }

                            if (!mustDefer) {
                                ConfigManager.saveConfig(this@MainActivity, cur.copy(periodBlocks = newList))
                                DelayManager.cancelCurfewUpdate(this@MainActivity, targetSig)
                                refreshPeriodBlocksUI()
                                refreshDashboard()
                                refreshDelayUI()
                                Toast.makeText(this@MainActivity, "Curfew deleted.", Toast.LENGTH_SHORT).show()
                            } else {
                                DelayManager.requestCurfewDelete(
                                    this@MainActivity,
                                    targetSig,
                                    "Delete curfew ($appsSummary)",
                                    overrideDelaySeconds = requirement.seconds
                                )
                                refreshPeriodBlocksUI()
                                refreshDashboard()
                                refreshDelayUI()
                                val scope = if (requirement.fromExplicitTimer) "rule timer" else "global delay"
                                Toast.makeText(
                                    this@MainActivity,
                                    "Deletion queued for ${formatLongDuration(requirement.seconds)} ($scope — ${requirement.reason}).",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    })
                }
            }
            addView(buttonRow)
        }
    }

    private fun showAddCurfewRuleDialog() {
        val apps = getInstalledLaunchableApps(forceRefresh = true)
        val selected = mutableSetOf<String>()

        val listView = buildAppCheckListView(apps, selected)

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Apps for this curfew")
            .setView(listView)
            .setPositiveButton("Next") { _, _ ->
                if (selected.isEmpty()) {
                    Toast.makeText(this, "Select at least one app", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                showCurfewHoursDialog(selected.toList())
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showEditCurfewRuleDialog(index: Int, existingRule: ConfigManager.PeriodBlockRule) {
        val apps = getInstalledLaunchableApps(forceRefresh = true)
        val selected = mutableSetOf<String>()

        val listView = buildAppCheckListView(apps, selected, preChecked = existingRule.packages.toSet())

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Edit curfew apps")
            .setView(listView)
            .setPositiveButton("Next") { _, _ ->
                if (selected.isEmpty()) {
                    Toast.makeText(this, "Select at least one app", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                showCurfewHoursDialog(
                    packages = selected.toList(),
                    editIndex = index,
                    existingStartH = existingRule.blockedStartMinutes / 60,
                    existingStartM = existingRule.blockedStartMinutes % 60,
                    existingEndH = existingRule.blockedEndMinutes / 60,
                    existingEndM = existingRule.blockedEndMinutes % 60,
                    existingDays = existingRule.allowedDays.toSet(),
                    existingMute = existingRule.muteNotifications,
                    existingProtectionDelaySec = existingRule.protectionDelaySec
                )
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showCurfewHoursDialog(
        packages: List<String>,
        editIndex: Int = -1,
        existingStartH: Int = 22, existingStartM: Int = 0,
        existingEndH: Int = 7, existingEndM: Int = 0,
        existingDays: Set<Int> = (0..6).toSet(),
        existingMute: Boolean = false,
        existingProtectionDelaySec: Int? = null
    ) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val selectedDays = mutableSetOf<Int>()
        val dayLabels = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val dayChecked = BooleanArray(dayLabels.size) { it in existingDays }
        selectedDays.addAll(existingDays)

        wrap.addView(Button(this).apply {
            text = "Select days"
            setTextColor(Color.WHITE)
            background = roundedBackground(Color.parseColor("#27272A"))
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Curfew days")
                    .setMultiChoiceItems(dayLabels, dayChecked) { _, which, isChecked ->
                        dayChecked[which] = isChecked
                        if (isChecked) selectedDays.add(which) else selectedDays.remove(which)
                    }
                    .setPositiveButton("OK", null)
                    .create().also { styleDialogForDarkTheme(it); it.show() }
            }
        })

        val daysHint = if (existingDays.size == 7) "All days selected." else "${formatDays(existingDays.sorted())} selected."
        wrap.addView(TextView(this).apply {
            text = daysHint
            setTextColor(Color.parseColor("#A1A1AA"))
            textSize = 12f
            setPadding(0, dp(4), 0, dp(8))
        })

        fun addRow(label: String, defH: Int, defM: Int): Pair<NumberPicker, NumberPicker> {
            wrap.addView(TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
            })
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val h = NumberPicker(this).apply {
                minValue = 0
                maxValue = 23
                value = defH
                setFormatter { String.format(java.util.Locale.US, "%02d", it) }
            }
            val m = NumberPicker(this).apply {
                minValue = 0
                maxValue = 59
                value = defM
                setFormatter { String.format(java.util.Locale.US, "%02d", it) }
            }
            row.addView(h)
            row.addView(TextView(this).apply {
                text = " : "
                setTextColor(Color.WHITE)
            })
            row.addView(m)
            wrap.addView(row)
            return h to m
        }

        val (startH, startM) = addRow("Block from (24h)", existingStartH, existingStartM)
        val (endH, endM) = addRow("Until (next day if earlier, e.g. 07:00)", existingEndH, existingEndM)

        var protectionDelaySec = existingProtectionDelaySec
        wrap.addView(buildProtectionTimerRow(protectionDelaySec) { protectionDelaySec = it })
        wrap.addView(TextView(this).apply {
            text = "Set a huge timer here to make this curfew practically permanent."
            textSize = 12f
            setTextColor(Color.parseColor("#888888"))
            setPadding(0, 0, 0, dp(8))
        })

        val dialogTitle = if (editIndex >= 0) "Edit curfew hours" else "Curfew hours"
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(dialogTitle)
            .setView(wrap)
            .setPositiveButton("Save") { _, _ ->
                val startMin = startH.value * 60 + startM.value
                val endMin = endH.value * 60 + endM.value
                if (startMin == endMin) {
                    Toast.makeText(this, "Start and end must differ.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (selectedDays.isEmpty()) {
                    Toast.makeText(this, "Select at least one day", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (BuildConfig.PERMANENT_CURFEW && editIndex >= 0) {
                    Toast.makeText(this, "Curfew editing is restricted on this build.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val cur = ConfigManager.loadConfig(this)
                val newRule = ConfigManager.PeriodBlockRule(
                    packages = packages,
                    blockedStartMinutes = startMin,
                    blockedEndMinutes = endMin,
                    allowedDays = selectedDays.sorted(),
                    muteNotifications = true,
                    protectionDelaySec = protectionDelaySec
                )
                if (editIndex in cur.periodBlocks.indices) {
                    val oldRule = cur.periodBlocks[editIndex]
                    val newList = cur.periodBlocks.toMutableList().also { it[editIndex] = newRule }
                    val globalDelay = DelayManager.getCurrentEffectiveDelaySeconds(this)
                    val requirement = ConfigManager.requiredDefer(
                        ConfigManager.Config(emptyList(), cur.periodBlocks, emptyList()),
                        ConfigManager.Config(emptyList(), newList, emptyList()),
                        globalDelay
                    )
                    val unlockApplies = !requirement.fromExplicitTimer && DelayManager.isSettingsUnlocked(this)
                    val mustDefer = requirement.mustDefer && !unlockApplies
                    if (!mustDefer) {
                        ConfigManager.saveConfig(this, cur.copy(periodBlocks = newList))
                        DelayManager.cancelCurfewUpdate(this, oldRule.scheduleSignature())
                        refreshPeriodBlocksUI()
                        refreshDashboard()
                        refreshDelayUI()
                        Toast.makeText(this, "Curfew updated.", Toast.LENGTH_SHORT).show()
                    } else {
                        val appsSummary = newRule.packages.take(2).joinToString(", ") { getAppName(it) }
                        val desc = if (oldRule.protectionDelaySec != newRule.protectionDelaySec) {
                            val target = newRule.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                            "Protection timer: Curfew (→ $target)"
                        } else {
                            "Edit curfew ($appsSummary)"
                        }
                        DelayManager.requestCurfewUpdate(
                            this,
                            oldRule.scheduleSignature(),
                            newRule,
                            desc,
                            overrideDelaySeconds = requirement.seconds
                        )
                        refreshPeriodBlocksUI()
                        refreshDashboard()
                        refreshDelayUI()
                        val scope = if (requirement.fromExplicitTimer) "rule timer" else "global delay"
                        Toast.makeText(
                            this,
                            "Change queued for ${formatLongDuration(requirement.seconds)} ($scope — ${requirement.reason}).",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } else {
                    ConfigManager.saveConfig(this, cur.copy(periodBlocks = cur.periodBlocks + newRule))
                    refreshPeriodBlocksUI()
                    refreshDashboard()
                    refreshDelayUI()
                    Toast.makeText(this, "Curfew added.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    // ──────────────────────────────────────
    //  Whitelist (Zero-Trust)
    // ──────────────────────────────────────

    private fun refreshInstallBlocksUI(force: Boolean = false) {
        val state = WhitelistManager.loadState(this)
        val allowedCount = state.allowedPackages.size
        val pendingCount = state.pendingRequests.size
        val now = System.currentTimeMillis()
        val isPendingDisable = state.enabled && state.pendingDisableExecuteAt > now

        if (!state.enabled) {
            installBlocklistCircle.setSummaryText("Disabled · Free access")
        } else if (isPendingDisable) {
            val remainSec = ((state.pendingDisableExecuteAt - now) / 1000).toInt().coerceAtLeast(0)
            installBlocklistCircle.setSummaryText("Disabling in ${formatTime(remainSec)}")
        } else if (pendingCount > 0) {
            installBlocklistCircle.setSummaryText("$allowedCount allowed · $pendingCount pending")
        } else {
            installBlocklistCircle.setSummaryText("$allowedCount allowed apps")
        }

        if (::requestWhitelistAppButton.isInitialized) {
            val reqSec = WhitelistManager.getEffectiveQuarantineDelaySeconds(this)
            val reqHours = WhitelistManager.getEffectiveQuarantineDelayHours(this)
            val reqTag = when {
                reqSec <= 0L -> "instant"
                reqSec >= 3600L -> "${reqHours}h"
                else -> "${reqSec / 60}m"
            }
            requestWhitelistAppButton.text = "+ Request an app ($reqTag)"
        }

        // Performance critical: do NOT build 400+ UI views if user is not looking inside this circle
        if (::zoomCanvas.isInitialized && zoomCanvas.zoomedCircle != installBlocklistCircle) {
            return
        }

        val installedSet = getCachedInstalledPackages()
        val displayAllowed = state.allowedPackages
            .filter { installedSet.isEmpty() || it in installedSet }
            .filterNot { WhitelistManager.isGuarded(this, it) }
            .toSet()

        val currentSecond = System.currentTimeMillis() / 1000
        val isPendingDelay = state.pendingDelayExecuteAt > now
        val needTimeRefresh = (pendingCount > 0 && (currentSecond - lastPendingUpdateSecond >= 30)) ||
            ((isPendingDisable || isPendingDelay) && (currentSecond - lastPendingUpdateSecond >= 1))
        val stateChanged = state.enabled != lastRenderedEnabled ||
            displayAllowed != lastRenderedAllowed ||
            state.pendingRequests != lastRenderedPending ||
            state.quarantineDelayHours != lastRenderedDelayHours ||
            state.useGlobalDelay != lastRenderedUseGlobal ||
            state.pendingDelayExecuteAt != lastRenderedPendingDelayAt ||
            state.pendingDisableExecuteAt != lastRenderedPendingDisableAt

        if (!force && !stateChanged && !needTimeRefresh) {
            return
        }

        lastRenderedEnabled = state.enabled
        lastRenderedAllowed = displayAllowed
        lastRenderedPending = state.pendingRequests
        lastRenderedDelayHours = state.quarantineDelayHours
        lastRenderedUseGlobal = state.useGlobalDelay
        lastRenderedPendingDelayAt = state.pendingDelayExecuteAt
        lastRenderedPendingDisableAt = state.pendingDisableExecuteAt
        lastPendingUpdateSecond = currentSecond

        installBlocksContainer.removeAllViews()

        // Toggle Whitelist (Active / Inactive / Pending Deactivation)
        val cardBg = when {
            isPendingDisable -> Color.parseColor("#291D0A")
            state.enabled -> Color.parseColor("#0F2418")
            else -> Color.parseColor("#2A1215")
        }

        val toggleCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = roundedBackground(cardBg)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }

            val infoLayout = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

                addView(TextView(this@MainActivity).apply {
                    text = when {
                        isPendingDisable -> "⏳ Whitelist (Deactivation scheduled)"
                        state.enabled -> "🛡️ Whitelist ACTIVE (Zero-Trust)"
                        else -> "🔓 Whitelist INACTIVE"
                    }
                    setTextColor(when {
                        isPendingDisable -> Color.parseColor("#F59E0B")
                        state.enabled -> Color.parseColor("#4CAF50")
                        else -> Color.parseColor("#E57373")
                    })
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                })
                addView(TextView(this@MainActivity).apply {
                    text = when {
                        isPendingDisable -> {
                            val remainSec = ((state.pendingDisableExecuteAt - now) / 1000).toInt().coerceAtLeast(0)
                            "Disabling in ${formatTime(remainSec)}. Protection stays active until then."
                        }
                        state.enabled -> "Only approved apps can be opened."
                        else -> "All apps are freely accessible (permissive mode)."
                    }
                    setTextColor(if (isPendingDisable) Color.parseColor("#FFE082") else Color.parseColor("#90A4AE"))
                    textSize = 12f
                    setPadding(0, dp(2), dp(8), 0)
                })
            }
            addView(infoLayout)

            if (!BuildConfig.WHITELIST_ADB_ONLY) {
                val toggleBtn = Button(this@MainActivity).apply {
                    text = when {
                        isPendingDisable -> "Cancel"
                        state.enabled -> "Disable"
                        else -> "Enable"
                    }
                    textSize = 12f
                    setTextColor(Color.WHITE)
                    background = roundedBackground(when {
                        isPendingDisable -> Color.parseColor("#5D4037")
                        state.enabled -> Color.parseColor("#C62828")
                        else -> Color.parseColor("#2E7D32")
                    })
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    setOnClickListener {
                        if (isPendingDisable) {
                            WhitelistManager.cancelPendingDisable(this@MainActivity)
                            Toast.makeText(this@MainActivity, "Deactivation cancelled: Whitelist remains active", Toast.LENGTH_SHORT).show()
                            refreshInstallBlocksUI(force = true)
                            refreshDelayUI()
                        } else if (state.enabled) {
                            val delaySec = WhitelistManager.getEffectiveQuarantineDelaySeconds(this@MainActivity)
                            if (DelayManager.isSettingsUnlocked(this@MainActivity) || delaySec <= 0L) {
                                AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                    .setTitle("Disable Whitelist?")
                                    .setMessage("All apps will become freely accessible and visible again on this device.")
                                    .setPositiveButton("Disable immediately") { _, _ ->
                                        WhitelistManager.setWhitelistEnabled(this@MainActivity, false)
                                        Toast.makeText(this@MainActivity, "Whitelist disabled", Toast.LENGTH_SHORT).show()
                                        refreshInstallBlocksUI(force = true)
                                        refreshDelayUI()
                                    }
                                    .setNegativeButton("Cancel", null)
                                    .show()
                            } else {
                                val delayText = DelayManager.formatDuration(delaySec)
                                AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                    .setTitle("Request deactivation?")
                                    .setMessage(
                                        "Deactivation is protected by your anti-impulse delay ($delayText).\n\n" +
                                        "During this period, the Whitelist remains ACTIVE and continues blocking unauthorized apps.\n\n" +
                                        "Once the delay expires, the Whitelist will automatically be disabled. You can cancel anytime."
                                    )
                                    .setPositiveButton("Confirm ($delayText)") { _, _ ->
                                        val (_, msg) = WhitelistManager.requestDisableWhitelist(this@MainActivity)
                                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                                        refreshInstallBlocksUI(force = true)
                                        refreshDelayUI()
                                    }
                                    .setNegativeButton("Cancel", null)
                                    .show()
                            }
                        } else {
                            WhitelistManager.setWhitelistEnabled(this@MainActivity, true)
                            Toast.makeText(this@MainActivity, "Whitelist enabled (Zero-Trust)", Toast.LENGTH_SHORT).show()
                            refreshInstallBlocksUI(force = true)
                            refreshDelayUI()
                        }
                    }
                }
                addView(toggleBtn)
            }
        }
        installBlocksContainer.addView(toggleCard)

        // 0. Quarantine Delay Configuration
        val effectiveHours = WhitelistManager.getEffectiveQuarantineDelayHours(this)
        val delayDesc = when {
            state.useGlobalDelay -> "${effectiveHours}h (Aligned with global delay)"
            effectiveHours == 0 -> "0h (instant)"
            else -> "${effectiveHours}h"
        }

        val delayCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBackground(Color.parseColor("#141417"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }

            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )

                val txt = TextView(this@MainActivity).apply {
                    text = "⏱️ Quarantine delay: $delayDesc"
                    setTextColor(Color.parseColor("#E0E6ED"))
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                addView(txt)

                val editBtn = Button(this@MainActivity).apply {
                    text = "Edit"
                    textSize = 12f
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.parseColor("#EF4444"))
                    setPadding(dp(12), dp(4), dp(12), dp(4))
                    setOnClickListener { showChangeWhitelistDelayDialog() }
                }
                addView(editBtn)
            }
            addView(row)

            if (state.pendingDelayExecuteAt > now && state.pendingDelayHours != null) {
                val remainSec = ((state.pendingDelayExecuteAt - now) / 1000).toInt()
                val targetText = if (state.pendingDelayUseGlobal) "Aligned with global delay" else "${state.pendingDelayHours}h"
                val pendingRow = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(8), 0, 0)
                    addView(TextView(this@MainActivity).apply {
                        text = "⏳ Reducing to $targetText in ${formatTime(remainSec)}"
                        setTextColor(Color.parseColor("#F59E0B"))
                        textSize = 12f
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    addView(Button(this@MainActivity).apply {
                        text = "Cancel"
                        textSize = 11f
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#C62828"))
                        setPadding(dp(8), dp(2), dp(8), dp(2))
                        setOnClickListener {
                            WhitelistManager.cancelPendingDelayChange(this@MainActivity)
                            Toast.makeText(this@MainActivity, "Change cancelled", Toast.LENGTH_SHORT).show()
                            refreshInstallBlocksUI(force = true)
                            refreshDelayUI()
                        }
                    })
                }
                addView(pendingRow)
            }
        }
        installBlocksContainer.addView(delayCard)

        // 1. Quarantine (Pending Requests)
        if (state.pendingRequests.isNotEmpty()) {
            installBlocksContainer.addView(TextView(this).apply {
                text = "⏳ In Quarantine ($pendingCount)"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#E65100"))
                setPadding(dp(8), dp(8), dp(8), dp(4))
            })

            for (req in state.pendingRequests) {
                val remainMs = req.availableAt - now
                if (remainMs <= 0L) continue
                val remainHours = remainMs / 3600_000L
                val remainMins = (remainMs % 3600_000L) / 60_000L
                val timeStr = if (remainHours > 0) "${remainHours}h ${remainMins}m" else "${remainMins}m"
                val appLabel = getAppName(req.packageName)

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = roundedBackground(Color.parseColor("#141417"))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }

                    val icon = getAppIcon(req.packageName)
                    val iconView = ImageView(this@MainActivity).apply {
                        setImageDrawable(icon)
                        layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(8) }
                    }
                    addView(iconView)

                    val textLayout = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        addView(TextView(this@MainActivity).apply {
                            text = appLabel
                            textSize = 14f
                            typeface = Typeface.DEFAULT_BOLD
                            setTextColor(Color.parseColor("#F4F4F5"))
                        })
                        addView(TextView(this@MainActivity).apply {
                            text = "Unlocks in $timeStr"
                            textSize = 12f
                            setTextColor(Color.parseColor("#E65100"))
                        })
                    }
                    addView(textLayout)

                    addView(Button(this@MainActivity).apply {
                        text = "Cancel"
                        textSize = 11f
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#C62828"))
                        setOnClickListener {
                            WhitelistManager.cancelPendingRequest(this@MainActivity, req.packageName)
                            Toast.makeText(this@MainActivity, "Request cancelled", Toast.LENGTH_SHORT).show()
                            refreshInstallBlocksUI()
                        }
                    })
                }
                installBlocksContainer.addView(row)
            }
        }

        // 2. Allowed Apps (Whitelist)
        installBlocksContainer.addView(TextView(this).apply {
            text = "✅ Allowed Apps ($allowedCount)"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F4F4F5"))
            setPadding(dp(8), dp(10), dp(8), dp(4))
        })

        val sortedList = displayAllowed.sortedBy { pkg ->
            getAppName(pkg).lowercase()
        }

        for (pkg in sortedList) {
            val appLabel = getAppName(pkg)
            val icon = getAppIcon(pkg)

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = roundedBackground(Color.parseColor("#1C1C21"))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }

                val iconView = ImageView(this@MainActivity).apply {
                    setImageDrawable(icon)
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10) }
                }
                addView(iconView)

                val textLayout = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(this@MainActivity).apply {
                        text = appLabel
                        textSize = 14f
                        typeface = Typeface.DEFAULT_BOLD
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setTextColor(Color.parseColor("#F4F4F5"))
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = pkg
                        textSize = 11f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setTextColor(Color.parseColor("#A1A1AA"))
                    })
                }
                addView(textLayout)

                if (pkg != packageName) {
                    addView(Button(this@MainActivity).apply {
                        text = "Block"
                        textSize = 12f
                        isAllCaps = false
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#DC2626"))
                        minWidth = dp(64)
                        minimumWidth = dp(64)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            dp(36)
                        ).apply { marginStart = dp(8) }
                        setOnClickListener {
                            showConfirmRemoveFromWhitelistDialog(pkg, appLabel)
                        }
                    })
                }
            }
            installBlocksContainer.addView(row)
        }
    }

    private fun showRequestWhitelistAppDialog() {
        if (BuildConfig.WHITELIST_ADB_ONLY) {
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Restricted addition")
                .setMessage("On this build, adding allowed apps is administered exclusively via ADB.\n\nAsk the administrator to approve this app from their computer.")
                .setPositiveButton("Got it", null)
                .show()
            return
        }

        val state = WhitelistManager.loadState(this)
        val hiddenPackages = WhitelistManager.loadHiddenState(this)
        val pm = packageManager
        val candidates = try {
            pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)
                .filter { app ->
                    val isHiddenByUs = app.packageName in hiddenPackages
                    val isLaunchable = pm.getLaunchIntentForPackage(app.packageName) != null
                    !WhitelistManager.isGuarded(this, app.packageName) &&
                        app.packageName != packageName &&
                        app.packageName !in state.allowedPackages &&
                        (isHiddenByUs || isLaunchable)
                }
                .sortedWith(
                    compareByDescending<ApplicationInfo> { it.packageName in hiddenPackages }
                        .thenBy { getAppName(it.packageName).lowercase() }
                )
        } catch (e: Exception) {
            emptyList()
        }

        val items = mutableListOf<String>()
        val packageMap = mutableListOf<String>()

        items.add("✏️ Enter a package name...")
        packageMap.add("")

        for (app in candidates) {
            val label = getAppName(app.packageName)
            val prefix = if (app.packageName in hiddenPackages) "⚡ Recently installed / Blocked: " else ""
            items.add("$prefix$label (${app.packageName})")
            packageMap.add(app.packageName)
        }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Request an app")
            .setItems(items.toTypedArray()) { _, which ->
                if (which == 0) {
                    showCustomPackageInputDialog()
                } else {
                    val pkg = packageMap[which]
                    confirmRequestAddition(pkg, getAppName(pkg))
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showCustomPackageInputDialog() {
        val input = EditText(this).apply {
            hint = "com.example.app"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#888888"))
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(8))
            addView(input)
        }
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Exact package name")
            .setView(wrap)
            .setPositiveButton("Next") { _, _ ->
                val pkg = input.text.toString().trim()
                if (pkg.isNotEmpty()) {
                    confirmRequestAddition(pkg, getAppName(pkg))
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun confirmRequestAddition(pkg: String, label: String) {
        if (BuildConfig.WHITELIST_ADB_ONLY) {
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Unauthorized app")
                .setMessage(
                    "\"$label\" ($pkg) is blocked and hidden.\n\n" +
                    "On this build, app additions are administered exclusively via ADB.\n\n" +
                    "To allow it, connect your device via ADB and run:\n\n" +
                    "adb shell am broadcast -p com.custos.studio.app -a com.custos.studio.app.REQUEST_WHITELIST_APP --es pkg \"$pkg\" --el delaySec 0"
                )
                .setPositiveButton("Got it", null)
                .create().also { styleDialogForDarkTheme(it); it.show() }
            return
        }

        val delaySec = WhitelistManager.getEffectiveQuarantineDelaySeconds(this)
        val delayHours = WhitelistManager.getEffectiveQuarantineDelayHours(this)
        val delayText = if (delaySec >= 3600) "${delayHours} hour(s)" else "${delaySec / 60} minute(s)"
        val unlockTime = System.currentTimeMillis() + delaySec * 1000L
        val unlockDateStr = java.text.SimpleDateFormat("MMM d, yyyy 'at' HH:mm", java.util.Locale.US).format(java.util.Date(unlockTime))

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Place in quarantine?")
            .setMessage(
                "\"$label\" will be placed in a $delayText quarantine.\n\n" +
                    "During this period, it remains completely blocked and hidden.\n" +
                    "It will automatically join the Whitelist on $unlockDateStr."
            )
            .setPositiveButton("Confirm ($delayText)") { _, _ ->
                val ok = WhitelistManager.requestAppAddition(this, pkg, delaySec)
                if (ok) {
                    Toast.makeText(this, "\"$label\" placed in quarantine ($delayText)", Toast.LENGTH_LONG).show()
                    refreshInstallBlocksUI(force = true)
                    refreshDelayUI()
                } else {
                    Toast.makeText(this, "App is already whitelisted or pending", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showChangeWhitelistDelayDialog() {
        val globalDelaySec = DelayManager.getCurrentEffectiveDelaySeconds(this)
        val globalDelayHours = (globalDelaySec / 3600).coerceAtLeast(1)
        val globalDesc = if (globalDelaySec >= 3600) "${globalDelayHours}h" else "${globalDelaySec / 60}m"
        val options = arrayOf(
            "Dedicated delay: 12 hours",
            "Dedicated delay: 24 hours (Default)",
            "Dedicated delay: 48 hours",
            "Dedicated delay: 72 hours",
            "Custom dedicated delay...",
            "🔗 Align with global delay ($globalDesc)"
        )

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Whitelist Quarantine Delay")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> applyWhitelistDelayChange(12, false)
                    1 -> applyWhitelistDelayChange(24, false)
                    2 -> applyWhitelistDelayChange(48, false)
                    3 -> applyWhitelistDelayChange(72, false)
                    4 -> showCustomWhitelistDelayDialog()
                    5 -> applyWhitelistDelayChange(globalDelayHours, true)
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun applyWhitelistDelayChange(hours: Int, useGlobal: Boolean) {
        val result = WhitelistManager.setQuarantineDelay(this, hours, useGlobal)
        Toast.makeText(this, result, Toast.LENGTH_LONG).show()
        refreshInstallBlocksUI(force = true)
        refreshDelayUI()
    }

    private fun showCustomWhitelistDelayDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }

        val picker = NumberPicker(this).apply {
            minValue = 0
            maxValue = 720
            value = WhitelistManager.getEffectiveQuarantineDelayHours(this@MainActivity).coerceAtLeast(0)
            wrapSelectorWheel = false
        }
        layout.addView(picker)

        layout.addView(TextView(this).apply {
            text = " hour(s)"
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(8), 0, 0, 0)
        })

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Custom delay (hours)")
            .setView(layout)
            .setPositiveButton("Confirm") { _, _ ->
                applyWhitelistDelayChange(picker.value, false)
            }
            .setNegativeButton("Back") { _, _ -> showChangeWhitelistDelayDialog() }
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showConfirmRemoveFromWhitelistDialog(pkg: String, label: String) {
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Block \"$label\"?")
            .setMessage(
                "The app will be immediately removed from the Whitelist.\n\n" +
                    "It will be hidden from the launcher and blocked right away."
            )
            .setPositiveButton("Block immediately") { _, _ ->
                WhitelistManager.removePackageFromWhitelist(this, pkg)
                Toast.makeText(this, "\"$label\" has been blocked", Toast.LENGTH_SHORT).show()
                refreshInstallBlocksUI(force = true)
                refreshDelayUI()
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    // ── CSV import ──────────────────────────────────────

    private fun launchCsvPicker() {
        // Providers report CSV as text/csv, text/comma-separated-values, text/plain or
        // application/octet-stream depending on the source — filtering would hide real files.
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, REQ_IMPORT_CSV)
        } catch (e: Exception) {
            Toast.makeText(this, "No file picker available: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_IMPORT_CSV || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val text = try {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        } catch (e: Exception) {
            Log.e(TAG, "CSV read failed: ${e.message}")
            null
        }
        if (text.isNullOrBlank()) {
            Toast.makeText(this, "Could not read that file.", Toast.LENGTH_LONG).show()
            return
        }
        confirmCsvImport(text)
    }

    private fun confirmCsvImport(text: String) {
        val result = InstallBlockManager.parseCsv(text)
        if (result.entries.isEmpty()) {
            val hint = if (result.rejected.isEmpty()) {
                "The file is empty."
            } else {
                "${result.rejected.size} line(s) rejected. Expected columns: group,package"
            }
            Toast.makeText(this, "No valid row found. $hint", Toast.LENGTH_LONG).show()
            return
        }

        val perGroup = result.entries.groupBy({ it.first }, { it.second })
            .entries.sortedBy { it.key }
            .joinToString("\n") { "  • ${it.key}: ${it.value.distinct().size} package(s)" }
        val rejectedNote = if (result.rejected.isEmpty()) "" else
            "\n\n${result.rejected.size} line(s) ignored (not a package name):\n" +
                result.rejected.take(5).joinToString("\n") { "  ✗ $it" } +
                if (result.rejected.size > 5) "\n  …" else ""

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Import ${result.packageCount} package(s)?")
            .setMessage(
                "$perGroup$rejectedNote\n\n" +
                    "Merge is add-only: existing groups gain packages, nothing is removed and no " +
                    "timer changes. That makes it a hardening, so it applies immediately."
            )
            .setPositiveButton("Import") { _, _ ->
                val cur = loadEditableConfig()
                saveConfigWithDelay(InstallBlockManager.mergeIntoConfig(cur, result))
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun loadEditableConfig(): ConfigManager.Config {
        return DelayManager.getEffectiveEditableConfig(this)
    }

    private fun describeConfigChange(old: ConfigManager.Config, newConfig: ConfigManager.Config): String {
        // App limits changes
        val oldLimits = old.limits.associateBy { it.packageName }
        val newLimits = newConfig.limits.associateBy { it.packageName }
        val allPkgs = (oldLimits.keys + newLimits.keys).toSortedSet()
        for (pkg in allPkgs) {
            val o = oldLimits[pkg]
            val n = newLimits[pkg]
            val name = getAppName(pkg)
            if (o == null && n != null) return "Add limit: $name"
            if (o != null && n == null) return "Delete limit: $name"
            if (o != null && n != null && o != n) {
                if (o.protectionDelaySec != n.protectionDelaySec) {
                    val target = n.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                    return "Protection delay: $name (→ $target)"
                }
                if (o.maxMinutesPerDay != n.maxMinutesPerDay) {
                    return "Limit $name: ${o.maxMinutesPerDay}m → ${n.maxMinutesPerDay}m"
                }
                return "Edit limit: $name"
            }
        }

        // Curfews
        if (newConfig.periodBlocks.size > old.periodBlocks.size) return "New curfew"
        if (newConfig.periodBlocks.size < old.periodBlocks.size) return "Delete curfew"
        for (i in 0 until minOf(old.periodBlocks.size, newConfig.periodBlocks.size)) {
            val o = old.periodBlocks[i]
            val n = newConfig.periodBlocks[i]
            if (o != n) {
                val apps = n.packages.take(2).joinToString(", ") { getAppName(it) }
                if (o.protectionDelaySec != n.protectionDelaySec) {
                    val target = n.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                    return "Protection delay: Curfew (→ $target)"
                }
                return "Edit curfew ($apps)"
            }
        }

        // Install blocks
        val oldGroups = old.installBlocks.associateBy { it.name }
        val newGroups = newConfig.installBlocks.associateBy { it.name }
        for (g in newConfig.installBlocks) {
            val og = oldGroups[g.name]
            if (og == null) return "Add blocker: ${g.name}"
            if (og != g) {
                if (og.protectionDelaySec != g.protectionDelaySec) {
                    val target = g.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                    return "Protection delay: ${g.name} (→ $target)"
                }
                return "Edit blocker: ${g.name}"
            }
        }
        for (og in old.installBlocks) {
            if (newGroups[og.name] == null) return "Delete blocker: ${og.name}"
        }

        val diffLines = describeConfigDiff(old, newConfig)
        val meaningful = diffLines.firstOrNull { it.trim().startsWith("•") || it.trim().startsWith("[") }
        if (meaningful != null) return meaningful.trim().removePrefix("•").removePrefix("  •").trim()

        return "Config update"
    }

    private fun describeConfigDiff(current: ConfigManager.Config, pending: ConfigManager.Config): List<String> {
        val lines = mutableListOf<String>()

        // App Limits diff
        val oldLimits = current.limits.associateBy { it.packageName }
        val newLimits = pending.limits.associateBy { it.packageName }
        val allPkgs = (oldLimits.keys + newLimits.keys).toSortedSet()
        val limitChanges = mutableListOf<String>()
        for (pkg in allPkgs) {
            val old = oldLimits[pkg]
            val new = newLimits[pkg]
            val name = getAppName(pkg)
            when {
                old == null && new != null -> {
                    limitChanges.add("  • [NEW] $name: ${new.maxMinutesPerDay}m/day")
                    new.session?.let { limitChanges.add("    ↳ session: ${it.sessionDurationSec/60}m, cooldown ${it.cooldownSec/60}m, max ${it.maxSessionsPerDay}/day") }
                    new.protectionDelaySec?.let { limitChanges.add("    ↳ protection delay: ${DelayManager.formatDuration(it.toLong())}") }
                }
                old != null && new == null ->
                    limitChanges.add("  • [DELETED] $name")
                old != null && new != null -> {
                    if (old.maxMinutesPerDay != new.maxMinutesPerDay) {
                        limitChanges.add("  • $name: ${old.maxMinutesPerDay}m/day → ${new.maxMinutesPerDay}m/day")
                    }
                    val sessionDesc = describeSessionDiff(name, old.session, new.session)
                    if (sessionDesc != null) limitChanges.add(sessionDesc)

                    if (old.protectionDelaySec != new.protectionDelaySec) {
                        val oldProt = old.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                        val newProt = new.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                        limitChanges.add("  • $name protection delay: $oldProt → $newProt")
                    }
                }
            }
        }
        if (limitChanges.isNotEmpty()) {
            lines.add("App limits:")
            lines.addAll(limitChanges)
        }

        // Curfew Rules diff
        val oldRules = current.periodBlocks
        val newRules = pending.periodBlocks
        val curfewChanges = mutableListOf<String>()

        // Check for modified rules at same indices
        for (i in 0 until minOf(oldRules.size, newRules.size)) {
            val o = oldRules[i]
            val n = newRules[i]
            if (o != n) {
                val apps = n.packages.joinToString(", ") { getAppName(it) }
                val start = "%02d:%02d".format(n.blockedStartMinutes / 60, n.blockedStartMinutes % 60)
                val end = "%02d:%02d".format(n.blockedEndMinutes / 60, n.blockedEndMinutes % 60)
                val changes = mutableListOf<String>()
                if (o.blockedStartMinutes != n.blockedStartMinutes || o.blockedEndMinutes != n.blockedEndMinutes) {
                    val oldStart = "%02d:%02d".format(o.blockedStartMinutes / 60, o.blockedStartMinutes % 60)
                    val oldEnd = "%02d:%02d".format(o.blockedEndMinutes / 60, o.blockedEndMinutes % 60)
                    changes.add("hours: $oldStart-$oldEnd → $start-$end")
                }
                if (o.allowedDays != n.allowedDays) {
                    changes.add("days: ${formatDays(o.allowedDays)} → ${formatDays(n.allowedDays)}")
                }
                if (o.packages != n.packages) {
                    changes.add("apps: $apps")
                }
                if (o.protectionDelaySec != n.protectionDelaySec) {
                    val oldProt = o.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                    val newProt = n.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                    changes.add("delay: $oldProt → $newProt")
                }
                val detail = if (changes.isNotEmpty()) changes.joinToString(", ") else "$start→$end (${formatDays(n.allowedDays)})"
                curfewChanges.add("  • [EDITED] Curfew ($apps): $detail")
            }
        }
        // Added rules
        if (newRules.size > oldRules.size) {
            for (i in oldRules.size until newRules.size) {
                val r = newRules[i]
                val apps = r.packages.joinToString(", ") { getAppName(it) }
                val start = "%02d:%02d".format(r.blockedStartMinutes / 60, r.blockedStartMinutes % 60)
                val end = "%02d:%02d".format(r.blockedEndMinutes / 60, r.blockedEndMinutes % 60)
                curfewChanges.add("  • [NEW] Curfew $apps $start→$end (${formatDays(r.allowedDays)})")
            }
        }
        // Removed rules
        if (newRules.size < oldRules.size) {
            for (i in newRules.size until oldRules.size) {
                val r = oldRules[i]
                val apps = r.packages.joinToString(", ") { getAppName(it) }
                curfewChanges.add("  • [DELETED] Curfew $apps")
            }
        }

        if (curfewChanges.isNotEmpty()) {
            lines.add("Curfews:")
            lines.addAll(curfewChanges)
        }

        // Install Blocks diff
        val oldGroups = current.installBlocks.associateBy { it.name }
        val newGroups = pending.installBlocks.associateBy { it.name }
        val allGroupNames = (oldGroups.keys + newGroups.keys).toSortedSet()
        val installChanges = mutableListOf<String>()

        for (name in allGroupNames) {
            val oldG = oldGroups[name]
            val newG = newGroups[name]
            when {
                oldG == null && newG != null -> {
                    installChanges.add("  • [NEW] Blocker $name (${newG.packages.size} apps)")
                }
                oldG != null && newG == null -> {
                    installChanges.add("  • [DELETED] Blocker $name")
                }
                oldG != null && newG != null -> {
                    val changes = mutableListOf<String>()
                    if (oldG.packages != newG.packages) {
                        val added = newG.packages - oldG.packages.toSet()
                        val removed = oldG.packages - newG.packages.toSet()
                        if (added.isNotEmpty()) changes.add("+${added.size} apps")
                        if (removed.isNotEmpty()) changes.add("-${removed.size} apps")
                    }
                    if (oldG.protectionDelaySec != newG.protectionDelaySec) {
                        val oldProt = oldG.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                        val newProt = newG.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                        changes.add("delay: $oldProt → $newProt")
                    }
                    if (changes.isNotEmpty()) {
                        installChanges.add("  • Blocker $name: ${changes.joinToString(", ")}")
                    }
                }
            }
        }

        if (installChanges.isNotEmpty()) {
            lines.add("Install blockers:")
            lines.addAll(installChanges)
        }

        return lines
    }

    private fun describeSessionDiff(
        appName: String,
        old: ConfigManager.SessionConfig?,
        new: ConfigManager.SessionConfig?
    ): String? {
        fun fmt(s: ConfigManager.SessionConfig) =
            "${s.sessionDurationSec/60}m / cooldown ${s.cooldownSec/60}m / max ${s.maxSessionsPerDay}/day"
        return when {
            old == null && new != null -> "  • $appName session: [NEW] ${fmt(new)}"
            old != null && new == null -> "  • $appName session: [REMOVED]"
            old != null && new != null && old != new -> "  • $appName session: ${fmt(old)} → ${fmt(new)}"
            else -> null
        }
    }

    private fun describeSingleAppDiff(old: ConfigManager.AppLimit?, new: ConfigManager.AppLimit): List<String> {
        val lines = mutableListOf<String>()
        val name = getAppName(new.packageName)
        if (old == null) {
            lines.add("  • [NEW] $name: ${new.maxMinutesPerDay}m/day")
            new.session?.let { lines.add("    ↳ session: ${it.sessionDurationSec/60}m, cooldown ${it.cooldownSec/60}m, max ${it.maxSessionsPerDay}/day") }
            new.protectionDelaySec?.let { lines.add("    ↳ protection delay: ${DelayManager.formatDuration(it.toLong())}") }
        } else {
            if (old.maxMinutesPerDay != new.maxMinutesPerDay) {
                lines.add("  • $name: ${old.maxMinutesPerDay}m/day → ${new.maxMinutesPerDay}m/day")
            }
            val sessionDesc = describeSessionDiff(name, old.session, new.session)
            if (sessionDesc != null) lines.add(sessionDesc)
            if (old.protectionDelaySec != new.protectionDelaySec) {
                val oldProt = old.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                val newProt = new.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
                lines.add("  • $name protection delay: $oldProt → $newProt")
            }
        }
        if (lines.isEmpty()) {
            lines.add("  • $name: no major change")
        }
        return lines
    }

    private fun describeSingleAppChange(old: ConfigManager.AppLimit?, new: ConfigManager.AppLimit): String {
        val name = getAppName(new.packageName)
        if (old == null) return "Add limit: $name"
        if (old.protectionDelaySec != new.protectionDelaySec) {
            val target = new.protectionDelaySec?.let { DelayManager.formatDuration(it.toLong()) } ?: "Global"
            return "Protection delay: $name (→ $target)"
        }
        if (old.maxMinutesPerDay != new.maxMinutesPerDay) {
            return "Limit $name: ${old.maxMinutesPerDay}m → ${new.maxMinutesPerDay}m"
        }
        return "Edit limit: $name"
    }

    private fun formatDays(days: List<Int>): String {
        val sorted = days.distinct().sorted()
        if (sorted.size == 7) return "Every day"
        val labels = mapOf(0 to "Sun", 1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat")
        return sorted.joinToString(", ") { labels[it] ?: it.toString() }
    }

    // ──────────────────────────────────────
    //  Dashboard refresh
    // ──────────────────────────────────────

    private fun refreshDashboard() {
        val usage = LimitService.getUsageData()
        val curConfig = ConfigManager.loadConfig(this)
        val configLimits = curConfig.limits.associateBy { it.packageName }
        val serviceLimits = LimitService.getLimits()
        val limits = if (configLimits.isNotEmpty()) configLimits else serviceLimits
        val blocked = LimitService.getBlockedApps()

        serviceStatusText.text = if (LimitService.isRunning)
            "Service Active — ${limits.size} app(s) monitored"
        else
            "Service starting..."

        val blockedCount = limits.keys.count { it in blocked }
        if (limits.isEmpty()) {
            appLimitsCircle.setSummaryText("No limits")
            dashboardContainer.removeAllViews()
            dashboardContainer.addView(TextView(this).apply {
                text = "No limits configured."
                textSize = 14f
                setTextColor(Color.parseColor("#888888"))
                setPadding(dp(8), dp(12), dp(8), dp(12))
            })
            return
        } else if (blockedCount > 0) {
            appLimitsCircle.setSummaryText("${limits.size} apps · $blockedCount blocked", Color.parseColor("#E53935"))
        } else {
            appLimitsCircle.setSummaryText("${limits.size} apps")
        }

        // Rebuild the rows whenever the set of monitored packages changes. Comparing by
        // childCount alone was buggy: an empty list leaves a "No limits configured."
        // placeholder (childCount == 1), so adding the FIRST app (limits.size == 1) matched
        // and the rebuild was skipped — the app only appeared once a second was added.
        val currentTags = (0 until dashboardContainer.childCount).mapNotNull {
            (dashboardContainer.getChildAt(it) as? LinearLayout)?.tag as? String
        }.toSet()
        if (currentTags != limits.keys) {
            dashboardContainer.removeAllViews()
            for ((pkg, limit) in limits) {
                dashboardContainer.addView(buildAppRow(pkg, limit))
            }
        }

        for (i in 0 until dashboardContainer.childCount) {
            val row = dashboardContainer.getChildAt(i) as? LinearLayout ?: continue
            val pkg = row.tag as? String ?: continue
            val limit = limits[pkg] ?: continue
            val usedSeconds = usage[pkg] ?: 0
            val maxSeconds = limit.maxSecondsPerDay
            val isBlocked = pkg in blocked

            val progressBar = row.findViewWithTag<ProgressBar>("progress_$pkg")
            val usageText = row.findViewWithTag<TextView>("usage_$pkg")
            val statusText = row.findViewWithTag<TextView>("status_$pkg")
            val sessionText = row.findViewWithTag<TextView>("session_$pkg")
            val delayBadge = row.findViewWithTag<TextView>("delay_$pkg")

            val pendingInfo = DelayManager.getPendingAppLimit(this, pkg)
            val pendingLimit = if (pendingInfo != null && !pendingInfo.second) pendingInfo.first else null
            val isDeletePending = pendingInfo?.second == true

            progressBar?.progress = if (maxSeconds > 0) ((usedSeconds * 100) / maxSeconds).coerceAtMost(100) else 0
            
            // Usage text with pending quota transition
            val baseUsage = "${formatTime(usedSeconds)} / ${formatTime(maxSeconds)}"
            if (pendingLimit != null && pendingLimit.maxSecondsPerDay != maxSeconds) {
                val pMins = pendingLimit.maxMinutesPerDay
                usageText?.text = "$baseUsage (⏳ → ${pMins}m)"
            } else {
                usageText?.text = baseUsage
            }

            if (isBlocked) {
                statusText?.text = "BLOCKED"
                statusText?.setTextColor(Color.parseColor("#FF5252"))
                statusText?.visibility = View.VISIBLE
            } else {
                statusText?.visibility = View.GONE
            }

            // Session text with pending session transition
            val sessionCfg = limit.session
            val pendingSession = pendingLimit?.session
            if (sessionText != null) {
                if (sessionCfg != null) {
                    val st = SessionManager.statusOf(this, pkg, sessionCfg, System.currentTimeMillis())
                    val baseSession = formatSessionStatus(st)
                    if (pendingLimit != null && pendingSession == null) {
                        sessionText.text = "$baseSession (⏳ → disabled)"
                        sessionText.visibility = View.VISIBLE
                    } else if (pendingSession != null && (pendingSession.sessionDurationSec != sessionCfg.sessionDurationSec || pendingSession.cooldownSec != sessionCfg.cooldownSec || pendingSession.maxSessionsPerDay != sessionCfg.maxSessionsPerDay)) {
                        sessionText.text = "$baseSession (⏳ → cooldown ${pendingSession.cooldownSec / 60}m)"
                        sessionText.visibility = View.VISIBLE
                    } else {
                        sessionText.text = baseSession
                        sessionText.visibility = View.VISIBLE
                    }
                } else if (pendingSession != null) {
                    sessionText.text = "⏳ Pending session: ${pendingSession.sessionDurationSec / 60}m/cooldown ${pendingSession.cooldownSec / 60}m"
                    sessionText.visibility = View.VISIBLE
                } else {
                    sessionText.visibility = View.GONE
                }
            }

            // Delay badge with transition
            if (delayBadge != null) {
                if (BuildConfig.PERMANENT_APP_LIMITS) {
                    val activeDelaySec = limit.protectionDelaySec
                    if (activeDelaySec != null && activeDelaySec > 0) {
                        delayBadge.text = "🔒 Permanent (${formatShortDuration(activeDelaySec)})"
                    } else {
                        delayBadge.text = "🔒 Permanent"
                    }
                    delayBadge.setTextColor(Color.parseColor("#7B1FA2"))
                } else if (isDeletePending) {
                    delayBadge.text = "⏳ Deletion pending"
                    delayBadge.setTextColor(Color.parseColor("#D32F2F"))
                } else {
                    val activeDelaySec = limit.protectionDelaySec
                    val pendingDelaySec = pendingLimit?.protectionDelaySec
                    if (activeDelaySec != null && activeDelaySec > 0) {
                        val activeStr = formatShortDuration(activeDelaySec)
                        if (pendingDelaySec != null && pendingDelaySec != activeDelaySec) {
                            val pendingStr = formatShortDuration(pendingDelaySec)
                            delayBadge.text = "🛡️ $activeStr (⏳ → $pendingStr)"
                            delayBadge.setTextColor(Color.parseColor("#E65100"))
                        } else {
                            delayBadge.text = "🛡️ $activeStr"
                            delayBadge.setTextColor(Color.parseColor("#2E7D32"))
                        }
                    } else {
                        val globalDelay = DelayManager.getCurrentEffectiveDelaySeconds(this)
                        val globalStr = if (globalDelay > 0) formatShortDuration(globalDelay) else "0s"
                        if (pendingDelaySec != null && pendingDelaySec > 0) {
                            val pendingStr = formatShortDuration(pendingDelaySec)
                            delayBadge.text = "🛡️ Global (⏳ → $pendingStr)"
                            delayBadge.setTextColor(Color.parseColor("#E65100"))
                        } else {
                            delayBadge.text = "🛡️ Global ($globalStr)"
                            delayBadge.setTextColor(Color.parseColor("#757575"))
                        }
                    }
                }
            }
        }
    }

    private fun formatSessionStatus(s: SessionManager.Status): String {
        return when (s.state) {
            SessionManager.Status.State.ACTIVE -> {
                val m = s.sessionRemainingSec / 60
                val sec = s.sessionRemainingSec % 60
                "▶ session ${m}m${"%02d".format(sec)}s left · ${s.sessionsUsed}/${s.maxSessionsPerDay} today"
            }
            SessionManager.Status.State.COOLDOWN -> {
                "⏸ cooldown until ${formatClockTime(s.cooldownEndsAtMs)} · ${s.sessionsUsed}/${s.maxSessionsPerDay} today"
            }
            SessionManager.Status.State.DAILY_EXHAUSTED -> {
                "✗ ${s.sessionsUsed}/${s.maxSessionsPerDay} sessions · resets at 00:00"
            }
            SessionManager.Status.State.READY -> {
                "○ ${s.sessionsUsed}/${s.maxSessionsPerDay} sessions today · ready"
            }
        }
    }

    private fun formatClockTime(epochMs: Long): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = epochMs }
        return "%02d:%02d".format(cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
    }

    private fun buildAppRow(pkg: String, limit: ConfigManager.AppLimit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(10), dp(8), dp(10))
            tag = pkg
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            background = roundedBackground(Color.parseColor("#141417"))
            setOnClickListener { showEditAppDialog(pkg) }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }

        val icon = ImageView(this).apply {
            val size = dp(40)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = dp(12)
            }
            setImageDrawable(getAppIcon(pkg))
        }
        row.addView(icon)

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val nameRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        nameRow.addView(TextView(this).apply {
            text = getAppName(pkg)
            textSize = 14f
            setTextColor(Color.parseColor("#F4F4F5"))
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        })

        nameRow.addView(TextView(this).apply {
            tag = "status_$pkg"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), 0, 0, 0)
            visibility = View.GONE
        })

        infoCol.addView(nameRow)

        infoCol.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            tag = "progress_$pkg"
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(8)
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(2)
            }
        })

        infoCol.addView(TextView(this).apply {
            tag = "usage_$pkg"
            textSize = 12f
            setTextColor(Color.parseColor("#F4F4F5"))
        })

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
            }
        }

        bottomRow.addView(TextView(this).apply {
            tag = "session_$pkg"
            textSize = 11f
            setTextColor(Color.parseColor("#F4F4F5"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            visibility = View.GONE
        })

        bottomRow.addView(TextView(this).apply {
            tag = "delay_$pkg"
            textSize = 11f
            setTextColor(Color.parseColor("#555555"))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.END
        })

        infoCol.addView(bottomRow)

        row.addView(infoCol)
        return row
    }

    private fun refreshNuclearStatus() {
        val state = LimitService.getNuclearState()
        if (state != null && state.active && !NuclearManager.isExpired(state)) {
            nuclearStatusContainer.visibility = View.VISIBLE
            nuclearSetupContainer.visibility = View.GONE

            val remaining = state.endTimestamp - System.currentTimeMillis()
            val remainSec = (remaining / 1000).toInt().coerceAtLeast(0)
            nuclearCircle.setSummaryText(formatTime(remainSec), Color.parseColor("#E53935"))
            nuclearCountdownText.text = "Time Remaining: ${formatTime(remainSec)}"

            val appNames = state.blockedPackages.joinToString("\n") { "  • ${getAppName(it)}" }
            nuclearBlockedListText.text = "Blocked Apps:\n$appNames"

            val existingCancelUi = nuclearStatusContainer.findViewWithTag<View>("nuclear_cancel_controls")
            if (existingCancelUi != null) {
                nuclearStatusContainer.removeView(existingCancelUi)
            }

            val controls = LinearLayout(this).apply {
                tag = "nuclear_cancel_controls"
                orientation = LinearLayout.VERTICAL
            }

            if (state.cancelExecuteAt > 0L) {
                val cancelRemainSec = ((state.cancelExecuteAt - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)
                controls.addView(TextView(this).apply {
                    text = "Cancel pending: ${formatTime(cancelRemainSec)}"
                    setTextColor(Color.parseColor("#F59E0B"))
                    setPadding(0, dp(4), 0, dp(6))
                })
                controls.addView(Button(this).apply {
                    text = "Keep Focus Mode"
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.parseColor("#27272A"))
                    setOnClickListener { LimitService.cancelPendingNuclearCancel() }
                })
            } else {
                controls.addView(Button(this).apply {
                    text = "Request Focus Cancel (Delayed)"
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.parseColor("#D32F2F"))
                    setOnClickListener {
                        LimitService.requestCancelNuclearMode()
                        Toast.makeText(
                            this@MainActivity,
                            "Cancel requested with current protection delay.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                })
            }
            nuclearStatusContainer.addView(controls)
        } else {
            nuclearCircle.setSummaryText("Inactive")
            nuclearStatusContainer.visibility = View.GONE
            nuclearSetupContainer.visibility = View.VISIBLE
        }
    }

    private fun showNuclearSetupDialog() {
        selectedNuclearApps.clear()

        val apps = getInstalledLaunchableApps(forceRefresh = true)
        val monitoredApps = loadEditableConfig().limits.map { it.packageName }.toSet()

        val listView = buildAppCheckListView(apps, selectedNuclearApps, preChecked = monitoredApps)

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Select Apps to Block")
            .setView(listView)
            .setPositiveButton("Next") { _, _ ->
                if (selectedNuclearApps.isEmpty()) {
                    Toast.makeText(this, "Select at least one app", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                showDurationDialog()
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showDurationDialog() {
        val durations = arrayOf("30 minutes", "1 hour", "2 hours", "4 hours", "Custom...")
        val durationMs = longArrayOf(
            30 * 60_000L,
            60 * 60_000L,
            2 * 60 * 60_000L,
            4 * 60 * 60_000L,
            0L
        )

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Block Duration")
            .setItems(durations) { _, which ->
                if (which < 4) {
                    selectedDurationMs = durationMs[which]
                    confirmNuclearActivation()
                } else {
                    showCustomDurationDialog()
                }
            }
            .setNegativeButton("Back") { _, _ -> showNuclearSetupDialog() }
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showCustomDurationDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }

        val picker = NumberPicker(this).apply {
            minValue = 5
            maxValue = 480
            value = 60
            wrapSelectorWheel = false
        }
        layout.addView(picker)

        layout.addView(TextView(this).apply {
            text = " minutes"
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(8), 0, 0, 0)
        })

         val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Custom Duration")
            .setView(layout)
            .setPositiveButton("OK") { _, _ ->
                selectedDurationMs = picker.value * 60_000L
                confirmNuclearActivation()
            }
            .setNegativeButton("Back") { _, _ -> showDurationDialog() }
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun confirmNuclearActivation() {
        val appNames = selectedNuclearApps.joinToString("\n") { "  • ${getAppName(it)}" }
        val durationText = formatTime((selectedDurationMs / 1000).toInt())

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Confirm Focus Mode")
            .setMessage(
                "Block ${selectedNuclearApps.size} app(s) for $durationText?\n\n" +
                "$appNames\n\n" +
                "Notifications from blocked apps can be muted per app (your system DND stays under your control).\n\n" +
                "This session cannot be cancelled early."
            )
            .setPositiveButton("BLOCK") { _, _ ->
                LimitService.startNuclearMode(
                    selectedNuclearApps.toList(),
                    selectedDurationMs
                )
                Toast.makeText(this, "Focus Mode Activated!", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("💾 Save as preset", null)
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
        // Override default dismiss-on-click so saving keeps the confirm dialog open.
        // Must be set after show() because the buttons are only created then.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            showSavePresetDialog(selectedNuclearApps.toList(), selectedDurationMs)
        }
    }

    // ──────────────────────────────────────
    //  Nuclear Mode Presets
    // ──────────────────────────────────────

    private fun startNuclearActivationFlow() {
        val presets = NuclearPresetsManager.loadPresets(this)
        if (presets.isEmpty()) {
            showNuclearSetupDialog()
            return
        }

        val labels = mutableListOf<String>()
        labels.add("➕ Configure new…")
        for (p in presets) {
            labels.add("• ${p.name}  (${p.packages.size} apps, ${formatTime((p.durationMs / 1000).toInt())})")
        }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Activate Focus Mode")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == 0) {
                    showNuclearSetupDialog()
                } else {
                    val preset = presets[which - 1]
                    applyPresetAndConfirm(preset)
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun applyPresetAndConfirm(preset: NuclearPresetsManager.Preset) {
        val installed = getInstalledLaunchableApps(forceRefresh = true).map { it.packageName }.toSet()
        val available = preset.packages.filter { it in installed }
        val missing = preset.packages.size - available.size

        selectedNuclearApps.clear()
        selectedNuclearApps.addAll(available)
        selectedDurationMs = preset.durationMs

        if (selectedNuclearApps.isEmpty()) {
            Toast.makeText(this, "Preset apps are not installed on this device", Toast.LENGTH_LONG).show()
            return
        }
        if (missing > 0) {
            Toast.makeText(this, "$missing app(s) from preset not installed — skipped", Toast.LENGTH_SHORT).show()
        }
        confirmNuclearActivation()
    }

    private fun showSavePresetDialog(packages: List<String>, durationMs: Long) {
        val input = EditText(this).apply {
            hint = "Preset name"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#888888"))
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Save as preset")
            .setMessage("Save this selection (${packages.size} apps, ${formatTime((durationMs / 1000).toInt())}) for one-tap reuse.")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "Name required", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                NuclearPresetsManager.upsertPreset(
                    this,
                    NuclearPresetsManager.Preset(name, packages, durationMs)
                )
                Toast.makeText(this, "Preset \"$name\" saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showManagePresetsDialog() {
        val presets = NuclearPresetsManager.loadPresets(this)
        if (presets.isEmpty()) {
            Toast.makeText(this, "No presets saved yet", Toast.LENGTH_SHORT).show()
            return
        }

        val labels = presets.map {
            "${it.name}  (${it.packages.size} apps, ${formatTime((it.durationMs / 1000).toInt())})"
        }.toTypedArray()

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Manage Presets")
            .setItems(labels) { _, which ->
                showPresetActionsDialog(presets[which])
            }
            .setNegativeButton("Close", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showPresetActionsDialog(preset: NuclearPresetsManager.Preset) {
        val actions = arrayOf("Rename", "Delete")
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(preset.name)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> showRenamePresetDialog(preset)
                    1 -> confirmDeletePreset(preset)
                }
            }
            .setNegativeButton("Back") { _, _ -> showManagePresetsDialog() }
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showRenamePresetDialog(preset: NuclearPresetsManager.Preset) {
        val input = EditText(this).apply {
            setText(preset.name)
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Rename preset")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isEmpty() || newName == preset.name) return@setPositiveButton
                NuclearPresetsManager.renamePreset(this, preset.name, newName)
                Toast.makeText(this, "Renamed to \"$newName\"", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun confirmDeletePreset(preset: NuclearPresetsManager.Preset) {
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Delete preset?")
            .setMessage("Remove \"${preset.name}\" permanently?")
            .setPositiveButton("Delete") { _, _ ->
                NuclearPresetsManager.deletePreset(this, preset.name)
                Toast.makeText(this, "Preset deleted", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    // ──────────────────────────────────────
    //  Helpers
    // ──────────────────────────────────────

    private fun getAppName(pkg: String): String {
        return appNameCache.getOrPut(pkg) {
            try {
                val ai = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(ai).toString()
            } catch (e: PackageManager.NameNotFoundException) {
                val segments = pkg.split('.').filterNot { it in setOf("com", "fr", "ch", "org", "net", "io", "android", "app") }
                segments.lastOrNull()?.replaceFirstChar { it.uppercase() } ?: pkg.substringAfterLast('.')
            }
        }
    }

    private fun getAppIcon(pkg: String): Drawable {
        return appIconCache.getOrPut(pkg) {
            try {
                packageManager.getApplicationIcon(pkg)
            } catch (e: PackageManager.NameNotFoundException) {
                getDrawable(android.R.drawable.sym_def_app_icon)!!
            }
        }
    }

    private fun formatTime(seconds: Int): String {
        val d = seconds / 86400
        val h = (seconds % 86400) / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return when {
            d > 0 -> "${d}j ${h}h${m.toString().padStart(2, '0')}m${s.toString().padStart(2, '0')}s"
            h > 0 -> "${h}h${m.toString().padStart(2, '0')}m${s.toString().padStart(2, '0')}s"
            m > 0 -> "${m}m${s.toString().padStart(2, '0')}s"
            else -> "${s}s"
        }
    }

    private fun formatShortDuration(seconds: Int): String {
        if (seconds <= 0) return "0s"
        val d = seconds / 86_400
        val h = (seconds % 86_400) / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return when {
            d > 0 -> if (h > 0) "${d}d ${h}h" else "${d}d"
            h > 0 -> if (m > 0) "${h}h ${m}m" else "${h}h"
            m > 0 -> "${m}m"
            else -> "${s}s"
        }
    }

    /**
     * Coarse, readable duration for protection timers, which run to weeks — [formatTime] would
     * render 30 days as "720h00m00s".
     */
    private fun formatLongDuration(seconds: Int): String {
        if (seconds <= 0) return "no delay"
        val d = seconds / 86_400
        val h = (seconds % 86_400) / 3600
        val m = (seconds % 3600) / 60
        val parts = mutableListOf<String>()
        if (d > 0) parts.add("${d}d")
        if (h > 0) parts.add("${h}h")
        if (m > 0 && d == 0) parts.add("${m}min")
        if (parts.isEmpty()) parts.add("${seconds}s")
        return parts.joinToString(" ")
    }

    /** Label for a rule's own timer — null means "inherit the global delay". */
    private fun protectionTimerLabel(seconds: Int?): String =
        if (seconds == null) "global delay" else formatLongDuration(seconds)

    /**
     * Pick a rule's own protection timer. Presets rather than a NumberPicker: the useful range
     * runs from an hour to a month, which no scroll wheel handles gracefully.
     *
     * Lowering the value is itself a relaxation, so it goes back through the delay gate at save
     * time (ConfigManager.requiredDefer) — the dialog says so rather than silently deferring.
     */
    private fun showProtectionTimerDialog(current: Int?, onPicked: (Int?) -> Unit) {
        val presets = listOf<Pair<String, Int?>>(
            "Use global delay" to null,
            "1 hour" to 3_600,
            "6 hours" to 21_600,
            "24 hours" to 86_400,
            "3 days" to 259_200,
            "7 days" to 604_800,
            "30 days" to 2_592_000
        )

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        column.addView(TextView(this).apply {
            text = "Currently: ${protectionTimerLabel(current)}.\n\n" +
                "This timer replaces the global delay for this rule only. Raising it applies " +
                "immediately; lowering or removing it has to wait out the current timer."
            textSize = 13f
            setTextColor(Color.parseColor("#A1A1AA"))
            setPadding(0, 0, 0, dp(12))
        })

        // The choices live in a custom view, not in setItems(): AlertController gives the message
        // and the setItems() list the same slot, so a builder with both renders the text and
        // silently drops every choice — the dialog came up with nothing but "Cancel".
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Protection timer")
            .setView(ScrollView(this).apply { addView(column) })
            .setNegativeButton("Cancel", null)
            .create()

        fun addChoice(label: String, highlighted: Boolean, onClick: () -> Unit) {
            column.addView(Button(this).apply {
                text = label
                textSize = 14f
                setTextColor(Color.WHITE)
                background = roundedBackground(
                    if (highlighted) Color.parseColor("#EF4444") else Color.parseColor("#333333")
                )
                setOnClickListener {
                    dialog.dismiss()
                    onClick()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            })
        }

        for ((label, value) in presets) {
            addChoice(label, highlighted = value == current) { onPicked(value) }
        }
        addChoice("Custom (hours)…", highlighted = false) {
            showCustomProtectionTimerDialog(current, onPicked)
        }

        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun showCustomProtectionTimerDialog(current: Int?, onPicked: (Int?) -> Unit) {
        val picker = NumberPicker(this).apply {
            minValue = 1
            maxValue = 8_760          // one year
            value = ((current ?: 3_600) / 3_600).coerceIn(1, 8_760)
            wrapSelectorWheel = false
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(16))
            addView(TextView(this@MainActivity).apply {
                text = "Hours"
                setTextColor(Color.WHITE)
            })
            addView(picker)
        }
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Custom protection timer")
            .setView(wrap)
            .setPositiveButton("OK") { _, _ -> onPicked(picker.value * 3_600) }
            .setNegativeButton("Back") { _, _ -> showProtectionTimerDialog(current, onPicked) }
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    /**
     * "Protection timer: X" plus a button that reassigns [holder] — used by the app-limit and
     * curfew editors, which both keep the pending value in a local var until Save.
     */
    private fun buildProtectionTimerRow(
        initial: Int?,
        activeSeconds: Int? = null,
        onChanged: (Int?) -> Unit
    ): LinearLayout {
        var current = initial
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, dp(4))
        }
        val labelText = if (activeSeconds != null && activeSeconds != current) {
            "Protection timer: ${protectionTimerLabel(current)} (Actuel : ${protectionTimerLabel(activeSeconds)})"
        } else {
            "Protection timer: ${protectionTimerLabel(current)}"
        }
        val label = TextView(this).apply {
            text = labelText
            textSize = 14f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(label)
        row.addView(Button(this).apply {
            text = "Change"
            textSize = 12f
            setTextColor(Color.WHITE)
            background = roundedBackground(Color.parseColor("#27272A"))
            setOnClickListener {
                showProtectionTimerDialog(current) { picked ->
                    current = picked
                    val newText = if (activeSeconds != null && activeSeconds != picked) {
                        "Protection timer: ${protectionTimerLabel(picked)} (Actuel : ${protectionTimerLabel(activeSeconds)})"
                    } else {
                        "Protection timer: ${protectionTimerLabel(picked)}"
                    }
                    label.text = newText
                    onChanged(picked)
                }
            }
        })
        return row
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun sectionTitle(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 18f
            setTextColor(Color.parseColor("#EF4444"))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(16), 0, dp(8))
        }
    }

    /**
     * Compact help button shown under the card header (avoids duplicating the circle title).
     */
    @Suppress("UNUSED_PARAMETER")
    private fun sectionTitleWithHelp(text: String, helpContent: HelpContent): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(10))

            addView(TextView(this@MainActivity).apply {
                this.text = "ⓘ  How it works"
                textSize = 12.5f
                setTextColor(Color.parseColor("#A1A1AA"))
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#1C1C21"))
                    cornerRadius = dp(20).toFloat()
                }
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener {
                    when {
                        helpContent === HELP_DELAY -> showFullWalkthroughDialog()
                        helpContent === HELP_APP_LIMITS -> showAppLimitsWalkthroughDialog()
                        else -> showFeatureHelpDialog(helpContent)
                    }
                }
            })
        }
    }

    // ──────────────────────────────────────
    //  In-App Help & Documentation
    // ──────────────────────────────────────

    private data class HelpContent(
        val title: String,
        val emoji: String,
        val summary: String,
        val steps: List<String>,
        val tip: String,
        val demoType: com.jo.selfcontrol.ultimate.ui.TutorialDemoType? = null
    )

    private val HELP_DELAY = HelpContent(
        title = "Security & Delay",
        emoji = "⏳",
        summary = "The delay is your safety net. It prevents impulsive changes to your settings.",
        steps = listOf(
            "Tightening a rule (stricter limit) applies instantly.",
            "Relaxing or deleting a rule requires waiting for your delay timer.",
            "Think of it like a cooling-off period for your digital willpower.",
            "Each rule can also have its own custom protection timer."
        ),
        tip = "Start with a short delay (30min) and increase it as you get comfortable.",
        demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.DELAY
    )

    private val HELP_APP_LIMITS = HelpContent(
        title = "App Limits",
        emoji = "⏱️",
        summary = "Set a daily time budget for any app. Once your time is up, the app is blocked for the rest of the day.",
        steps = listOf(
            "Tap '+ Add app limit' to pick an app.",
            "Set a daily time allowance (e.g. 30 minutes) and optional per-session cap + cooldown.",
            "Time counts only while the app is open on screen.",
            "When time runs out, the app is blocked until midnight (00:00)."
        ),
        tip = "You can choose per app whether to mute notifications while blocked.",
        demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.APP_LIMITS
    )

    private val HELP_CURFEW = HelpContent(
        title = "Curfew",
        emoji = "🌙",
        summary = "Block apps during specific hours — perfect for bedtime or study sessions. Curfew overrides your daily limits.",
        steps = listOf(
            "Tap '+ Add curfew rule' to create a new schedule.",
            "Choose which apps to block and set start/end times (e.g. 22:00 → 07:00).",
            "Pick the days of the week.",
            "During curfew hours, selected apps stay blocked even if you have daily time left."
        ),
        tip = "Great for social media at night — set a curfew from 22:00 to 07:00 on weekdays.",
        demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.CURFEW
    )

    private val HELP_WHITELIST = HelpContent(
        title = "App Whitelist (Zero-Trust)",
        emoji = "🛡️",
        summary = "Only apps listed on your Whitelist can run. Any newly installed or unapproved app is blocked until its delay finishes.",
        steps = listOf(
            "Approved apps on your Whitelist open normally.",
            "To allow a new app, tap '+ Request an app'.",
            "It enters a quarantine timer before unlocking (anti-impulse buffer).",
            "Removing an app from the Whitelist blocks it right away."
        ),
        tip = "Zero-Trust protects against impulsive app installs during weak moments.",
        demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.WHITELIST
    )

    private val HELP_NUCLEAR = HelpContent(
        title = "Focus Mode",
        emoji = "🔥",
        summary = "Deep focus lock. Block selected apps for a fixed duration with optional per-app notification muting.",
        steps = listOf(
            "Tap 'Activate Focus Mode' and pick the apps to block.",
            "Choose a duration (30min, 1h, 2h, 4h, or custom).",
            "Confirm — selected apps lock immediately.",
            "Stay focused until the timer completes."
        ),
        tip = "Use this for exams, deep work, or a quick digital detox.",
        demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.FOCUS
    )

    private val HELP_PARTIAL_ACCESS = HelpContent(
        title = "Partial Access",
        emoji = "✂️",
        summary = "Block specific pages or tabs inside an app (like Shorts or Reels) while keeping the useful parts.",
        steps = listOf(
            "Tap '+ Add partial access rule' and pick the app.",
            "Go to the forbidden page and tap the red Capture overlay.",
            "Then tap the safe tab you want to be redirected to (e.g. Home).",
            "Opening the forbidden tab redirects you instantly."
        ),
        tip = "Perfect for keeping messages and search while cutting endless feeds.",
        demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.PARTIAL_ACCESS
    )

    private fun showFeatureHelpDialog(help: HelpContent) {
        val scroll = android.widget.ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }

        // Animated mini-tutorial demo (video-game style looping demo)
        if (help.demoType != null) {
            content.addView(com.jo.selfcontrol.ultimate.ui.TutorialDemoView(this).apply {
                demoType = help.demoType
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(14) }
            })
        } else {
            content.addView(TextView(this).apply {
                text = help.emoji
                textSize = 36f
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(10))
            })
        }

        // Summary
        content.addView(TextView(this).apply {
            text = help.summary
            textSize = 14.5f
            setTextColor(Color.parseColor("#D4D4D8"))
            setPadding(0, 0, 0, dp(12))
        })

        // Steps header
        content.addView(TextView(this).apply {
            text = "How it works"
            textSize = 13.5f
            setTextColor(Color.parseColor("#EF4444"))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(6))
        })

        // Numbered steps
        for ((i, step) in help.steps.withIndex()) {
            content.addView(TextView(this).apply {
                val num = "${i + 1}."
                val span = SpannableString("$num $step")
                span.setSpan(ForegroundColorSpan(Color.parseColor("#EF4444")), 0, num.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                span.setSpan(StyleSpan(Typeface.BOLD), 0, num.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                this.text = span
                textSize = 13.5f
                setTextColor(Color.parseColor("#D4D4D8"))
                setPadding(dp(2), dp(3), 0, dp(3))
            })
        }

        // Tip box
        val tipBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBackground(Color.parseColor("#0F2418"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(14)
            layoutParams = lp
        }
        tipBox.addView(TextView(this).apply {
            text = "💡"
            textSize = 15f
            setPadding(0, 0, dp(8), 0)
        })
        tipBox.addView(TextView(this).apply {
            text = help.tip
            textSize = 12.5f
            setTextColor(Color.parseColor("#22C55E"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        content.addView(tipBox)
        scroll.addView(content)

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("${help.emoji}  ${help.title}")
            .setView(scroll)
            .setPositiveButton("Got it", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun showAppLimitsWalkthroughDialog() {
        val pages = listOf(
            HELP_APP_LIMITS,
            HelpContent(
                title = "Sessions & Cooldown",
                emoji = "⏳",
                summary = "Cap each individual visit (session) and enforce a mandatory break before reopening the app.",
                steps = listOf(
                    "Example: 5 min max per session + 30 min cooldown break.",
                    "Shortening the session or lengthening the cooldown applies instantly.",
                    "Raising the session or cutting the cooldown waits for your Delay timer.",
                    "Sessions work alongside your daily quota — whichever blocks first wins."
                ),
                tip = "Ideal for stopping mindless scrolling loops without blocking the app all day.",
                demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.DELAY_SESSION
            )
        )
        showPagedGuideDialog("App Limits Guide", pages)
    }

    private fun showFullWalkthroughDialog() {
        val allHelp = listOf(
            HELP_DELAY,
            HelpContent(
                title = "Hardening (Stricter = Instant)",
                emoji = "🔒",
                summary = "Whenever you make a rule stricter, Custos applies it immediately with zero waiting time.",
                steps = listOf(
                    "Lowering an App Limit (e.g. 60m → 30m) is instant.",
                    "Extending a Curfew (more blocked hours) is instant.",
                    "Raising your global delay or a rule timer is instant.",
                    "Hardening helps you protect yourself the moment you decide."
                ),
                tip = "You never have to wait to lock down a distraction.",
                demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.DELAY_TIGHTEN
            ),
            HelpContent(
                title = "Relaxing (Easier = Wait Timer)",
                emoji = "⏳",
                summary = "Whenever you loosen or delete protection, Custos puts the change behind your cooling-off timer.",
                steps = listOf(
                    "Raising an App Limit (e.g. 30m → 60m) starts the timer.",
                    "Deleting a rule or lowering your delay starts the timer.",
                    "Your old rule stays active until the countdown hits 0.",
                    "You can cancel any pending change at any time."
                ),
                tip = "Most impulses fade before a 20-minute or 2-hour timer finishes.",
                demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.DELAY_RELAX
            ),
            HelpContent(
                title = "Delay on Curfews & Overlaps",
                emoji = "🌙",
                summary = "Removing unique curfew hours waits for your delay. Removing a duplicate already covered by another rule is instant.",
                steps = listOf(
                    "Deleting a unique curfew (e.g. 22:00 → 07:00) waits for your timer.",
                    "Shortening blocked hours also waits for your timer.",
                    "If another rule already blocks every minute (e.g. Sat 23:00 → 13:00 covers Sun 00:00 → 13:00), no protection is lost.",
                    "So deleting the redundant duplicate applies right away."
                ),
                tip = "Your real protection is calculated minute-by-minute across all active rules.",
                demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.DELAY_CURFEW
            ),
            HelpContent(
                title = "Delay by Day & Hour",
                emoji = "📅",
                summary = "Schedule automatic delay boosts for specific days and hours (e.g. stricter during work or evenings).",
                steps = listOf(
                    "Tap the 'GLOBAL DELAY' card → 'Add Scheduled Delay Rule'.",
                    "Pick the days (e.g. Mon–Fri) and hours (e.g. 09:00 → 18:00).",
                    "Choose the stronger delay (e.g. 2 hours) for that window.",
                    "Outside that window, Custos falls back to your base delay automatically."
                ),
                tip = "Great for locking down settings harder on weeknights without hurting weekends.",
                demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.DELAY_SCHEDULE
            ),
            HelpContent(
                title = "Global Delay vs Rule Timer",
                emoji = "⚖️",
                summary = "Every rule can either follow your global delay or lock behind its own custom timer. The strictest always wins.",
                steps = listOf(
                    "Leave a rule on 'Global delay' to share your main timer (e.g. 20 min).",
                    "Set a custom timer (e.g. 6h or 7 days) on high-risk apps or curfews.",
                    "A custom timer overrides both the global delay and Settings Unlock.",
                    "To explore App Limits, Curfew or Focus, open their circle and tap 'How it works'."
                ),
                tip = "Start with 0s to test freely, then raise your delay as you build habits.",
                demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.DELAY_PER_RULE
            ),
            HelpContent(
                title = "How to uninstall",
                emoji = "🗑️",
                summary = "Uninstalling requires 3 simple steps: align all rules to global delay, set delay to 0, then tap 'Request Settings Unlock'.",
                steps = listOf(
                    "Open 'Delays Overview' and align all custom rule timers to 'Global delay'.",
                    "Set global delay to 0 and wait until no delay change is pending.",
                    "Tap 'Request Settings Unlock (to Uninstall)'.",
                    "Open Android Settings > Apps > Custos > Uninstall."
                ),
                tip = "Use the 'How to uninstall' button right under 'Request Settings Unlock' to see your live status.",
                demoType = com.jo.selfcontrol.ultimate.ui.TutorialDemoType.UNINSTALL
            )
        )
        showPagedGuideDialog("Delay Guide", allHelp)
    }

    private fun showPagedGuideDialog(dialogTitle: String, allHelp: List<HelpContent>) {
        var currentPage = 0

        fun buildPage(help: HelpContent): ScrollView {
            val scroll = ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
            }
            val page = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(12), dp(20), dp(8))
            }

            // Emoji + title
            page.addView(TextView(this).apply {
                text = "${help.emoji}  ${help.title}"
                textSize = 20f
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(10))
            })

            // Live animated mini-demo (like a looping GIF inside the dialog)
            if (help.demoType != null) {
                page.addView(com.jo.selfcontrol.ultimate.ui.TutorialDemoView(this).apply {
                    demoType = help.demoType
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(12) }
                })
            }

            // Summary
            page.addView(TextView(this).apply {
                text = help.summary
                textSize = 14f
                setTextColor(Color.parseColor("#D4D4D8"))
                setPadding(0, 0, 0, dp(10))
            })

            // Steps
            for ((i, step) in help.steps.withIndex()) {
                page.addView(TextView(this).apply {
                    val num = "${i + 1}."
                    val span = SpannableString("$num $step")
                    span.setSpan(ForegroundColorSpan(Color.parseColor("#EF4444")), 0, num.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    span.setSpan(StyleSpan(Typeface.BOLD), 0, num.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    this.text = span
                    textSize = 13f
                    setTextColor(Color.parseColor("#A1A1AA"))
                    setPadding(dp(4), dp(2), 0, dp(2))
                })
            }

            // Tip
            val tipBox = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = roundedBackground(Color.parseColor("#0F2418"))
                setPadding(dp(12), dp(10), dp(12), dp(10))
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.topMargin = dp(10)
                layoutParams = lp
            }
            tipBox.addView(TextView(this).apply {
                text = "💡"
                textSize = 16f
                setPadding(0, 0, dp(8), 0)
            })
            tipBox.addView(TextView(this).apply {
                text = help.tip
                textSize = 12f
                setTextColor(Color.parseColor("#22C55E"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            page.addView(tipBox)

            // Page indicator
            page.addView(TextView(this).apply {
                val pageNum = allHelp.indexOf(help) + 1
                text = "$pageNum / ${allHelp.size}"
                textSize = 12f
                setTextColor(Color.parseColor("#71717A"))
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(4))
            })

            scroll.addView(page)
            return scroll
        }

        val container = FrameLayout(this)
        container.addView(buildPage(allHelp[0]))

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(dialogTitle)
            .setView(container)
            .setPositiveButton("Next") { _, _ -> }
            .setNeutralButton("Back") { _, _ -> }
            .setNegativeButton("Close", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        fun renderCurrent() {
            container.removeAllViews()
            container.addView(buildPage(allHelp[currentPage]))
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.visibility =
                if (currentPage > 0) View.VISIBLE else View.INVISIBLE
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.text =
                if (currentPage == allHelp.size - 1) "Done ✓" else "Next"
        }

        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.visibility = View.INVISIBLE
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            if (currentPage > 0) {
                currentPage--
                renderCurrent()
            }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            currentPage++
            if (currentPage >= allHelp.size) {
                dialog.dismiss()
            } else {
                renderCurrent()
            }
        }
    }

    private fun separator(): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(4)
            }
            setBackgroundColor(Color.parseColor("#27272A"))
        }
    }

    private fun roundedBackground(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            if (color == Color.parseColor("#141417") || color == Color.parseColor("#1C1C21")) {
                setStroke((1f * resources.displayMetrics.density).toInt().coerceAtLeast(1), Color.parseColor("#27272A"))
            } else if (color == Color.parseColor("#27272A")) {
                setStroke((1f * resources.displayMetrics.density).toInt().coerceAtLeast(1), Color.parseColor("#3F3F46"))
            }
            cornerRadius = 12f * resources.displayMetrics.density
        }
    }

    // ──────────────────────────────────────
    //  Dialog Styling (uniform black & red theme)
    // ──────────────────────────────────────

    private fun forceNumberPickerWhite(picker: NumberPicker) {
        val textColor = Color.parseColor("#F4F4F5")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            picker.textColor = textColor
        }
        try {
            val f = NumberPicker::class.java.getDeclaredField("mTextColor")
            f.isAccessible = true
            f.setInt(picker, textColor)
        } catch (_: Exception) {}
        try {
            val f = NumberPicker::class.java.getDeclaredField("mSelectorWheelPaint")
            f.isAccessible = true
            (f.get(picker) as? android.graphics.Paint)?.color = textColor
        } catch (_: Exception) {}
        try {
            val f = NumberPicker::class.java.getDeclaredField("mInputText")
            f.isAccessible = true
            (f.get(picker) as? TextView)?.setTextColor(textColor)
        } catch (_: Exception) {}
        for (i in 0 until picker.childCount) {
            when (val child = picker.getChildAt(i)) {
                is EditText -> {
                    child.setTextColor(textColor)
                    child.setHintTextColor(Color.parseColor("#94A3B8"))
                }
                is TextView -> child.setTextColor(textColor)
            }
        }
        picker.invalidate()
        if (picker.tag != "np_styled") {
            picker.tag = "np_styled"
            picker.setOnScrollListener { _, scrollState ->
                if (scrollState == NumberPicker.OnScrollListener.SCROLL_STATE_IDLE) {
                    picker.post { forceNumberPickerWhite(picker) }
                }
            }
        }
    }

    private fun styleViewForDarkTheme(view: View) {
        val textColor = Color.parseColor("#F4F4F5")
        when (view) {
            is NumberPicker -> forceNumberPickerWhite(view)
            is Button -> { /* preserve explicit button text colors (e.g. white on primary buttons) */ }
            is ViewGroup -> {
                for (i in 0 until view.childCount) {
                    styleViewForDarkTheme(view.getChildAt(i))
                }
            }
            is EditText -> {
                view.setTextColor(textColor)
                view.setHintTextColor(Color.parseColor("#94A3B8"))
            }
            is TextView -> {
                if (view.currentTextColor == Color.WHITE || view.currentTextColor == Color.parseColor("#D4D4D8") || view.currentTextColor == Color.parseColor("#A1A1AA")) {
                    view.setTextColor(textColor)
                }
            }
        }
    }

    private fun styleDialogForDarkTheme(dialog: AlertDialog) {
        dialog.setOnShowListener {
            dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(Color.parseColor("#D4D4D8"))
            val titleId = resources.getIdentifier("alertTitle", "id", "android")
            if (titleId != 0) {
                dialog.findViewById<TextView>(titleId)?.setTextColor(Color.parseColor("#F4F4F5"))
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#EF4444"))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.parseColor("#A1A1AA"))
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(Color.parseColor("#EF4444"))
            dialog.window?.decorView?.let { root ->
                styleViewForDarkTheme(root)
                root.post { styleViewForDarkTheme(root) }
            }
        }
    }

    // ──────────────────────────────────────
    //  App List Helpers (icons in dialogs)
    // ──────────────────────────────────────

    private data class AppInfo(
        val packageName: String,
        val label: String
    )

    /**
     * Lazily-loaded, cached app icons. Decoding every installed app's icon up front on the
     * UI thread was the main cause of the slow app picker (much worse on Samsung, which ships
     * far more preinstalled apps than a Pixel). Icons are now resolved only for the rows the
     * ListView actually renders, and cached so scrolling stays smooth.
     */
    private val iconCache = HashMap<String, Drawable>()
    private fun appIcon(pkg: String): Drawable = iconCache.getOrPut(pkg) {
        try { packageManager.getApplicationIcon(pkg) }
        catch (_: Exception) { getDrawable(android.R.drawable.sym_def_app_icon)!! }
    }

    @Volatile private var cachedLaunchableApps: List<AppInfo>? = null

    private fun getInstalledLaunchableApps(forceRefresh: Boolean = false): List<AppInfo> {
        if (!forceRefresh) {
            cachedLaunchableApps?.let { return it }
        }
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveList = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        val list = resolveList.mapNotNull { resolveInfo ->
            val pkg = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == packageName || pkg.startsWith("com.android.providers.")) return@mapNotNull null
            val label = try {
                resolveInfo.loadLabel(pm).toString()
            } catch (e: Exception) {
                pkg
            }
            AppInfo(packageName = pkg, label = label)
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }

        cachedLaunchableApps = list
        return list
    }

    private class CheckAppViewHolder(
        val row: LinearLayout,
        val icon: ImageView,
        val label: TextView,
        val cb: CheckBox
    )

    /**
     * Build a custom multi-select or single-select ListView with app icons.
     */
    private fun buildAppCheckListView(
        apps: List<AppInfo>,
        checkedSet: MutableSet<String>,
        preChecked: Set<String> = emptySet()
    ): ListView {
        checkedSet.clear()
        checkedSet.addAll(preChecked.filter { pkg -> apps.any { it.packageName == pkg } })

        val listView = ListView(this).apply {
            setBackgroundColor(Color.parseColor("#141417"))
            divider = null
            dividerHeight = 0
        }

        val adapter = object : BaseAdapter() {
            private val checked = BooleanArray(apps.size) { apps[it].packageName in preChecked }

            override fun getCount() = apps.size
            override fun getItem(position: Int) = apps[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val app = apps[position]
                val holder: CheckAppViewHolder
                val row: LinearLayout
                if (convertView == null) {
                    row = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(12), dp(8), dp(12), dp(8))
                        layoutParams = AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    val icon = ImageView(this@MainActivity).apply {
                        val sz = dp(32)
                        layoutParams = LinearLayout.LayoutParams(sz, sz).apply {
                            marginEnd = dp(12)
                        }
                    }
                    val label = TextView(this@MainActivity).apply {
                        textSize = 15f
                        setTextColor(Color.WHITE)
                        maxLines = 1
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val cb = CheckBox(this@MainActivity).apply {
                        buttonTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#EF4444"))
                    }
                    row.addView(icon)
                    row.addView(label)
                    row.addView(cb)
                    holder = CheckAppViewHolder(row, icon, label, cb)
                    row.tag = holder
                } else {
                    row = convertView as LinearLayout
                    holder = row.tag as CheckAppViewHolder
                }

                holder.icon.setImageDrawable(appIcon(app.packageName))
                holder.label.text = app.label
                holder.cb.setOnCheckedChangeListener(null)
                holder.cb.isChecked = checked[position]

                row.setOnClickListener {
                    checked[position] = !checked[position]
                    holder.cb.isChecked = checked[position]
                    if (checked[position]) {
                        checkedSet.add(app.packageName)
                    } else {
                        checkedSet.remove(app.packageName)
                    }
                }
                holder.cb.setOnCheckedChangeListener { _, isChecked ->
                    checked[position] = isChecked
                    if (isChecked) checkedSet.add(app.packageName) else checkedSet.remove(app.packageName)
                }

                return row
            }
        }
        listView.adapter = adapter
        return listView
    }

    private class RadioAppViewHolder(
        val row: LinearLayout,
        val icon: ImageView,
        val label: TextView,
        val rb: RadioButton
    )

    /**
     * Build a custom single-select ListView with app icons.
     */
    private fun buildAppRadioListView(
        apps: List<AppInfo>,
        onSelected: (Int) -> Unit
    ): ListView {
        var selectedPosition = 0

        val listView = ListView(this).apply {
            setBackgroundColor(Color.parseColor("#141417"))
            divider = null
            dividerHeight = 0
        }

        val adapter = object : BaseAdapter() {
            override fun getCount() = apps.size
            override fun getItem(position: Int) = apps[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val app = apps[position]
                val holder: RadioAppViewHolder
                val row: LinearLayout
                if (convertView == null) {
                    row = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(12), dp(8), dp(12), dp(8))
                        layoutParams = AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    val icon = ImageView(this@MainActivity).apply {
                        val sz = dp(32)
                        layoutParams = LinearLayout.LayoutParams(sz, sz).apply {
                            marginEnd = dp(12)
                        }
                    }
                    val label = TextView(this@MainActivity).apply {
                        textSize = 15f
                        setTextColor(Color.WHITE)
                        maxLines = 1
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val rb = RadioButton(this@MainActivity).apply {
                        buttonTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#EF4444"))
                    }
                    row.addView(icon)
                    row.addView(label)
                    row.addView(rb)
                    holder = RadioAppViewHolder(row, icon, label, rb)
                    row.tag = holder
                } else {
                    row = convertView as LinearLayout
                    holder = row.tag as RadioAppViewHolder
                }

                holder.icon.setImageDrawable(appIcon(app.packageName))
                holder.label.text = app.label
                holder.rb.isChecked = (position == selectedPosition)

                row.setOnClickListener {
                    selectedPosition = position
                    onSelected(position)
                    notifyDataSetChanged()
                }
                holder.rb.setOnClickListener {
                    selectedPosition = position
                    onSelected(position)
                    notifyDataSetChanged()
                }

                return row
            }
        }
        listView.adapter = adapter
        return listView
    }

    // ==========================================
    //  PARTIAL ACCESS (SCREEN RULES)
    // ==========================================
    private fun refreshPartialAccessUI() {
        if (!::partialAccessContainer.isInitialized) return
        partialAccessContainer.removeAllViews()
        val rules = ScreenRuleManager.load(this)
        if (rules.isEmpty()) {
            partialAccessCircle.setSummaryText("0 rules")
            partialAccessContainer.addView(TextView(this).apply {
                text = "No partial access rules configured."
                setTextColor(Color.GRAY)
                setPadding(dp(8), dp(8), dp(8), dp(8))
            })
            return
        } else if (rules.size == 1) {
            partialAccessCircle.setSummaryText(rules[0].name)
        } else {
            partialAccessCircle.setSummaryText("${rules.size} rules")
        }

        for (rule in rules) {
            val label = try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(rule.packageName, 0)).toString()
            } catch (_: Exception) {
                rule.packageName
            }
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBackground(Color.parseColor("#F5F5F5"))
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }

                addView(TextView(this@MainActivity).apply {
                    text = rule.name
                    textSize = 15f
                    setTextColor(Color.parseColor("#F4F4F5"))
                    typeface = Typeface.DEFAULT_BOLD
                })
                addView(TextView(this@MainActivity).apply {
                    val health = "✓ ${rule.successes}   ✗ ${rule.failures}"
                    text = "$label · ${rule.blockedIds.size} marker(s) · $health"
                    textSize = 12f
                    setTextColor(Color.parseColor("#666666"))
                })

                val pendingMs = ScreenRuleManager.pendingRemovalRemainingMs(this@MainActivity, rule.name)
                val pendingTimer = ScreenRuleManager.pendingTimerChange(this@MainActivity, rule.name)

                addView(TextView(this@MainActivity).apply {
                    text = if (ScreenRuleManager.PERMANENT_ON_THIS_FLAVOR) {
                        "🔒 Permanent on this build (ADB removal only)"
                    } else if (pendingTimer != null) {
                        val targetLabel = protectionTimerLabel(pendingTimer.targetDelaySec)
                        val remainingSec = kotlin.math.max(0, ((pendingTimer.executeAt - System.currentTimeMillis()) / 1000).toInt())
                        "🛡️ Protection timer: ${protectionTimerLabel(rule.protectionDelaySec)} (⏳ → $targetLabel in ${formatLongDuration(remainingSec)})"
                    } else {
                        "🛡️ Protection timer: ${protectionTimerLabel(rule.protectionDelaySec)}"
                    }
                    textSize = 12f
                    setTextColor(if (ScreenRuleManager.PERMANENT_ON_THIS_FLAVOR) Color.parseColor("#7B1FA2") else Color.parseColor("#666666"))
                    setPadding(0, dp(4), 0, 0)
                })

                if (!rule.blockedHours.isNullOrBlank()) {
                    addView(TextView(this@MainActivity).apply {
                        text = "⏰ Active hours: ${rule.blockedHours}"
                        textSize = 12f
                        setTextColor(Color.parseColor("#666666"))
                        setPadding(0, dp(2), 0, 0)
                    })
                }

                if (pendingTimer != null && !ScreenRuleManager.PERMANENT_ON_THIS_FLAVOR) {
                    addView(Button(this@MainActivity).apply {
                        text = "Cancel timer change"
                        textSize = 12f
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.parseColor("#444444"))
                        setOnClickListener {
                            ScreenRuleManager.cancelTimerChange(this@MainActivity, rule.name)
                            refreshPartialAccessUI()
                        }
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(6) }
                    })
                }

                when {
                    ScreenRuleManager.PERMANENT_ON_THIS_FLAVOR -> {
                        // Permanent on this build: no removal button via UI
                    }
                    pendingMs != null -> {
                        addView(TextView(this@MainActivity).apply {
                            text = "Removal in ${formatLongDuration((pendingMs / 1000).toInt())}"
                            textSize = 12f
                            setTextColor(Color.RED)
                            setPadding(0, dp(6), 0, dp(4))
                        })
                        addView(Button(this@MainActivity).apply {
                            text = "Cancel removal"
                            setTextColor(Color.WHITE)
                            background = roundedBackground(Color.parseColor("#DC2626"))
                            setOnClickListener {
                                ScreenRuleManager.cancelRemoval(this@MainActivity, rule.name)
                                refreshPartialAccessUI()
                            }
                        })
                    }
                    else -> {
                        val actionsRow = LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            setPadding(0, dp(8), 0, 0)
                        }
                        actionsRow.addView(Button(this@MainActivity).apply {
                            text = "Timer"
                            textSize = 12f
                            setTextColor(Color.WHITE)
                            background = roundedBackground(Color.parseColor("#27272A"))
                            setOnClickListener {
                                showProtectionTimerDialog(rule.protectionDelaySec) { picked ->
                                    val outcome = ScreenRuleManager.requestUpdateProtectionDelay(this@MainActivity, rule.name, picked)
                                    when (outcome) {
                                        is ScreenRuleManager.TimerChangeOutcome.Immediate -> {
                                            Toast.makeText(this@MainActivity, "Timer updated: ${protectionTimerLabel(picked)}", Toast.LENGTH_SHORT).show()
                                        }
                                        is ScreenRuleManager.TimerChangeOutcome.Deferred -> {
                                            Toast.makeText(this@MainActivity, "Timer reduction: takes effect in ${formatLongDuration(outcome.seconds)}", Toast.LENGTH_LONG).show()
                                        }
                                        is ScreenRuleManager.TimerChangeOutcome.AlreadyPending -> {
                                            Toast.makeText(this@MainActivity, "A change is already pending", Toast.LENGTH_SHORT).show()
                                        }
                                        else -> {}
                                    }
                                    refreshPartialAccessUI()
                                }
                            }
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                marginEnd = dp(8)
                            }
                        })
                        actionsRow.addView(Button(this@MainActivity).apply {
                            text = "Remove"
                            textSize = 12f
                            setTextColor(Color.WHITE)
                            background = roundedBackground(Color.parseColor("#DC2626"))
                            setOnClickListener { onRemoveScreenRule(rule) }
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        })
                        addView(actionsRow)
                    }
                }
            }
            partialAccessContainer.addView(card)
        }
    }

    private fun onRemoveScreenRule(rule: ScreenRuleManager.ScreenRule) {
        when (val outcome = ScreenRuleManager.requestRemoval(this, rule.name)) {
            is ScreenRuleManager.RemovalOutcome.Permanent -> {
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Permanent rule")
                    .setMessage(
                        "On this build a partial-access rule can no longer be removed from the " +
                            "phone once created — only via adb from a PC. That is deliberate."
                    )
                    .setPositiveButton("Got it", null)
                    .show()
            }
            is ScreenRuleManager.RemovalOutcome.Immediate ->
                Toast.makeText(this, "Rule removed.", Toast.LENGTH_SHORT).show()
            is ScreenRuleManager.RemovalOutcome.Deferred -> {
                val scope = if (outcome.fromRuleTimer) "rule delay" else "general delay"
                Toast.makeText(
                    this,
                    "Removal scheduled in ${formatLongDuration(outcome.seconds)} ($scope).",
                    Toast.LENGTH_LONG
                ).show()
            }
            is ScreenRuleManager.RemovalOutcome.AlreadyPending ->
                Toast.makeText(
                    this,
                    "Removal already pending (${formatLongDuration((outcome.remainingMs / 1000).toInt())}).",
                    Toast.LENGTH_LONG
                ).show()
            is ScreenRuleManager.RemovalOutcome.NotFound ->
                Toast.makeText(this, "Rule not found.", Toast.LENGTH_SHORT).show()
        }
        refreshPartialAccessUI()
    }

    private fun startScreenRuleLearning() {
        if (AppWatcherService.serviceInstance == null) {
            Toast.makeText(
                this,
                "First enable Custos's accessibility service in Settings.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val apps = getInstalledLaunchableApps(forceRefresh = true)
        val selected = mutableSetOf<String>()
        val listView = buildAppCheckListView(apps, selected)
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Which app?")
            .setView(listView)
            .setPositiveButton("Next") { _, _ ->
                val pkg = selected.firstOrNull()
                if (pkg == null) {
                    Toast.makeText(this, "Pick an app.", Toast.LENGTH_SHORT).show()
                } else {
                    askScreenRuleDetails(pkg, apps.firstOrNull { it.packageName == pkg }?.label ?: pkg)
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }

    private fun askScreenRuleDetails(pkg: String, label: String) {
        val existingRules = ScreenRuleManager.load(this)
        val existingForPkg = existingRules.filter { it.packageName == pkg }

        // Find next unused rule index for this app
        var ruleIndex = existingForPkg.size + 1
        var defaultName = "$label — part $ruleIndex"
        while (existingRules.any { it.name.equals(defaultName, ignoreCase = true) }) {
            ruleIndex++
            defaultName = "$label — part $ruleIndex"
        }

        val nameInput = EditText(this).apply {
            setText(defaultName)
            hint = "e.g. $label — Stories, $label — Reels..."
            setTextColor(Color.parseColor("#F4F4F5"))
            selectAll()
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), 0)
            addView(TextView(this@MainActivity).apply {
                text = "Rule name"
                setTextColor(Color.parseColor("#666666"))
                textSize = 12f
            })
            addView(nameInput)
            addView(TextView(this@MainActivity).apply {
                text = if (existingForPkg.isNotEmpty()) {
                    "💡 You already have ${existingForPkg.size} rule(s) for $label. You can create multiple rules per app (e.g. to block different tabs or screens)."
                } else {
                    "💡 You can create multiple rules per app (e.g. to block different tabs or screens). Give each rule a distinct name."
                }
                setTextColor(Color.parseColor("#888888"))
                textSize = 11f
                setPadding(0, dp(4), 0, dp(6))
            })
        }

        var pickedTimer: Int? = null

        if (!ScreenRuleManager.PERMANENT_ON_THIS_FLAVOR) {
            val timerRow = buildProtectionTimerRow(pickedTimer) { picked ->
                pickedTimer = picked
            }
            layout.addView(timerRow)
        } else {
            layout.addView(TextView(this).apply {
                text = "🔒 Permanent on this build — removal requires an ADB command."
                setTextColor(Color.parseColor("#D32F2F"))
                textSize = 12f
                setPadding(0, dp(12), 0, dp(4))
            })
        }

        fun launchCapture(finalName: String, delaySec: Int) {
            val svc = AppWatcherService.serviceInstance
            if (svc == null) {
                Toast.makeText(this@MainActivity, "Accessibility service unavailable.", Toast.LENGTH_LONG).show()
                return
            }
            ScreenLearnSession.start(svc, pkg, finalName, delaySec)
            packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
        }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("New rule")
            .setView(layout)
            .setPositiveButton("Start capture") { _, _ ->
                val chosenName = nameInput.text.toString().trim().ifBlank { defaultName }
                val delaySec = if (ScreenRuleManager.PERMANENT_ON_THIS_FLAVOR) 0
                    else (pickedTimer ?: 0)

                val collision = existingRules.firstOrNull { it.name.equals(chosenName, ignoreCase = true) }
                if (collision != null) {
                    var suffix = 2
                    var autoUnique = "$chosenName ($suffix)"
                    while (existingRules.any { it.name.equals(autoUnique, ignoreCase = true) }) {
                        suffix++
                        autoUnique = "$chosenName ($suffix)"
                    }
                    val conflictBuilder = AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Rule already exists")
                        .setMessage("A rule named '$chosenName' already exists. Do you want to keep both rules?")
                        .setPositiveButton("Keep both ($autoUnique)") { _, _ ->
                            launchCapture(autoUnique, delaySec)
                        }
                        .setNeutralButton("Cancel", null)

                    if (!ScreenRuleManager.PERMANENT_ON_THIS_FLAVOR) {
                        conflictBuilder.setNegativeButton("Replace existing") { _, _ ->
                            launchCapture(chosenName, delaySec)
                        }
                    }
                    val conflictDialog = conflictBuilder.create()
                    styleDialogForDarkTheme(conflictDialog)
                    conflictDialog.show()
                } else {
                    launchCapture(chosenName, delaySec)
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        styleDialogForDarkTheme(dialog)
        dialog.show()
    }
}
