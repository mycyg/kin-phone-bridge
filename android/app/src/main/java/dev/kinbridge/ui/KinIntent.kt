package dev.kinbridge.ui

import android.content.Context
import android.content.Intent

const val EXTRA_OPEN_TAB = "dev.kinbridge.open_tab"
const val EXTRA_STUDIO_TASK_ID = "dev.kinbridge.studio_task_id"

fun openKinIntent(context: Context, target: String, taskId: String? = null) =
    Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(EXTRA_OPEN_TAB, target)
        if (!taskId.isNullOrBlank()) putExtra(EXTRA_STUDIO_TASK_ID, taskId)
    }
