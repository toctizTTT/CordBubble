package com.cordbubble.app.overlay

import android.content.Context
import android.content.res.ColorStateList
import android.provider.Settings
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.cordbubble.app.R
import com.cordbubble.app.compat.OemCompatibilityHelper

/**
 * Swiss Minimal Collapsible Navigation Rail (pattern #040 adapted to flat #141414 / 1dp #262626 / #E31B1B).
 * Collapses to 60dp (icons + 3dp red indicator) and expands smoothly to 176dp via SpringAnimation.
 * Automatically disables animation when system "Remove animations" is enabled.
 */
class SwissCollapsibleRail @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    data class Destination(
        val id: String,
        val label: String,
        val iconRes: Int,
        val showDot: Boolean = false
    )

    private val collapsedWidthPx = OemCompatibilityHelper.dpToPx(context, 60)
    private val expandedWidthPx = OemCompatibilityHelper.dpToPx(context, 176)
    private val inflater = LayoutInflater.from(context)

    private val itemsContainer: LinearLayout
    private val tvBrandTitle: TextView
    private val ivChevron: ImageView
    private val btnToggle: View
    private val borderLine: View

    private val rowViews = linkedMapOf<String, View>()
    private var selectedId: String = ""
    private var isExpanded: Boolean = false
    private var onSelect: ((String) -> Unit)? = null
    private var onExpandedChanged: ((Boolean) -> Unit)? = null

    private val widthHolder = FloatValueHolder(collapsedWidthPx.toFloat())
    private val widthSpring = SpringAnimation(widthHolder).apply {
        spring = SpringForce().apply {
            stiffness = SpringForce.STIFFNESS_MEDIUM_LOW
            dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
        }
        addUpdateListener { _, value, _ ->
            val lp = layoutParams
            if (lp != null) {
                lp.width = value.toInt()
                layoutParams = lp
            }
        }
    }

    init {
        inflater.inflate(R.layout.view_collapsible_rail, this, true)
        elevation = 0f
        itemsContainer = findViewById(R.id.railItemsContainer)
        tvBrandTitle = findViewById(R.id.tvRailBrandTitle)
        ivChevron = findViewById(R.id.ivRailChevron)
        btnToggle = findViewById(R.id.btnRailToggle)
        borderLine = findViewById(R.id.railBorderLine)

        btnToggle.setOnClickListener { toggleExpanded() }
    }

    fun setBorderOnLeft(onLeft: Boolean) {
        val lp = borderLine.layoutParams as? LayoutParams ?: return
        lp.gravity = if (onLeft) Gravity.START else Gravity.END
        borderLine.layoutParams = lp
    }

    fun setDestinations(
        destinations: List<Destination>,
        initialSelectedId: String,
        onItemSelected: (String) -> Unit
    ) {
        onSelect = onItemSelected
        selectedId = initialSelectedId
        itemsContainer.removeAllViews()
        rowViews.clear()

        destinations.forEach { dest ->
            val row = inflater.inflate(R.layout.item_rail_destination, itemsContainer, false)
            val icon = row.findViewById<ImageView>(R.id.ivRailIcon)
            val label = row.findViewById<TextView>(R.id.tvRailLabel)
            val dot = row.findViewById<View>(R.id.railDot)

            icon.setImageResource(dest.iconRes)
            label.text = dest.label
            label.visibility = if (isExpanded) View.VISIBLE else View.GONE
            dot.visibility = if (dest.showDot) View.VISIBLE else View.GONE
            row.contentDescription = dest.label

            row.setOnClickListener {
                setSelected(dest.id)
                onSelect?.invoke(dest.id)
            }
            rowViews[dest.id] = row
            itemsContainer.addView(row)
        }
        applySelectionVisuals()
    }

    fun setSelected(id: String) {
        selectedId = id
        applySelectionVisuals()
    }

    fun setDotVisible(id: String, visible: Boolean) {
        rowViews[id]?.findViewById<View>(R.id.railDot)?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun setExpandedChangedListener(listener: (Boolean) -> Unit) {
        onExpandedChanged = listener
    }

    fun setExpanded(expanded: Boolean, animate: Boolean = true) {
        if (isExpanded == expanded && (layoutParams?.width ?: 0) == (if (expanded) expandedWidthPx else collapsedWidthPx)) {
            return
        }
        isExpanded = expanded
        val targetW = if (expanded) expandedWidthPx else collapsedWidthPx
        val canAnimate = animate && !areAnimationsDisabled()

        tvBrandTitle.visibility = if (expanded) View.VISIBLE else View.GONE
        rowViews.values.forEachIndexed { idx, row ->
            val lbl = row.findViewById<TextView>(R.id.tvRailLabel)
            if (expanded) {
                lbl.visibility = View.VISIBLE
                if (canAnimate) {
                    lbl.alpha = 0f
                    lbl.animate().alpha(1f).setStartDelay((idx * 25L).coerceAtMost(120L)).setDuration(140L).start()
                } else {
                    lbl.alpha = 1f
                }
            } else {
                lbl.animate().cancel()
                lbl.visibility = View.GONE
            }
        }

        val targetRot = if (expanded) 180f else 0f
        if (canAnimate) {
            ivChevron.animate().rotation(targetRot).setDuration(200L).start()
            val curW = (layoutParams?.width ?: collapsedWidthPx).coerceAtLeast(collapsedWidthPx)
            widthHolder.value = curW.toFloat()
            if (widthSpring.isRunning) widthSpring.cancel()
            widthSpring.animateToFinalPosition(targetW.toFloat())
        } else {
            ivChevron.animate().cancel()
            ivChevron.rotation = targetRot
            if (widthSpring.isRunning) widthSpring.cancel()
            layoutParams?.let {
                it.width = targetW
                layoutParams = it
            }
        }
        onExpandedChanged?.invoke(isExpanded)
    }

    fun toggleExpanded() = setExpanded(!isExpanded, animate = true)

    fun isRailExpanded(): Boolean = isExpanded

    private fun applySelectionVisuals() {
        val primaryText = ContextCompat.getColor(context, R.color.text_primary)
        val secondaryText = ContextCompat.getColor(context, R.color.text_secondary)
        val activeBg = 0xFF1E1E20.toInt()
        val transparent = 0x00000000

        rowViews.forEach { (id, row) ->
            val active = (id == selectedId)
            row.findViewById<View>(R.id.railIndicator).visibility = if (active) View.VISIBLE else View.INVISIBLE
            row.setBackgroundColor(if (active) activeBg else transparent)
            row.findViewById<ImageView>(R.id.ivRailIcon).imageTintList =
                ColorStateList.valueOf(if (active) primaryText else secondaryText)
            row.findViewById<TextView>(R.id.tvRailLabel).setTextColor(
                if (active) primaryText else secondaryText
            )
        }
    }

    private fun areAnimationsDisabled(): Boolean {
        return try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }

    override fun onDetachedFromWindow() {
        if (widthSpring.isRunning) widthSpring.cancel()
        ivChevron.animate().cancel()
        super.onDetachedFromWindow()
    }
}
