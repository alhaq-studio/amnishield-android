package com.alhaq.amnishield.ui.dialogs

import android.annotation.SuppressLint
import android.content.Intent
import android.view.MotionEvent
import android.widget.ScrollView
import androidx.fragment.app.DialogFragment
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import nl.joery.timerangepicker.TimeRangePicker

/**
 * Shared base for AmniShield configuration dialogs that emit in-app refresh broadcasts
 * and host radial time-range controls inside scrollable sheets.
 */
open class BaseDialog(
    val savedPreferencesLoader: SavedPreferencesLoader? = null,
) : DialogFragment() {

    fun sendRefreshRequest(action: String) {
        val host = context ?: return
        val scopedIntent = Intent(action).setPackage(host.packageName)
        host.sendBroadcast(scopedIntent)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun fixPickerInterceptBug(scrollview: ScrollView, picker: TimeRangePicker) {
        picker.setOnTouchListener { target, motionEvent ->
            val releaseParent = when (motionEvent.actionMasked) {
                MotionEvent.ACTION_DOWN -> true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> false
                else -> null
            }
            if (releaseParent != null) {
                scrollview.requestDisallowInterceptTouchEvent(releaseParent)
            }
            target.onTouchEvent(motionEvent)
        }
    }
}
