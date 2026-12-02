package com.alhaq.amnishield.permissions

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import com.alhaq.amnishield.R
import com.alhaq.amnishield.databinding.PermissionItemViewBinding
import com.google.android.material.color.MaterialColors

class PermissionItemView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ConstraintLayout(context, attrs, defStyleAttr) {

    private val binding: PermissionItemViewBinding

    var isGranted: Boolean = false
        set(value) {
            field = value
            updateStatus()
        }

    init {
        val inflater = LayoutInflater.from(context)
        binding = PermissionItemViewBinding.inflate(inflater, this)

        val typedArray = context.obtainStyledAttributes(attrs, R.styleable.PermissionItemView)
        val title = typedArray.getString(R.styleable.PermissionItemView_permissionTitle)
        binding.permissionTitle.text = title
        typedArray.recycle()

        updateStatus()
    }

    private fun updateStatus() {
        if (isGranted) {
            binding.permissionStatus.text = context.getString(R.string.granted)
            val primaryColor = MaterialColors.getColor(
                this,
                androidx.appcompat.R.attr.colorPrimary,
                ContextCompat.getColor(context, R.color.md_theme_primary)
            )
            binding.permissionStatus.setTextColor(primaryColor)
        } else {
            binding.permissionStatus.text = context.getString(R.string.denied)
            val errorColor = MaterialColors.getColor(
                this,
                androidx.appcompat.R.attr.colorError,
                ContextCompat.getColor(context, R.color.md_theme_error)
            )
            binding.permissionStatus.setTextColor(errorColor)
        }
    }
}