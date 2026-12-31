package dev.kinbridge.widget

// Pure state projection and layout budgeting for the home-screen widgets.
// Kotlin stdlib only: no Android, Compose or Glance types belong in this file.

// ---------------------------------------------------------------------------------------------
// Studio Activity widget
// ---------------------------------------------------------------------------------------------

enum class StudioTaskState { WAITING, RUNNING, COMPLETED, FAILED, STOPPED }

/** One studio task as the app knows it. Carries raw text, so it must never reach the widget UI directly. */
data class StudioTaskInput(
    val id: String,
    val title: String,
    val statusLine: String?,
    val state: StudioTaskState,
    val needsUser: Boolean,
    val confidential: Boolean,
    val actorLetter: String?,
    val activeSpecialists: Int,
    val updatedAtMs: Long,
    val pendingAskText: String?,
)

data class StudioWidgetInput(
    val tasks: List<StudioTaskInput>,
    val nowMs: Long,
    val completedWindowMs: Long = 6L * 60 * 60 * 1000,
)

/** Why the primary task was picked. The quiet state has no status; it is [StudioWidgetSummary.primary] == null. */
enum class StudioWidgetStatus { WAITING, RUNNING, COMPLETED }

/**
 * The one task the widget features.
 *
 * When [isConfidential] is true every other field except [status] is null, and the UI shows a generic
 * localized placeholder. For other tasks, a null text field means the source text was missing or blank.
 */
data class StudioWidgetPrimary(
    val status: StudioWidgetStatus,
    val isConfidential: Boolean,
    val taskId: String?,
    val actorLetter: String?,
    val headline: String?,
    val detail: String?,
)

/**
 * @property primary the featured task, or null in the quiet state.
 * @property waitingCount tasks flagged [StudioTaskInput.needsUser], whatever their state.
 * @property runningCount running tasks that are not already in [waitingCount].
 * @property activeTaskCount non-terminal (waiting or running) tasks.
 * @property activeSpecialistCount specialists across the active tasks.
 * @property recentlyCompletedCount tasks completed within the input's window.
 */
data class StudioWidgetSummary(
    val primary: StudioWidgetPrimary?,
    val waitingCount: Int,
    val runningCount: Int,
    val activeTaskCount: Int,
    val activeSpecialistCount: Int,
    val recentlyCompletedCount: Int,
)

/**
 * Picks the task to feature (needs the user, then running, then recently completed; newest first within each,
 * input order on ties) and counts the rest. Confidential tasks compete and count like any other, but only
 * their status leaves this function.
 */
fun projectStudioWidget(input: StudioWidgetInput): StudioWidgetSummary {
    val tasks = input.tasks
    val active = tasks.filter { it.isActive }
    val recentlyCompleted = tasks.filter { it.isCompletedWithin(input.completedWindowMs, input.nowMs) }

    val primary =
        tasks.filter { it.needsUser || it.state == StudioTaskState.WAITING }
            .newestAs(StudioWidgetStatus.WAITING)
            ?: tasks.filter { it.state == StudioTaskState.RUNNING }.newestAs(StudioWidgetStatus.RUNNING)
            ?: recentlyCompleted.newestAs(StudioWidgetStatus.COMPLETED)

    return StudioWidgetSummary(
        primary = primary,
        waitingCount = tasks.count { it.needsUser },
        runningCount = tasks.count { it.state == StudioTaskState.RUNNING && !it.needsUser },
        activeTaskCount = active.size,
        activeSpecialistCount = active.sumOf { it.activeSpecialists.coerceAtLeast(0).toLong() }.toCount(),
        recentlyCompletedCount = recentlyCompleted.size,
    )
}

private val StudioTaskInput.isActive: Boolean
    get() = state == StudioTaskState.WAITING || state == StudioTaskState.RUNNING

/** A task stamped in the future (clock change, skewed sync) has a negative age and is not recent. */
private fun StudioTaskInput.isCompletedWithin(windowMs: Long, nowMs: Long): Boolean =
    state == StudioTaskState.COMPLETED && nowMs - updatedAtMs in 0..windowMs

private fun List<StudioTaskInput>.newestAs(status: StudioWidgetStatus): StudioWidgetPrimary? =
    maxByOrNull { it.updatedAtMs }?.toPrimary(status)

/** The privacy boundary: the only place task text, ids or actor letters are copied into widget state. */
private fun StudioTaskInput.toPrimary(status: StudioWidgetStatus): StudioWidgetPrimary =
    if (confidential) {
        StudioWidgetPrimary(
            status = status,
            isConfidential = true,
            taskId = null,
            actorLetter = null,
            headline = null,
            detail = null,
        )
    } else {
        // A pending ask is only current while the task waits on the user.
        val ask = if (status == StudioWidgetStatus.WAITING) pendingAskText.orNullIfBlank() else null
        StudioWidgetPrimary(
            status = status,
            isConfidential = false,
            taskId = id,
            actorLetter = actorLetter.orNullIfBlank(),
            headline = title.orNullIfBlank(),
            detail = ask ?: statusLine.orNullIfBlank(),
        )
    }

