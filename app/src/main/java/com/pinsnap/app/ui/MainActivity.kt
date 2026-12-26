package com.pinsnap.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.pinsnap.app.PinSnapApp
import com.pinsnap.app.R
import com.pinsnap.app.data.AppPrefs
import com.pinsnap.app.data.HistoryItem
import com.pinsnap.app.databinding.ActivityMainBinding
import com.pinsnap.app.databinding.SheetHistoryActionsBinding
import com.pinsnap.app.editor.ImageEditorActivity
import com.pinsnap.app.ocr.OcrResultActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: PinSnapApp
    private lateinit var historyAdapter: HistoryAdapter

    private var userManuallyToggledPerm = false
    private var permExpanded = true
    private var edgeTuneExpanded = false
    private var guideExpanded = false

    private val edgePalette = listOf(
        Color.parseColor("#2563EB"), // Cobalt Blue
        Color.parseColor("#06B6D4"), // Cyan
        Color.parseColor("#10B981"), // Emerald
        Color.parseColor("#F59E0B"), // Amber
        Color.parseColor("#F43F5E"), // Coral Red
        Color.parseColor("#EC4899"), // Rose Pink
        Color.parseColor("#8B5CF6"), // Violet
        Color.parseColor("#FFFFFF"), // Pure White
        Color.parseColor("#1E293B")  // Deep Slate
    )
    private val edgeColorViews = mutableListOf<View>()
    private val sheetTimeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    private val historyListener: () -> Unit = {
        runOnUiThread { refreshHistory() }
    }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshPermissionUi()
        app.syncOverlayServices()
    }

    private val galleryPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        app.pinManager.releaseHideToken("gallery_pick")
        if (uri != null) {
            pinImageFromUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        app = PinSnapApp.from(this)

        // Clean edge-to-edge insets + 120Hz preferred refresh rate for Samsung Galaxy S26+ (One UI)
        requestHighestRefreshRate()
        val basePadH = (18 * resources.displayMetrics.density).toInt()
        val basePadTop = (14 * resources.displayMetrics.density).toInt()
        val basePadBottom = (32 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(binding.mainScroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            binding.mainContent.setPadding(
                basePadH + bars.left,
                basePadTop + bars.top,
                basePadH + bars.right,
                basePadBottom + bars.bottom
            )
            insets
        }

        setupCollapsibles()
        setupPermissionsClicks()
        setupSettingsUi()
        setupQuickActions()
        setupHistoryList()
    }

    private fun requestHighestRefreshRate() {
        try {
            val bestMode = display?.supportedModes?.maxByOrNull { it.refreshRate }
            if (bestMode != null) {
                val attrs = window.attributes
                attrs.preferredDisplayModeId = bestMode.modeId
                window.attributes = attrs
            }
        } catch (_: Exception) {
        }
    }

    override fun onResume() {
        super.onResume()
        app.historyRepo.addChangeListener(historyListener)
        refreshPermissionUi()
        refreshHistory()
        app.syncOverlayServices()
    }

    override fun onPause() {
        super.onPause()
        app.historyRepo.removeChangeListener(historyListener)
    }

    private fun setupCollapsibles() {
        binding.permHeaderRow.setOnClickListener {
            userManuallyToggledPerm = true
            setPermExpanded(!permExpanded)
        }
        binding.tvGlobalStatusPill.setOnClickListener {
            userManuallyToggledPerm = true
            setPermExpanded(true)
        }
        binding.edgeTuneHeader.setOnClickListener {
            edgeTuneExpanded = !edgeTuneExpanded
            binding.edgeTuneBody.visibility = if (edgeTuneExpanded) View.VISIBLE else View.GONE
            binding.ivEdgeTuneChevron.animate().rotation(if (edgeTuneExpanded) 180f else 0f).setDuration(180).start()
        }
        binding.guideHeader.setOnClickListener {
            guideExpanded = !guideExpanded
            binding.tvGuideBody.visibility = if (guideExpanded) View.VISIBLE else View.GONE
            binding.ivGuideChevron.animate().rotation(if (guideExpanded) 180f else 0f).setDuration(180).start()
        }
    }

    private fun setPermExpanded(expanded: Boolean) {
        permExpanded = expanded
        binding.permBody.visibility = if (expanded) View.VISIBLE else View.GONE
        binding.ivPermChevron.animate().rotation(if (expanded) 180f else 0f).setDuration(180).start()
    }

    private fun setupQuickActions() {
        binding.btnCaptureNow.setOnClickListener {
            if (!app.hasOverlayPermission() || !app.isAccessibilityReady()) {
                userManuallyToggledPerm = true
                setPermExpanded(true)
                Toast.makeText(this, "请先开启「悬浮窗」和「无障碍」权限", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            moveTaskToBack(true)
            app.triggerScreenshot(extraDelayMs = 360L)
        }

        binding.btnPickGallery.setOnClickListener {
            if (!app.hasOverlayPermission()) {
                userManuallyToggledPerm = true
                setPermExpanded(true)
                Toast.makeText(this, "请先开启「悬浮窗权限」", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            app.pinManager.acquireHideToken("gallery_pick")
            galleryPickerLauncher.launch("image/*")
        }
    }

    private fun pinImageFromUri(uri: Uri) {
        try {
            val bitmap = contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
            if (bitmap == null) {
                Toast.makeText(this, "无法读取该图片", Toast.LENGTH_SHORT).show()
                return
            }
            val file = app.historyRepo.saveToHistory(bitmap)
            app.pinManager.pinBitmap(bitmap, file.absolutePath, null)
            app.syncOverlayServices()
            Toast.makeText(this, "已贴图到屏幕，拖拽四角可缩放，双击可打开菜单", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "读取图片失败：${e.localizedMessage}", Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("BatteryLife")
    private fun setupPermissionsClicks() {
        binding.btnOverlayPerm.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        binding.btnAccessibilityPerm.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnNotificationPerm.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        binding.btnBatteryPerm.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }
            }
        }

        binding.btnOpenAppInfo.setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun refreshPermissionUi() {
        val overlayOk = app.hasOverlayPermission()
        val a11yOk = app.isAccessibilityReady()
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(packageName)

        stylePermBadge(binding.btnOverlayPerm, overlayOk)
        stylePermBadge(binding.btnAccessibilityPerm, a11yOk)
        stylePermBadge(binding.btnNotificationPerm, notifOk)
        stylePermBadge(binding.btnBatteryPerm, batteryOk)

        val density = resources.displayMetrics.density
        val coreReady = overlayOk && a11yOk
        binding.tvGlobalStatusPill.text = if (coreReady) "● 已就绪" else "● 待授权"
        binding.tvGlobalStatusPill.setTextColor(
            ContextCompat.getColor(this, if (coreReady) R.color.status_ok else R.color.status_warn)
        )
        binding.tvGlobalStatusPill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 20f * density
            setColor(
                ContextCompat.getColor(this@MainActivity, if (coreReady) R.color.status_ok_bg else R.color.status_warn_bg)
            )
        }

        if (coreReady) {
            binding.tvPermCardTitle.text = "权限已就绪"
            binding.tvPermCardSummary.text = if (batteryOk) "三星保活与核心权限已全部开启 · 点此管理" else "核心截屏权限已开启 · 建议将电池设为不受限制"
        } else {
            binding.tvPermCardTitle.text = "需要开启基础权限"
            binding.tvPermCardSummary.text = "开启悬浮窗与无障碍后即可全局手势截屏"
        }

        // Auto-collapse permission wall once core permissions are granted for a super clean daily home screen
        if (!userManuallyToggledPerm) {
            setPermExpanded(!coreReady)
        }

        binding.samsungTipBox.visibility = if (a11yOk && batteryOk) View.GONE else View.VISIBLE
    }

    private fun stylePermBadge(tv: TextView, granted: Boolean) {
        val density = resources.displayMetrics.density
        tv.text = if (granted) "已开启 ✓" else "去开启"
        tv.setTextColor(
            ContextCompat.getColor(this, if (granted) R.color.status_ok else R.color.status_warn)
        )
        tv.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 16f * density
            setColor(
                ContextCompat.getColor(this@MainActivity, if (granted) R.color.status_ok_bg else R.color.status_warn_bg)
            )
        }
    }

    private fun setupSettingsUi() {
        val prefs = app.prefs

        binding.switchAutoBoot.isChecked = prefs.autoStartOnBoot
        binding.switchAutoBoot.setOnCheckedChangeListener { _, checked ->
            prefs.autoStartOnBoot = checked
        }

        binding.switchEdgeHandle.isChecked = prefs.edgeHandleEnabled
        binding.switchEdgeHandle.setOnCheckedChangeListener { _, checked ->
            prefs.edgeHandleEnabled = checked
            app.syncOverlayServices()
        }

        binding.btnTriggerTap.setOnClickListener {
            prefs.edgeTriggerMode = AppPrefs.TRIGGER_TAP
            refreshTriggerModeButtons()
        }
        binding.btnTriggerSwipe.setOnClickListener {
            prefs.edgeTriggerMode = AppPrefs.TRIGGER_SWIPE
            refreshTriggerModeButtons()
        }
        binding.btnTriggerBoth.setOnClickListener {
            prefs.edgeTriggerMode = AppPrefs.TRIGGER_BOTH
            refreshTriggerModeButtons()
        }
        refreshTriggerModeButtons()

        binding.switchIdleFade.isChecked = prefs.edgeIdleFadeEnabled
        binding.switchIdleFade.setOnCheckedChangeListener { _, checked ->
            prefs.edgeIdleFadeEnabled = checked
            app.edgeGestureManager.wakeUp()
            refreshEdgePreview()
        }

        binding.btnSideLeft.setOnClickListener {
            prefs.edgeHandleXFraction = 0.0f
            app.edgeGestureManager.updateLayoutFromPrefs()
            refreshSnapPositionButtons()
            Toast.makeText(this, "已归位到左侧（长按可拖到任意位置）", Toast.LENGTH_SHORT).show()
        }
        binding.btnSideCenter.setOnClickListener {
            prefs.edgeHandleXFraction = 0.5f
            prefs.edgeHandleYFraction = 0.5f
            app.edgeGestureManager.updateLayoutFromPrefs()
            refreshSnapPositionButtons()
            Toast.makeText(this, "已移至屏幕中央（长按可拖到任意位置）", Toast.LENGTH_SHORT).show()
        }
        binding.btnSideRight.setOnClickListener {
            prefs.edgeHandleXFraction = 1.0f
            app.edgeGestureManager.updateLayoutFromPrefs()
            refreshSnapPositionButtons()
            Toast.makeText(this, "已归位到右侧（长按可拖到任意位置）", Toast.LENGTH_SHORT).show()
        }
        refreshSnapPositionButtons()

        setupEdgeColorPicker()
        setupEdgeSizeSliders()
        refreshEdgePreview()

        binding.switchAreaCrop.isChecked = prefs.areaCropEnabled
        binding.switchAreaCrop.setOnCheckedChangeListener { _, checked ->
            prefs.areaCropEnabled = checked
        }

        binding.switchShake.isChecked = prefs.shakeToCapture
        binding.switchShake.setOnCheckedChangeListener { _, checked ->
            prefs.shakeToCapture = checked
            app.syncOverlayServices()
        }

        binding.switchAutoSave.isChecked = prefs.autoSaveToGallery
        binding.switchAutoSave.setOnCheckedChangeListener { _, checked ->
            prefs.autoSaveToGallery = checked
        }

        binding.switchHidePins.isChecked = prefs.hidePinsDuringCapture
        binding.switchHidePins.setOnCheckedChangeListener { _, checked ->
            prefs.hidePinsDuringCapture = checked
        }

        binding.btnDelay0.setOnClickListener {
            prefs.captureDelaySec = 0
            refreshDelayButtons()
        }
        binding.btnDelay3.setOnClickListener {
            prefs.captureDelaySec = 3
            refreshDelayButtons()
        }
        binding.btnDelay5.setOnClickListener {
            prefs.captureDelaySec = 5
            refreshDelayButtons()
        }
        refreshDelayButtons()
    }

    private fun refreshEdgePreview() {
        val prefs = app.prefs
        val density = resources.displayMetrics.density
        val colorInt = prefs.edgeHandleColor
        val isLight = Color.luminance(colorInt) > 0.78f
        val strokeColor = if (isLight) Color.argb(140, 30, 41, 59) else Color.argb(190, 255, 255, 255)

        val previewLenPx = ((prefs.edgeHandleHeightDp * 0.62f).coerceIn(28f, 92f) * density).toInt()
        val previewThickPx = ((prefs.edgeHandleWidthDp * 0.85f).coerceIn(4f, 22f) * density).toInt()

        fun buildPill(): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(colorInt)
            cornerRadius = minOf(previewLenPx, previewThickPx) / 2f
            setStroke((1f * density).toInt().coerceAtLeast(1), strokeColor)
        }

        binding.previewActiveBar.layoutParams = LinearLayout.LayoutParams(previewLenPx, previewThickPx)
        binding.previewActiveBar.background = buildPill()
        binding.previewActiveBar.alpha = ((100 - prefs.edgeActiveTransparencyPct) / 100f).coerceIn(0.2f, 1f)

        binding.previewIdleBar.layoutParams = LinearLayout.LayoutParams(previewLenPx, previewThickPx)
        binding.previewIdleBar.background = buildPill()
        binding.previewIdleBar.alpha = if (prefs.edgeIdleFadeEnabled) {
            ((100 - prefs.edgeIdleTransparencyPct) / 100f).coerceIn(0.05f, 1f)
        } else {
            binding.previewActiveBar.alpha
        }

        binding.tvPreviewActiveLabel.text = "唤醒显示 · ${prefs.edgeActiveTransparencyPct}%透明"
        binding.tvPreviewIdleLabel.text = if (prefs.edgeIdleFadeEnabled) {
            "${prefs.edgeIdleDelaySec}秒闲置 · ${prefs.edgeIdleTransparencyPct}%透明"
        } else {
            "常亮不淡化"
        }
        binding.tvEdgeTuneSummary.text =
            "长度 ${prefs.edgeHandleHeightDp}dp · 粗细 ${prefs.edgeHandleWidthDp}dp · ${prefs.edgeIdleDelaySec}秒淡化至 ${prefs.edgeIdleTransparencyPct}%"
    }

    private fun setupEdgeColorPicker() {
        val density = resources.displayMetrics.density
        val size = (30 * density).toInt()
        val margin = (9 * density).toInt()
        binding.edgeColorContainer.removeAllViews()
        edgeColorViews.clear()

        edgePalette.forEach { colorInt ->
            val v = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginEnd = margin
                }
                setOnClickListener {
                    app.prefs.edgeHandleColor = colorInt
                    app.edgeGestureManager.updateLayoutFromPrefs()
                    refreshEdgeColorSelection(colorInt)
                    refreshEdgePreview()
                }
            }
            edgeColorViews.add(v)
            binding.edgeColorContainer.addView(v)
        }
        refreshEdgeColorSelection(app.prefs.edgeHandleColor)
    }

    private fun refreshEdgeColorSelection(selectedColor: Int) {
        val density = resources.displayMetrics.density
        edgeColorViews.forEachIndexed { i, view ->
            val colorInt = edgePalette[i]
            val selected = colorInt == selectedColor
            val isWhite = colorInt == Color.WHITE
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(colorInt)
                setStroke(
                    ((if (selected) 3f else 1.2f) * density).toInt(),
                    when {
                        selected -> Color.parseColor("#2563EB")
                        isWhite -> Color.parseColor("#94A3B8")
                        else -> Color.parseColor("#CBD5E1")
                    }
                )
            }
            view.scaleX = if (selected) 1.16f else 1.0f
            view.scaleY = if (selected) 1.16f else 1.0f
        }
    }

    private fun setupEdgeSizeSliders() {
        val prefs = app.prefs

        binding.seekEdgeLength.progress = (prefs.edgeHandleHeightDp - 36).coerceIn(0, 124)
        binding.tvEdgeLength.text = "${prefs.edgeHandleHeightDp}dp"
        binding.seekEdgeLength.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val dp = 36 + progress
                prefs.edgeHandleHeightDp = dp
                binding.tvEdgeLength.text = "${dp}dp"
                app.edgeGestureManager.updateLayoutFromPrefs()
                refreshEdgePreview()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        binding.seekEdgeWidth.progress = (prefs.edgeHandleWidthDp - 4).coerceIn(0, 28)
        binding.tvEdgeWidth.text = "${prefs.edgeHandleWidthDp}dp"
        binding.seekEdgeWidth.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val dp = 4 + progress
                prefs.edgeHandleWidthDp = dp
                binding.tvEdgeWidth.text = "${dp}dp"
                app.edgeGestureManager.updateLayoutFromPrefs()
                refreshEdgePreview()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        binding.seekActiveTrans.progress = prefs.edgeActiveTransparencyPct.coerceIn(0, 80)
        binding.tvActiveTrans.text = "${prefs.edgeActiveTransparencyPct}%"
        binding.seekActiveTrans.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                prefs.edgeActiveTransparencyPct = progress
                binding.tvActiveTrans.text = "${progress}%"
                app.edgeGestureManager.previewAlpha((100 - progress) / 100f)
                refreshEdgePreview()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                app.edgeGestureManager.wakeUp()
            }
        })

        binding.seekIdleTrans.progress = prefs.edgeIdleTransparencyPct.coerceIn(0, 100)
        binding.tvIdleTrans.text = "${prefs.edgeIdleTransparencyPct}%"
        binding.seekIdleTrans.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                prefs.edgeIdleTransparencyPct = progress
                binding.tvIdleTrans.text = "${progress}%"
                app.edgeGestureManager.previewAlpha((100 - progress) / 100f)
                refreshEdgePreview()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                app.edgeGestureManager.wakeUp()
            }
        })

        binding.seekIdleDelay.progress = (prefs.edgeIdleDelaySec - 1).coerceIn(0, 59)
        binding.tvIdleDelay.text = "${prefs.edgeIdleDelaySec}秒"
        binding.seekIdleDelay.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val sec = 1 + progress
                prefs.edgeIdleDelaySec = sec
                binding.tvIdleDelay.text = "${sec}秒"
                refreshEdgePreview()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                app.edgeGestureManager.wakeUp()
            }
        })
    }

    private fun refreshTriggerModeButtons() {
        val mode = app.prefs.edgeTriggerMode
        styleSegmentItem(binding.btnTriggerTap, mode == AppPrefs.TRIGGER_TAP)
        styleSegmentItem(binding.btnTriggerSwipe, mode == AppPrefs.TRIGGER_SWIPE)
        styleSegmentItem(binding.btnTriggerBoth, mode == AppPrefs.TRIGGER_BOTH)
    }

    private fun refreshSnapPositionButtons() {
        val xFrac = app.prefs.edgeHandleXFraction
        styleSegmentItem(binding.btnSideLeft, xFrac <= 0.1f)
        styleSegmentItem(binding.btnSideCenter, xFrac in 0.11f..0.89f)
        styleSegmentItem(binding.btnSideRight, xFrac >= 0.9f)
    }

    private fun refreshDelayButtons() {
        val sec = app.prefs.captureDelaySec
        styleSegmentItem(binding.btnDelay0, sec == 0)
        styleSegmentItem(binding.btnDelay3, sec == 3)
        styleSegmentItem(binding.btnDelay5, sec == 5)
    }

    private fun styleSegmentItem(tv: TextView, selected: Boolean) {
        if (selected) {
            tv.setBackgroundResource(R.drawable.bg_segment_active)
            tv.setTextColor(ContextCompat.getColor(this, R.color.primary))
            tv.setTypeface(null, Typeface.BOLD)
            tv.elevation = 2f * resources.displayMetrics.density
        } else {
            tv.background = null
            tv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            tv.setTypeface(null, Typeface.NORMAL)
            tv.elevation = 0f
        }
    }

    private fun setupHistoryList() {
        historyAdapter = HistoryAdapter(
            onItemClick = { item -> showHistoryBottomSheet(item) },
            onSelectionChanged = { selectionMode, selectedCount ->
                updateHistoryActionBar(selectionMode, selectedCount)
            }
        )
        binding.rvHistory.layoutManager = GridLayoutManager(this, 3)
        binding.rvHistory.adapter = historyAdapter

        binding.btnSelectHistory.setOnClickListener {
            historyAdapter.enterSelectionMode()
        }

        binding.btnSelectAllHistory.setOnClickListener {
            historyAdapter.toggleSelectAll()
        }

        binding.btnCancelSelectHistory.setOnClickListener {
            historyAdapter.exitSelectionMode()
        }

        binding.btnDeleteSelectedHistory.setOnClickListener {
            val selected = historyAdapter.getSelectedFiles()
            if (selected.isEmpty()) {
                Toast.makeText(this, "请先勾选要删除的截图", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            AlertDialog.Builder(this)
                .setTitle("删除选中的 ${selected.size} 张截图？")
                .setMessage("仅删除临时记录，不会影响已保存到系统相册的图片。")
                .setPositiveButton("删除") { _, _ ->
                    val deleted = app.historyRepo.deleteHistoryItems(selected)
                    historyAdapter.exitSelectionMode()
                    refreshHistory()
                    Toast.makeText(this, "已删除 $deleted 张临时截图", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("取消", null)
                .show()
        }

        binding.btnClearHistory.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("清空全部临时截图？")
                .setMessage("不会影响已保存到系统相册的图片。")
                .setPositiveButton("清空") { _, _ ->
                    historyAdapter.exitSelectionMode()
                    app.historyRepo.clearHistory()
                    refreshHistory()
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun updateHistoryActionBar(selectionMode: Boolean, selectedCount: Int) {
        val hasItems = historyAdapter.itemCount > 0
        binding.historyNormalActions.visibility = if (hasItems && !selectionMode) View.VISIBLE else View.GONE
        binding.historySelectActions.visibility = if (hasItems && selectionMode) View.VISIBLE else View.GONE
        if (selectionMode) {
            binding.btnSelectAllHistory.text = if (historyAdapter.isAllSelected()) "取消全选" else "全选"
            binding.btnDeleteSelectedHistory.text = "删除($selectedCount)"
            binding.btnDeleteSelectedHistory.alpha = if (selectedCount > 0) 1f else 0.4f
        }
    }

    private fun refreshHistory() {
        val list = app.historyRepo.listHistory()
        historyAdapter.submitList(list)
        binding.tvHistoryHeader.text = "最近临时截图 (${list.size}/${com.pinsnap.app.data.HistoryRepository.MAX_HISTORY})"
        binding.tvEmptyHistory.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        binding.rvHistory.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        updateHistoryActionBar(historyAdapter.isSelectionMode, historyAdapter.getSelectedFiles().size)
    }

    private fun showHistoryBottomSheet(item: HistoryItem) {
        val dialog = BottomSheetDialog(this)
        val sheet = SheetHistoryActionsBinding.inflate(layoutInflater)
        dialog.setContentView(sheet.root)
        dialog.window?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(Color.TRANSPARENT)

        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
        val preview = BitmapFactory.decodeFile(item.file.absolutePath, opts)
        sheet.ivSheetPreview.setImageBitmap(preview)
        sheet.tvSheetMeta.text = sheetTimeFmt.format(Date(item.lastModified))

        sheet.actPin.setOnClickListener {
            dialog.dismiss()
            if (!app.hasOverlayPermission()) {
                Toast.makeText(this, "请先开启悬浮窗权限", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val bmp = app.historyRepo.loadBitmap(item.file.absolutePath) ?: return@setOnClickListener
            app.pinManager.pinBitmap(bmp, item.file.absolutePath, null)
            app.syncOverlayServices()
            Toast.makeText(this, "已重新贴图，拖动四角可缩放，双击可打开菜单", Toast.LENGTH_SHORT).show()
        }

        sheet.actEdit.setOnClickListener {
            dialog.dismiss()
            ImageEditorActivity.start(this, item.file.absolutePath, pinId = null)
        }

        sheet.actOcr.setOnClickListener {
            dialog.dismiss()
            OcrResultActivity.start(this, item.file.absolutePath)
        }

        sheet.actShare.setOnClickListener {
            dialog.dismiss()
            val bmp = app.historyRepo.loadBitmap(item.file.absolutePath) ?: return@setOnClickListener
            app.historyRepo.shareBitmap(bmp)
        }

        sheet.actCopy.setOnClickListener {
            dialog.dismiss()
            val bmp = app.historyRepo.loadBitmap(item.file.absolutePath) ?: return@setOnClickListener
            val ok = app.historyRepo.copyBitmapToClipboard(bmp)
            Toast.makeText(this, if (ok) "已复制到剪贴板" else "复制失败", Toast.LENGTH_SHORT).show()
        }

        sheet.actSave.setOnClickListener {
            dialog.dismiss()
            val bmp = app.historyRepo.loadBitmap(item.file.absolutePath) ?: return@setOnClickListener
            val ok = app.historyRepo.saveBitmapToGallery(bmp)
            Toast.makeText(this, if (ok) "已保存到相册 Pictures/PinSnap" else "保存失败", Toast.LENGTH_SHORT).show()
        }

        sheet.actDelete.setOnClickListener {
            dialog.dismiss()
            app.historyRepo.deleteHistoryItem(item.file)
        }

        dialog.show()
    }
}
