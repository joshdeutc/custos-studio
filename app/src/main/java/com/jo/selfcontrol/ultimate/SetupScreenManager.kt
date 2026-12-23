package com.jo.selfcontrol.ultimate

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Manages the full-screen Setup & Onboarding UI shown when the app is not fully configured.
 * Gated until all mandatory permissions (Accessibility, Usage Stats, Notifications) are granted.
 * Includes explicit guidance for unlocking Android 13+ "Restricted Settings" (Paramètres Restreints)
 * with specific instructions tailored for Google Pixel, Samsung (One UI), and Xiaomi/Redmi (MIUI/HyperOS).
 */
class SetupScreenManager(
    private val activity: Activity,
    private val onFinishSetup: () -> Unit
) {

    private lateinit var rootView: ScrollView
    private lateinit var contentContainer: LinearLayout
    private lateinit var brandInstructionsText: TextView
    private lateinit var finishButton: Button
    private lateinit var statusBannerText: TextView

    // Brand pill views for active selection styling
    private val brandPills = mutableMapOf<PermissionHelper.DeviceBrand, TextView>()
    private var selectedBrand = PermissionHelper.getDeviceBrand()

    // Permission row item holders
    private lateinit var a11yRow: PermissionRow
    private lateinit var usageRow: PermissionRow
    private lateinit var postNotifRow: PermissionRow
    private lateinit var notifListenerRow: PermissionRow
    private lateinit var dndRow: PermissionRow
    private lateinit var batteryRow: PermissionRow

    private class PermissionRow(
        val container: LinearLayout,
        val iconText: TextView,
        val titleText: TextView,
        val subtitleText: TextView,
        val actionButton: Button,
        val statusText: TextView
    )

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun roundedBackground(
        color: Int,
        radiusDp: Int = 16,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidthDp: Int = 0
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            if (strokeWidthDp > 0) {
                setStroke(dp(strokeWidthDp), strokeColor)
            }
        }
    }

    fun buildView(): View {
        rootView = ScrollView(activity).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#09090B"))
            isVerticalScrollBarEnabled = false
        }

        contentContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(48), dp(20), dp(96))
        }
        rootView.addView(contentContainer)

        // 1. Header
        buildHeader()

        // 2. Restricted Settings Guide (Android 13+)
        buildRestrictedSettingsSection()

        // 3. Permissions Checklist
        buildPermissionsChecklist()

        // 4. Footer & Unlock Action
        buildFooterAction()

        // Initial refresh
        refresh()

        return rootView
    }

    private fun buildHeader() {
        val title = TextView(activity).apply {
            text = "Welcome to Custos"
            setTextColor(Color.WHITE)
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val subtitle = TextView(activity).apply {
            text = "Initial setup required"
            setTextColor(Color.parseColor("#9E9E9E"))
            textSize = 15f
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(6), 0, dp(24))
        }
        contentContainer.addView(title)
        contentContainer.addView(subtitle)
    }

    private fun buildRestrictedSettingsSection() {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(Color.parseColor("#141417"), 18, Color.parseColor("#3F1D24"), 1)
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }

        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val icon = TextView(activity).apply {
            text = "⚠️"
            textSize = 20f
            setPadding(0, 0, dp(10), 0)
        }
        val cardTitle = TextView(activity).apply {
            text = "Restricted Settings (Android 13+)"
            setTextColor(Color.parseColor("#EF4444"))
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
        }
        headerRow.addView(icon)
        headerRow.addView(cardTitle)
        card.addView(headerRow)

        val desc = TextView(activity).apply {
            text = "On Android 13 and newer, the system may block Accessibility or Notification access (" +
                    "\"Restricted setting\") on some devices or manual installs. " +
                    "If Android blocks an option below, follow the steps for your device brand:"
            setTextColor(Color.parseColor("#C5C8D1"))
            textSize = 13.5f
            setPadding(0, dp(10), 0, dp(14))
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        card.addView(desc)

        // Brand Selector Pills
        val scrollPills = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, dp(12))
        }
        val pillsContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        for (brand in PermissionHelper.DeviceBrand.values()) {
            val isAutoDetected = brand == PermissionHelper.getDeviceBrand()
            val label = if (isAutoDetected) "${brand.displayName} (Detected)" else brand.displayName
            val pill = TextView(activity).apply {
                text = label
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(12), dp(8), dp(12), dp(8))
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, dp(8), 0) }
                layoutParams = lp
                setOnClickListener { selectBrand(brand) }
            }
            brandPills[brand] = pill
            pillsContainer.addView(pill)
        }
        scrollPills.addView(pillsContainer)
        card.addView(scrollPills)

        // Brand instruction box
        val instructionBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(Color.parseColor("#1C1C21"), 12)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        brandInstructionsText = TextView(activity).apply {
            setTextColor(Color.parseColor("#E0E3EB"))
            textSize = 13f
            setLineSpacing(dp(4).toFloat(), 1f)
        }
        instructionBox.addView(brandInstructionsText)
        card.addView(instructionBox)

        // Direct App Settings button
        val appSettingsBtn = Button(activity).apply {
            text = "⚙️ Open Custos App Settings"
            background = roundedBackground(Color.parseColor("#DC2626"), 12)
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply { setMargins(0, dp(14), 0, 0) }
            layoutParams = lp
            setOnClickListener {
                PermissionHelper.openAppDetailsSettings(activity)
            }
        }
        card.addView(appSettingsBtn)

        val layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, dp(24)) }
        card.layoutParams = layoutParams

        contentContainer.addView(card)
        updateBrandPillsUI()
    }

    private fun selectBrand(brand: PermissionHelper.DeviceBrand) {
        selectedBrand = brand
        updateBrandPillsUI()
    }

    private fun updateBrandPillsUI() {
        for ((brand, pill) in brandPills) {
            val isSelected = brand == selectedBrand
            if (isSelected) {
                pill.background = roundedBackground(Color.WHITE, 16)
                pill.setTextColor(Color.BLACK)
            } else {
                pill.background = roundedBackground(Color.parseColor("#1C1C21"), 16)
                pill.setTextColor(Color.parseColor("#8E92A4"))
            }
        }

        brandInstructionsText.text = when (selectedBrand) {
            PermissionHelper.DeviceBrand.PIXEL ->
                "📱 On Google Pixel / Stock Android:\n\n" +
                        "1. ⚠️ FIRST OF ALL: Tap the red button below \"Open Custos App Settings\".\n" +
                        "2. At the top right, tap the 3-dot menu (⋮) > \"Allow restricted settings\" (confirm with your PIN or fingerprint).\n" +
                        "   (Essential: otherwise Android blocks access to Notifications, Battery, and Accessibility).\n" +
                        "3. Return to Custos and grant permissions 1 to 5 (Usage Access, Notifications, Unrestricted Battery).\n" +
                        "4. Enable the Accessibility Service LAST (Step 6)!"

            PermissionHelper.DeviceBrand.SAMSUNG ->
                "📱 On Samsung (One UI):\n\n" +
                        "1. Grant permissions 1 to 5 first (Usage Access, Notifications, Unrestricted Battery).\n" +
                        "2. Try to enable Accessibility if prompted/blocked by the system.\n" +
                        "3. Open Custos App Settings using the button below.\n" +
                        "4. At the top right, tap the 3-dot menu (⋮) > \"Allow restricted settings\".\n" +
                        "5. On the same page, make sure \"Battery\" is set to \"Unrestricted\".\n" +
                        "6. Return here and enable Accessibility LAST."

            PermissionHelper.DeviceBrand.XIAOMI ->
                "📱 On Xiaomi / Redmi / POCO (MIUI & HyperOS):\n\n" +
                        "1. Grant the basic permissions first (Usage Access, Notifications, Battery).\n" +
                        "2. Open Custos App Settings below.\n" +
                        "3. Scroll down and tap \"Allow restricted settings\" (or via the 3-dot menu ⋮ at the top).\n" +
                        "4. Enable \"Auto-start\" and set Battery Saver to \"No restrictions\".\n" +
                        "5. Return here and enable the Accessibility Service LAST."

            PermissionHelper.DeviceBrand.OTHER ->
                "📱 On other Android devices:\n\n" +
                        "1. Grant all permissions first (Usage Access, Notifications, Battery).\n" +
                        "2. Open Custos App Settings below if restricted settings are blocked.\n" +
                        "3. Allow restricted settings via the (⋮) menu.\n" +
                        "4. Enable the Accessibility Service VERY LAST."
        }
    }

    private fun buildPermissionsChecklist() {
        val sectionTitle = TextView(activity).apply {
            text = "📋 Required Permissions"
            setTextColor(Color.WHITE)
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(12))
        }
        contentContainer.addView(sectionTitle)

        // 1. Usage Stats
        usageRow = createPermissionRow(
            icon = "⏱️",
            title = "1. Usage Access",
            badge = "REQUIRED",
            badgeColor = Color.parseColor("#EF4444"),
            subtitle = "Needed to measure time spent in each app and enforce your daily limits.",
            actionLabel = "Allow",
            onAction = { PermissionHelper.requestUsageStatsPermission(activity) }
        )
        contentContainer.addView(usageRow.container)

        // 2. Post Notifications
        postNotifRow = createPermissionRow(
            icon = "🔔",
            title = "2. App Notifications",
            badge = "REQUIRED",
            badgeColor = Color.parseColor("#EF4444"),
            subtitle = "Keeps the background protection service active and displays time alerts.",
            actionLabel = "Allow",
            onAction = { PermissionHelper.requestPostNotificationsPermission(activity) }
        )
        contentContainer.addView(postNotifRow.container)

        // 3. Battery Exemption
        batteryRow = createPermissionRow(
            icon = "⚡",
            title = "3. Unrestricted Battery",
            badge = "RECOMMENDED",
            badgeColor = Color.parseColor("#DC2626"),
            subtitle = "Prevents Android from stopping the protection service during deep sleep.",
            actionLabel = "Configure",
            onAction = { PermissionHelper.requestIgnoreBatteryOptimizations(activity) }
        )
        contentContainer.addView(batteryRow.container)

        // 4. Notification Listener
        notifListenerRow = createPermissionRow(
            icon = "🔕",
            title = "4. Notification Access",
            badge = "RECOMMENDED",
            badgeColor = Color.parseColor("#DC2626"),
            subtitle = "Allows Custos to mute and hide notifications from apps blocked by a curfew.",
            actionLabel = "Enable",
            onAction = { PermissionHelper.requestNotificationListenerPermission(activity) }
        )
        contentContainer.addView(notifListenerRow.container)

        // 5. DND Policy
        dndRow = createPermissionRow(
            icon = "🌙",
            title = "5. Do Not Disturb Access",
            badge = "OPTIONAL",
            badgeColor = Color.parseColor("#757575"),
            subtitle = "Automatically enables Do Not Disturb mode during scheduled curfews and Focus Mode.",
            actionLabel = "Enable",
            onAction = { PermissionHelper.requestNotificationPolicyPermission(activity) }
        )
        contentContainer.addView(dndRow.container)

        // Warning card before Accessibility
        val a11yWarningBox = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBackground(Color.parseColor("#2A1A05"), 10, Color.parseColor("#E65100"), 1)
            setPadding(dp(12), dp(12), dp(12), dp(14))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(4), 0, dp(8)) }
            layoutParams = lp
        }
        val warnIcon = TextView(activity).apply {
            text = "⚠️"
            textSize = 16f
            setPadding(0, 0, dp(8), 0)
        }
        val warnTxt = TextView(activity).apply {
            text = "ENABLE LAST: Accessibility protects System Settings from impulsive changes. Complete steps 1 to 5 above first!"
            setTextColor(Color.parseColor("#FFB74D"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(dp(3).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        a11yWarningBox.addView(warnIcon)
        a11yWarningBox.addView(warnTxt)
        contentContainer.addView(a11yWarningBox)

        // 6. Accessibility (MUST BE LAST)
        a11yRow = createPermissionRow(
            icon = "🛡️",
            title = "6. Accessibility Service",
            badge = "ENABLE LAST",
            badgeColor = Color.parseColor("#EF4444"),
            subtitle = "Blocks access to limited apps, enforces curfews, and protects your configured settings.",
            actionLabel = "Enable",
            onAction = { showAccessibilityDisclosureDialog() }
        )
        contentContainer.addView(a11yRow.container)
    }

    /**
     * Prominent in-app AccessibilityService disclosure required by Google Play policy
     * before redirecting the user to Android's Accessibility Settings.
     */
    private fun showAccessibilityDisclosureDialog() {
        android.app.AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog)
            .setTitle("Accessibility Service Disclosure")
            .setMessage(
                "Custos uses the Android AccessibilityService API solely to power its core self-control features:\n\n" +
                "• Detect when a limited, curfewed, or nuclear-blocked app opens so Custos can enforce your self-configured limits.\n" +
                "• Detect specific in-app sections (such as Reels, Shorts, or Discover feeds) when you configure Partial Access rules.\n" +
                "• Protect your chosen Delay/Lock settings from impulsive bypass.\n\n" +
                "Privacy guarantee: All inspection runs 100% locally on your device. Custos never reads passwords, private messages, or personal content, and never transmits Accessibility data off your device."
            )
            .setPositiveButton("I Understand & Continue") { _, _ ->
                PermissionHelper.requestAccessibilityPermission(activity)
            }
            .setNegativeButton("Decline", null)
            .show()
    }

    private fun createPermissionRow(
        icon: String,
        title: String,
        badge: String,
        badgeColor: Int,
        subtitle: String,
        actionLabel: String,
        onAction: () -> Unit
    ): PermissionRow {
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(Color.parseColor("#141417"), 14, Color.parseColor("#27272A"), 1)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, dp(12)) }
            layoutParams = lp
        }

        val topRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val iconView = TextView(activity).apply {
            text = icon
            textSize = 20f
            setPadding(0, 0, dp(10), 0)
        }
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
            layoutParams = lp
        }
        val titleView = TextView(activity).apply {
            text = title
            setTextColor(Color.parseColor("#F4F4F5"))
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
        }
        val badgeView = TextView(activity).apply {
            text = badge
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(badgeColor)
            background = roundedBackground(Color.argb(40, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor)), 6)
            setPadding(dp(7), dp(2), dp(7), dp(2))
            visibility = if (badge.isBlank()) View.GONE else View.VISIBLE
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(4), 0, 0) }
            layoutParams = lp
        }
        titleCol.addView(titleView)
        titleCol.addView(badgeView)

        val statusView = TextView(activity).apply {
            text = "✅ Active"
            setTextColor(Color.parseColor("#4CAF50"))
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            visibility = View.GONE
        }
        val actionBtn = Button(activity).apply {
            text = actionLabel
            background = roundedBackground(Color.parseColor("#DC2626"), 10)
            setTextColor(Color.WHITE)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(4), dp(14), dp(4))
            setOnClickListener { onAction() }
        }

        topRow.addView(iconView)
        topRow.addView(titleCol)
        topRow.addView(statusView)
        topRow.addView(actionBtn)
        container.addView(topRow)

        val subView = TextView(activity).apply {
            text = subtitle
            setTextColor(Color.parseColor("#8E92A4"))
            textSize = 12.5f
            setPadding(dp(30), dp(6), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        container.addView(subView)

        return PermissionRow(container, iconView, titleView, subView, actionBtn, statusView)
    }

    private fun buildFooterAction() {
        val footerBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(12), 0, dp(24))
        }

        statusBannerText = TextView(activity).apply {
            text = "Please grant all required permissions to continue..."
            setTextColor(Color.parseColor("#EF4444"))
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(12))
        }
        footerBox.addView(statusBannerText)

        finishButton = Button(activity).apply {
            text = "Continue to Custos →"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.BLACK)
            background = roundedBackground(Color.WHITE, 14)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(54)
            )
            layoutParams = lp
            setOnClickListener {
                if (PermissionHelper.isMandatorySetupComplete(activity)) {
                    onFinishSetup()
                }
            }
        }
        footerBox.addView(finishButton)

        contentContainer.addView(footerBox)
    }

    /**
     * Re-evaluates all permissions and updates UI checkmarks and actions.
     * Called on start, onResume, and during the periodic poll loop.
     */
    fun refresh() {
        val hasA11y = PermissionHelper.hasAccessibilityPermission(activity)
        val hasUsage = PermissionHelper.hasUsageStatsPermission(activity)
        val hasPostNotif = PermissionHelper.hasPostNotificationsPermission(activity)
        val hasNotifListener = PermissionHelper.hasNotificationListenerPermission(activity)
        val hasDnd = PermissionHelper.hasNotificationPolicyPermission(activity)
        val hasBattery = PermissionHelper.isIgnoringBatteryOptimizations(activity)

        updateRowState(a11yRow, hasA11y)
        updateRowState(usageRow, hasUsage)
        updateRowState(postNotifRow, hasPostNotif)
        updateRowState(notifListenerRow, hasNotifListener)
        updateRowState(dndRow, hasDnd)
        updateRowState(batteryRow, hasBattery)

        val mandatoryMissing = mutableListOf<String>()
        if (!hasA11y) mandatoryMissing.add("Accessibility")
        if (!hasUsage) mandatoryMissing.add("Usage Access")
        if (!hasPostNotif) mandatoryMissing.add("Notifications")

        if (mandatoryMissing.isEmpty()) {
            statusBannerText.text = "🎉 All required permissions are ready!"
            statusBannerText.setTextColor(Color.parseColor("#4CAF50"))
            finishButton.isEnabled = true
            finishButton.alpha = 1f
            finishButton.text = "Continue to Custos →"
            finishButton.background = roundedBackground(Color.WHITE, 14)
            finishButton.setTextColor(Color.BLACK)
        } else {
            statusBannerText.text = "⏳ ${mandatoryMissing.size} required step(s) remaining: ${mandatoryMissing.joinToString(", ")}"
            statusBannerText.setTextColor(Color.parseColor("#EF4444"))
            finishButton.isEnabled = false
            finishButton.alpha = 0.85f
            finishButton.text = "Setup incomplete"
            finishButton.background = roundedBackground(Color.parseColor("#27272A"), 14, Color.parseColor("#3F3F46"), 1)
            finishButton.setTextColor(Color.parseColor("#A1A1AA"))
        }
    }

    private fun updateRowState(row: PermissionRow, isGranted: Boolean) {
        if (isGranted) {
            row.statusText.visibility = View.VISIBLE
            row.actionButton.visibility = View.GONE
            row.container.background = roundedBackground(Color.parseColor("#0F1C14"), 14, Color.parseColor("#1B3D28"), 1)
        } else {
            row.statusText.visibility = View.GONE
            row.actionButton.visibility = View.VISIBLE
            row.container.background = roundedBackground(Color.parseColor("#141417"), 14, Color.parseColor("#27272A"), 1)
        }
    }
}