// ---------------------------------------------------------------------------------------------
// Window Presence widget: fresh item
// ---------------------------------------------------------------------------------------------

data class FreshShelfInput(
    val unreadLetters: Int,
    val freshCreations: Int,
    val latestLetterTitle: String?,
    val latestCreationTitle: String?,
    val confidentialLetter: Boolean = false,
    val confidentialCreation: Boolean = false,
)

enum class FreshKind { LETTER, CREATION }

/**
 * @property totalFreshCount letters plus creations.
 * @property secondaryCount fresh items of the kind that is not highlighted.
 * @property previewTitle title of the latest item of [kind], or null when it is confidential or blank.
 */
data class FreshHighlight(
    val kind: FreshKind,
    val totalFreshCount: Int,
    val secondaryCount: Int,
    val previewTitle: String?,
)

/** Highlights unread letters first, then fresh creations; null when there is neither. */
fun projectFreshHighlight(input: FreshShelfInput): FreshHighlight? {
    val letters = input.unreadLetters.coerceAtLeast(0)
    val creations = input.freshCreations.coerceAtLeast(0)
    return when {
        letters > 0 -> FreshHighlight(
            kind = FreshKind.LETTER,
            totalFreshCount = (letters.toLong() + creations).toCount(),
            secondaryCount = creations,
            previewTitle = input.latestLetterTitle.orNullIfBlank().takeUnless { input.confidentialLetter },
        )
        creations > 0 -> FreshHighlight(
            kind = FreshKind.CREATION,
            totalFreshCount = creations,
            secondaryCount = 0,
            previewTitle = input.latestCreationTitle.orNullIfBlank().takeUnless { input.confidentialCreation },
        )
        else -> null
    }
}

// ---------------------------------------------------------------------------------------------
// Responsive layout budgets
// ---------------------------------------------------------------------------------------------

/**
 * Row heights the planners assume, in dp at font scale 1. Text rows grow with the font scale; gaps and buttons
 * do not. The widget UI has to lay out rows no taller than these for a budget to fit.
 */
object WidgetLayoutMetrics {
    /** Space above each text row except the first. */
    const val ROW_GAP_DP = 2f

    /** Studio: the row naming the task's status and actor, always present above the headline. */
    const val STUDIO_STATUS_ROW_DP = 15f
    const val STUDIO_HEADLINE_LINE_DP = 20f
    const val STUDIO_DETAIL_LINE_DP = 16f
    const val STUDIO_FOOTER_ROW_DP = 15f

    const val WINDOW_PLACE_ROW_DP = 15f
    const val WINDOW_SPOKEN_LINE_DP = 20f

    /** Window: the fresh-highlight row or the next-reminder row. */
    const val WINDOW_SECONDARY_ROW_DP = 16f
    const val WINDOW_BUTTON_GAP_DP = 6f
    const val WINDOW_BUTTON_COMPACT_DP = 36f
    const val WINDOW_BUTTON_REGULAR_DP = 42f
}

/** Up to this inner height the Studio widget is compact and leaves the count footer out. */
private const val STUDIO_COMPACT_MAX_HEIGHT_DP = 96f

/** From this inner height the Studio widget may use a third headline line and a second detail line. */
private const val STUDIO_TALL_MIN_HEIGHT_DP = 150f

/**
 * @property headlineMaxLines 1..3
 * @property detailMaxLines 0..2; 0 hides the detail.
 */
data class StudioLayoutBudget(
    val headlineMaxLines: Int,
    val detailMaxLines: Int,
    val showFooterCounts: Boolean,
)

/**
 * Splits [innerHeightDp] (the height inside the widget's padding) between the Studio rows.
 *
 * Rows are granted in a fixed order: headline line 1, headline line 2, detail line 1, footer, then on tall
 * widgets headline line 3 and detail line 2. Headline line 1 is unconditional; if even that and the status row
 * do not fit, the caller should drop the status row.
 */
