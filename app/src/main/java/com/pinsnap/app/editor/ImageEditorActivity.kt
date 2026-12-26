package com.pinsnap.app.editor

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PointF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.pinsnap.app.PinSnapApp
import com.pinsnap.app.R
import com.pinsnap.app.databinding.ActivityImageEditorBinding
import com.pinsnap.app.ocr.OcrResultActivity

class ImageEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityImageEditorBinding
    private var filePath: String = ""
    private var pinId: String? = null

    private val palette = listOf(
        Color.parseColor("#F43F5E"), // Coral Red
        Color.parseColor("#F59E0B"), // Amber
        Color.parseColor("#10B981"), // Emerald
        Color.parseColor("#3B82F6"), // Cobalt
        Color.parseColor("#A855F7"), // Violet
        Color.parseColor("#FFFFFF"), // White
        Color.parseColor("#111827")  // Black
    )

    private data class ToolSpec(val tool: AnnotationCanvasView.Tool, val iconRes: Int, val label: String)

    private val toolSpecs = listOf(
        ToolSpec(AnnotationCanvasView.Tool.PEN, R.drawable.ic_tool_pen, "画笔"),
        ToolSpec(AnnotationCanvasView.Tool.ARROW, R.drawable.ic_tool_arrow, "箭头"),
        ToolSpec(AnnotationCanvasView.Tool.RECT, R.drawable.ic_tool_rect, "方框"),
        ToolSpec(AnnotationCanvasView.Tool.OVAL, R.drawable.ic_tool_oval, "圆圈"),
        ToolSpec(AnnotationCanvasView.Tool.HIGHLIGHTER, R.drawable.ic_tool_highlighter, "荧光笔"),
        ToolSpec(AnnotationCanvasView.Tool.MOSAIC, R.drawable.ic_tool_mosaic, "马赛克"),
        ToolSpec(AnnotationCanvasView.Tool.BLUR, R.drawable.ic_tool_blur, "模糊"),
        ToolSpec(AnnotationCanvasView.Tool.TEXT, R.drawable.ic_tool_text, "文字")
    )

    private val colorViews = mutableListOf<View>()
    private val toolTiles = mutableMapOf<AnnotationCanvasView.Tool, Triple<LinearLayout, ImageView, TextView>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityImageEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Lock 120Hz LTPO smoothness on Samsung S26+ for ultra-responsive brush & mosaic drawing
        try {
            display?.supportedModes?.maxByOrNull { it.refreshRate }?.let { best ->
                val attrs = window.attributes
                attrs.preferredDisplayModeId = best.modeId
                window.attributes = attrs
            }
        } catch (_: Exception) {
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.editorRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        filePath = intent.getStringExtra(EXTRA_FILE_PATH) ?: ""
        pinId = intent.getStringExtra(EXTRA_PIN_ID)

        val app = PinSnapApp.from(this)
        app.pinManager.acquireHideToken(HIDE_TOKEN)
        app.edgeGestureManager.setTemporaryHidden(true)

        val bitmap = app.historyRepo.loadBitmap(filePath)
        if (bitmap == null) {
            Toast.makeText(this, "图片加载失败", Toast.LENGTH_SHORT).show()
            finishCleanly()
            return
        }

        binding.canvasView.setBitmap(bitmap)
        binding.canvasView.currentColor = palette[0]
        binding.canvasView.onHistoryChanged = { updateUndoRedoButtons() }
        binding.canvasView.onRequestTextInput = { bmpPoint -> showTextInputDialog(bmpPoint) }

        setupTopActions()
        setupColors()
        setupTools()
        setupStrokeSeek()
        updateUndoRedoButtons()
    }

    private fun setupTopActions() {
        val app = PinSnapApp.from(this)
        binding.btnCancel.setOnClickListener { finishCleanly() }
        binding.btnUndo.setOnClickListener { binding.canvasView.undo() }
        binding.btnRedo.setOnClickListener { binding.canvasView.redo() }

        binding.btnOcr.setOnClickListener {
            val rendered = binding.canvasView.renderFinalBitmap() ?: return@setOnClickListener
            val saved = app.historyRepo.saveToHistory(rendered, overwritePath = filePath)
            OcrResultActivity.start(this, saved.absolutePath)
        }

        binding.btnShare.setOnClickListener {
            val rendered = binding.canvasView.renderFinalBitmap() ?: return@setOnClickListener
            app.historyRepo.saveToHistory(rendered, overwritePath = filePath)
            app.historyRepo.shareBitmap(rendered)
        }

        binding.btnCopy.setOnClickListener {
            val rendered = binding.canvasView.renderFinalBitmap() ?: return@setOnClickListener
            val ok = app.historyRepo.copyBitmapToClipboard(rendered)
            Toast.makeText(this, if (ok) "已复制到剪贴板" else "复制失败", Toast.LENGTH_SHORT).show()
        }

        binding.btnSave.setOnClickListener {
            val rendered = binding.canvasView.renderFinalBitmap() ?: return@setOnClickListener
            val ok = app.historyRepo.saveBitmapToGallery(rendered)
            Toast.makeText(this, if (ok) "已保存到相册 Pictures/PinSnap" else "保存失败", Toast.LENGTH_SHORT).show()
        }

        binding.btnDonePin.setOnClickListener {
            val rendered = binding.canvasView.renderFinalBitmap() ?: return@setOnClickListener
            val saved = app.historyRepo.saveToHistory(rendered, overwritePath = filePath)
            val existingPinId = pinId
            if (existingPinId != null && app.pinManager.updatePinBitmap(existingPinId, rendered, saved.absolutePath)) {
                Toast.makeText(this, "已更新悬浮贴图", Toast.LENGTH_SHORT).show()
            } else {
                app.pinManager.pinBitmap(rendered, saved.absolutePath, null)
                app.syncOverlayServices()
            }
            finishCleanly()
        }
    }

    private fun setupColors() {
        val density = resources.displayMetrics.density
        val size = (25 * density).toInt()
        val margin = (7 * density).toInt()

        palette.forEachIndexed { index, colorInt ->
            val v = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginEnd = margin
                }
                setOnClickListener {
                    binding.canvasView.currentColor = colorInt
                    refreshColorSelection(index)
                }
            }
            colorViews.add(v)
            binding.colorContainer.addView(v)
        }
        refreshColorSelection(0)
    }

    private fun refreshColorSelection(selectedIndex: Int) {
        val density = resources.displayMetrics.density
        colorViews.forEachIndexed { i, view ->
            val selected = i == selectedIndex
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette[i])
                setStroke(
                    ((if (selected) 2.8f else 1.2f) * density).toInt(),
                    if (selected) Color.parseColor("#38BDF8") else Color.parseColor("#475569")
                )
            }
            view.scaleX = if (selected) 1.18f else 1.0f
            view.scaleY = if (selected) 1.18f else 1.0f
        }
    }

    private fun setupTools() {
        val density = resources.displayMetrics.density
        toolSpecs.forEach { spec ->
            val iv = ImageView(this).apply {
                setImageResource(spec.iconRes)
            }
            val tv = TextView(this).apply {
                text = spec.label
                textSize = 11f
                gravity = Gravity.CENTER
            }
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumWidth = (56 * density).toInt()
                setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (6 * density).toInt()
                }
                addView(iv, LinearLayout.LayoutParams((19 * density).toInt(), (19 * density).toInt()))
                addView(
                    tv,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = (4 * density).toInt()
                    }
                )
                setOnClickListener {
                    binding.canvasView.currentTool = spec.tool
                    refreshToolSelection(spec.tool)
                }
            }
            toolTiles[spec.tool] = Triple(tile, iv, tv)
            binding.toolContainer.addView(tile)
        }
        refreshToolSelection(AnnotationCanvasView.Tool.PEN)
    }

    private fun refreshToolSelection(selected: AnnotationCanvasView.Tool) {
        val density = resources.displayMetrics.density
        toolTiles.forEach { (tool, triple) ->
            val (tile, iv, tv) = triple
            val active = tool == selected
            val fg = if (active) Color.WHITE else Color.parseColor("#94A3B8")
            iv.setColorFilter(fg)
            tv.setTextColor(fg)
            tv.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            tile.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * density
                setColor(if (active) Color.parseColor("#2563EB") else Color.parseColor("#1E293B"))
                if (active) {
                    setStroke((1f * density).toInt().coerceAtLeast(1), Color.parseColor("#60A5FA"))
                }
            }
        }
    }

    private fun setupStrokeSeek() {
        binding.seekStroke.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.canvasView.strokeScale = 0.5f + (progress / 10f)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun updateUndoRedoButtons() {
        binding.btnUndo.alpha = if (binding.canvasView.canUndo()) 1f else 0.30f
        binding.btnRedo.alpha = if (binding.canvasView.canRedo()) 1f else 0.30f
    }

    private fun showTextInputDialog(bmpPoint: PointF) {
        val input = EditText(this).apply {
            hint = "输入批注文字..."
            setSingleLine(false)
            maxLines = 3
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val wrapper = LinearLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(this)
            .setTitle("添加文字批注")
            .setView(wrapper)
            .setPositiveButton("添加") { _, _ ->
                val text = input.text?.toString()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    binding.canvasView.addTextAnnotation(text, bmpPoint)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun finishCleanly() {
        if (isTaskRoot) {
            finishAndRemoveTask()
        } else {
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        finishCleanly()
    }

    override fun onDestroy() {
        val app = PinSnapApp.from(this)
        app.pinManager.releaseHideToken(HIDE_TOKEN)
        app.edgeGestureManager.setTemporaryHidden(false)
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_FILE_PATH = "extra_file_path"
        private const val EXTRA_PIN_ID = "extra_pin_id"
        private const val HIDE_TOKEN = "image_editor"

        fun start(context: Context, filePath: String, pinId: String?) {
            val intent = Intent(context, ImageEditorActivity::class.java).apply {
                putExtra(EXTRA_FILE_PATH, filePath)
                if (pinId != null) putExtra(EXTRA_PIN_ID, pinId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
            context.startActivity(intent)
        }
    }
}
