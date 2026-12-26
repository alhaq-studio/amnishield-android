package com.alhaq.amnishield.views

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.alhaq.amnishield.R
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class HorizontalNumberPicker @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    var minValue: Int = 0
    var maxValue: Int = 100

    private val viewScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var repeatJob: Job? = null

    private lateinit var inputField: EditText
    private lateinit var plusButton: MaterialButton
    private lateinit var minusButton: MaterialButton
    private lateinit var unitLabel: TextView

    init {
        orientation = HORIZONTAL
        inflateControls()
    }

    private fun inflateControls() {
        val root = LayoutInflater.from(context).inflate(R.layout.horizontal_number_picker, this, true)
        inputField = root.findViewById(R.id.valueTxt)
        unitLabel = root.findViewById(R.id.unit)
        plusButton = root.findViewById(R.id.incrementButton)
        minusButton = root.findViewById(R.id.decrementButton)

        bindStepButton(plusButton, delta = 1)
        bindStepButton(minusButton, delta = -1)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindStepButton(button: MaterialButton, delta: Int) {
        button.isClickable = true
        button.isFocusable = true
        button.isFocusableInTouchMode = true
        button.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stepValue(delta, view)
                    beginContinuousStep(delta, view)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    stopContinuousStep()
                    true
                }
                else -> false
            }
        }
    }

    private fun stepValue(delta: Int, triggerView: View) {
        val current = getValue()
        val updated = (current + delta).coerceIn(minValue, maxValue)
        if (updated != current) {
            setValue(updated)
        }
        triggerView.performClick()
    }

    private fun beginContinuousStep(delta: Int, triggerView: View) {
        stopContinuousStep()
        repeatJob = viewScope.launch {
            while (isActive) {
                delay(REPEAT_INTERVAL_MS)
                stepValue(delta, triggerView)
            }
        }
    }

    private fun stopContinuousStep() {
        repeatJob?.cancel()
        repeatJob = null
    }

    override fun onDetachedFromWindow() {
        stopContinuousStep()
        viewScope.cancel()
        super.onDetachedFromWindow()
    }

    fun setValue(value: Int) {
        val bounded = value.coerceIn(minValue, maxValue)
        inputField.setText(bounded.toString())
    }

    fun getValue(): Int {
        val parsed = inputField.text?.toString()?.trim()?.toIntOrNull() ?: minValue
        return parsed.coerceIn(minValue, maxValue)
    }

    fun setUnit(unit: String) {
        unitLabel.text = unit
    }

    private companion object {
        private const val REPEAT_INTERVAL_MS = 100L
    }
}