fun planStudioLayout(
    innerHeightDp: Float,
    fontScale: Float,
    hasDetail: Boolean,
    hasFooterCounts: Boolean,
): StudioLayoutBudget {
    val scale = usableFontScale(fontScale)
    val gap = WidgetLayoutMetrics.ROW_GAP_DP
    val headlineLine = WidgetLayoutMetrics.STUDIO_HEADLINE_LINE_DP * scale
    val detailLine = WidgetLayoutMetrics.STUDIO_DETAIL_LINE_DP * scale
    val footerRow = WidgetLayoutMetrics.STUDIO_FOOTER_ROW_DP * scale
    val fitsFooterTier = innerHeightDp > STUDIO_COMPACT_MAX_HEIGHT_DP
    val isTall = innerHeightDp >= STUDIO_TALL_MIN_HEIGHT_DP

    val budget = HeightBudget(
        availableDp = innerHeightDp,
        reservedDp = WidgetLayoutMetrics.STUDIO_STATUS_ROW_DP * scale + gap + headlineLine,
    )
    var headlineLines = 1
    var detailLines = 0
    if (budget.claim(headlineLine)) headlineLines++
    if (hasDetail && budget.claim(gap + detailLine)) detailLines++
    val showFooter = hasFooterCounts && fitsFooterTier && budget.claim(gap + footerRow)
    if (isTall && budget.claim(headlineLine)) headlineLines++
    if (isTall && hasDetail && budget.claim(detailLine)) detailLines++

    return StudioLayoutBudget(
        headlineMaxLines = headlineLines,
        detailMaxLines = detailLines,
        showFooterCounts = showFooter,
    )
}

/**
 * @property buttonHeightDp [WidgetLayoutMetrics.WINDOW_BUTTON_COMPACT_DP] or
 *   [WidgetLayoutMetrics.WINDOW_BUTTON_REGULAR_DP]
 * @property spokenMaxLines 1..2
 */
data class WindowLayoutBudget(
    val buttonHeightDp: Float,
    val showPlace: Boolean,
    val spokenMaxLines: Int,
    val showNextReminder: Boolean,
    val showFreshHighlight: Boolean,
)

/**
 * Splits [innerHeightDp] (the height inside the widget's padding) between the Window Presence rows.
 *
 * The compact button and one spoken line are unconditional. The rest is granted in a fixed order: one secondary
 * row (the fresh highlight, else the next reminder), place, spoken line 2, the regular button, and last the
 * reminder as a second secondary row. Both secondary rows therefore appear only once everything else is at
 * full size.
 */
fun planWindowLayout(
    innerHeightDp: Float,
    fontScale: Float,
    hasPlace: Boolean,
    hasNextReminder: Boolean,
    hasFreshHighlight: Boolean,
): WindowLayoutBudget {
    val scale = usableFontScale(fontScale)
    val gap = WidgetLayoutMetrics.ROW_GAP_DP
    val spokenLine = WidgetLayoutMetrics.WINDOW_SPOKEN_LINE_DP * scale
    val secondaryRow = gap + WidgetLayoutMetrics.WINDOW_SECONDARY_ROW_DP * scale
    val placeRow = gap + WidgetLayoutMetrics.WINDOW_PLACE_ROW_DP * scale
    val compactButton = WidgetLayoutMetrics.WINDOW_BUTTON_COMPACT_DP
    val regularButton = WidgetLayoutMetrics.WINDOW_BUTTON_REGULAR_DP

    val budget = HeightBudget(
        availableDp = innerHeightDp,
        reservedDp = spokenLine + WidgetLayoutMetrics.WINDOW_BUTTON_GAP_DP + compactButton,
    )
    val showFresh = hasFreshHighlight && budget.claim(secondaryRow)
    val reminderIsFirst = hasNextReminder && !hasFreshHighlight && budget.claim(secondaryRow)
    val showPlace = hasPlace && budget.claim(placeRow)
    val spokenLines = if (budget.claim(spokenLine)) 2 else 1
    val buttonHeight = if (budget.claim(regularButton - compactButton)) regularButton else compactButton
    val reminderIsSecond = hasNextReminder && hasFreshHighlight && budget.claim(secondaryRow)

    return WindowLayoutBudget(
        buttonHeightDp = buttonHeight,
        showPlace = showPlace,
        spokenMaxLines = spokenLines,
        showNextReminder = reminderIsFirst || reminderIsSecond,
        showFreshHighlight = showFresh,
    )
}

/**
 * Grants rows in priority order until one does not fit, then refuses all later ones. Stopping there, rather
 * than letting a smaller low-priority row slip in, keeps rows from vanishing as a widget is made taller.
 */
private class HeightBudget(private val availableDp: Float, reservedDp: Float) {
    private var usedDp = reservedDp
    private var isExhausted = false

    fun claim(rowDp: Float): Boolean {
        // Phrased as "not known to fit" so that a NaN height grants nothing.
        if (isExhausted || !(usedDp + rowDp <= availableDp)) {
            isExhausted = true
            return false
        }
        usedDp += rowDp
        return true
    }
}

/** Falls back to 1 for values no real font setting produces (zero, negative, NaN, infinite). */
private fun usableFontScale(fontScale: Float): Float =
    if (fontScale.isFinite() && fontScale > 0f) fontScale else 1f

private fun String?.orNullIfBlank(): String? = takeUnless { it.isNullOrBlank() }

/** Narrows a non-negative sum to Int, saturating instead of wrapping to a negative count. */
private fun Long.toCount(): Int = coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
