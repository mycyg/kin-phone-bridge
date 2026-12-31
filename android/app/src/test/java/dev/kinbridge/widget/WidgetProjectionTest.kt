package dev.kinbridge.widget

import dev.kinbridge.widget.StudioTaskState.COMPLETED
import dev.kinbridge.widget.StudioTaskState.FAILED
import dev.kinbridge.widget.StudioTaskState.RUNNING
import dev.kinbridge.widget.StudioTaskState.STOPPED
import dev.kinbridge.widget.StudioTaskState.WAITING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NOW = 1_800_000_000_000L
private const val HOUR = 60L * 60 * 1000
private const val DEFAULT_WINDOW = 6 * HOUR

class WidgetProjectionTest {

    // ----- Studio: which task is featured -----

    @Test
    fun `waiting beats running and completed even when it is the oldest`() {
        val primary = project(
            task("done", COMPLETED, ageMs = 0),
            task("run", RUNNING, ageMs = 1),
            task("wait", WAITING, ageMs = 48 * HOUR),
        ).primary

        assertEquals("wait", primary?.taskId)
        assertEquals(StudioWidgetStatus.WAITING, primary?.status)
    }

    @Test
    fun `running beats a newer completed task`() {
        val primary = project(
            task("done", COMPLETED, ageMs = 0),
            task("run", RUNNING, ageMs = 48 * HOUR),
        ).primary

        assertEquals("run", primary?.taskId)
        assertEquals(StudioWidgetStatus.RUNNING, primary?.status)
    }

    @Test
    fun `completed is featured when nothing is waiting or running`() {
        val primary = project(
            task("failed", FAILED, ageMs = 0),
            task("done", COMPLETED, ageMs = HOUR),
            task("stopped", STOPPED, ageMs = 0),
        ).primary

        assertEquals("done", primary?.taskId)
        assertEquals(StudioWidgetStatus.COMPLETED, primary?.status)
    }

    @Test
    fun `newest task wins within each tier regardless of list order`() {
        for (state in listOf(WAITING, RUNNING, COMPLETED)) {
            val old = task("old", state, ageMs = 3 * HOUR)
            val new = task("new", state, ageMs = HOUR)
            val middle = task("middle", state, ageMs = 2 * HOUR)

            assertEquals("$state", "new", project(old, new, middle).primary?.taskId)
            assertEquals("$state", "new", project(new, middle, old).primary?.taskId)
        }
    }

    @Test
    fun `tasks updated at the same instant keep input order`() {
        assertEquals("a", project(task("a", RUNNING), task("b", RUNNING)).primary?.taskId)
        assertEquals("b", project(task("b", RUNNING), task("a", RUNNING)).primary?.taskId)
    }

    @Test
    fun `needsUser puts a task in the waiting tier whatever its state`() {
        for (state in StudioTaskState.values()) {
            val primary = project(
                task("run", RUNNING, ageMs = 0),
                task("flagged", state, ageMs = HOUR, needsUser = true),
            ).primary

            assertEquals("$state", "flagged", primary?.taskId)
            assertEquals("$state", StudioWidgetStatus.WAITING, primary?.status)
        }
    }

    @Test
    fun `waiting state counts as attention without the needsUser flag`() {
        val primary = project(
            task("run", RUNNING, ageMs = 0),
            task("wait", WAITING, ageMs = HOUR, needsUser = false),
        ).primary

        assertEquals("wait", primary?.taskId)
        assertEquals(StudioWidgetStatus.WAITING, primary?.status)
    }

    @Test
    fun `completed window includes both ends and nothing outside`() {
        fun isFeatured(ageMs: Long) = project(task("done", COMPLETED, ageMs = ageMs)).primary != null

        assertTrue(isFeatured(0))
        assertTrue(isFeatured(DEFAULT_WINDOW))
        assertFalse(isFeatured(DEFAULT_WINDOW + 1))
        assertFalse("completed in the future", isFeatured(-1))
    }

    @Test
    fun `completed window is configurable`() {
        val tasks = listOf(task("done", COMPLETED, ageMs = 2 * HOUR))

        assertNull(projectStudioWidget(StudioWidgetInput(tasks, NOW, completedWindowMs = HOUR)).primary)
        assertNotNull(projectStudioWidget(StudioWidgetInput(tasks, NOW, completedWindowMs = 2 * HOUR)).primary)
        assertNull(projectStudioWidget(StudioWidgetInput(tasks, NOW, completedWindowMs = -1)).primary)
    }

    @Test
    fun `an extreme timestamp does not wrap into the completed window`() {
        val ancient = task("ancient", COMPLETED).copy(updatedAtMs = Long.MIN_VALUE)

        val summary = project(ancient)

        assertNull(summary.primary)
        assertEquals(0, summary.recentlyCompletedCount)
    }

    @Test
    fun `quiet when there is nothing to feature`() {
        val nothing = StudioWidgetSummary(
            primary = null,
            waitingCount = 0,
            runningCount = 0,
            activeTaskCount = 0,
            activeSpecialistCount = 0,
            recentlyCompletedCount = 0,
        )

        assertEquals(nothing, project())
        assertEquals(
            nothing,
            project(
                task("expired", COMPLETED, ageMs = DEFAULT_WINDOW + 1),
                task("failed", FAILED),
                task("stopped", STOPPED),
            ),
        )
    }

    // ----- Studio: featured text -----

    @Test
    fun `waiting shows the pending ask and falls back to the status line`() {
        val waiting = task("t", WAITING)

        assertEquals("ask-t", project(waiting).primary?.detail)
        assertEquals("status-t", project(waiting.copy(pendingAskText = null)).primary?.detail)
        assertEquals("status-t", project(waiting.copy(pendingAskText = "  ")).primary?.detail)
    }

    @Test
    fun `a leftover pending ask is not shown once the task stops waiting`() {
        assertEquals("status-t", project(task("t", RUNNING)).primary?.detail)
        assertEquals("status-t", project(task("t", COMPLETED)).primary?.detail)
    }

    @Test
    fun `public primary carries its fields and blank text becomes null`() {
        assertEquals(
            StudioWidgetPrimary(
                status = StudioWidgetStatus.RUNNING,
                isConfidential = false,
                taskId = "t",
                actorLetter = "letter-t",
                headline = "title-t",
                detail = "status-t",
            ),
            project(task("t", RUNNING)).primary,
        )
        assertEquals(
            StudioWidgetPrimary(
                status = StudioWidgetStatus.RUNNING,
                isConfidential = false,
                taskId = "t",
                actorLetter = null,
                headline = null,
                detail = null,
            ),
            project(task("t", RUNNING).copy(title = " ", statusLine = "", actorLetter = "\t")).primary,
        )
    }

    // ----- Studio: privacy -----

    @Test
    fun `confidential primary exposes only its status in every tier`() {
        val tiers = mapOf(
            WAITING to StudioWidgetStatus.WAITING,
            RUNNING to StudioWidgetStatus.RUNNING,
            COMPLETED to StudioWidgetStatus.COMPLETED,
        )
        for ((state, status) in tiers) {
            assertEquals(
                StudioWidgetPrimary(
                    status = status,
                    isConfidential = true,
                    taskId = null,
                    actorLetter = null,
                    headline = null,
                    detail = null,
                ),
                project(task("secret", state, confidential = true)).primary,
            )
        }
    }

    @Test
    fun `no confidential text appears anywhere in the summary`() {
        for (state in StudioTaskState.values()) {
            for (needsUser in listOf(true, false)) {
                val secret = task("secret", state, needsUser = needsUser, confidential = true)
                val other = task("public", RUNNING, ageMs = HOUR)

                for (summary in listOf(project(secret), project(secret, other), project(other, secret))) {
                    assertFalse("$state needsUser=$needsUser: $summary", "secret" in summary.toString())
                }
            }
        }
    }

    @Test
    fun `a confidential task is featured by priority and not swapped for a public one`() {
        val primary = project(
            task("public", RUNNING, ageMs = HOUR),
            task("secret", RUNNING, ageMs = 0, confidential = true),
        ).primary

        assertEquals(true, primary?.isConfidential)
    }

    @Test
    fun `a confidential task elsewhere does not redact a public primary`() {
        val primary = project(
            task("secret", RUNNING, confidential = true),
            task("public", WAITING),
        ).primary

        assertEquals(false, primary?.isConfidential)
        assertEquals("title-public", primary?.headline)
    }

    // ----- Studio: counts -----

    @Test
    fun `counts cover a mixed list including confidential tasks`() {
        val summary = project(
            task("w1", WAITING, specialists = 1),
            task("w2", WAITING, specialists = 2, confidential = true),
            task("r1", RUNNING, specialists = 4),
            task("r2", RUNNING, specialists = 8, confidential = true),
            task("r3", RUNNING, specialists = 16, needsUser = true),
            task("c1", COMPLETED, specialists = 32, ageMs = HOUR),
            task("c2", COMPLETED, specialists = 32, ageMs = HOUR, confidential = true),
            task("c3", COMPLETED, specialists = 32, ageMs = DEFAULT_WINDOW + 1),
            task("f", FAILED, specialists = 32),
            task("s", STOPPED, specialists = 32),
        )

        assertEquals("a running task that needs the user is waiting, not running", 3, summary.waitingCount)
        assertEquals(2, summary.runningCount)
        assertEquals(5, summary.activeTaskCount)
        assertEquals("only active tasks contribute", 31, summary.activeSpecialistCount)
        assertEquals(2, summary.recentlyCompletedCount)
    }

    @Test
    fun `waitingCount follows needsUser and activeTaskCount follows state`() {
        val unflagged = project(task("wait", WAITING, needsUser = false))
        assertEquals(0, unflagged.waitingCount)
        assertEquals(0, unflagged.runningCount)
        assertEquals(1, unflagged.activeTaskCount)

        val failedButFlagged = project(task("failed", FAILED, needsUser = true))
        assertEquals(1, failedButFlagged.waitingCount)
        assertEquals(0, failedButFlagged.activeTaskCount)
    }

    @Test
    fun `specialist count ignores negatives and saturates`() {
        assertEquals(
            3,
            project(task("a", RUNNING, specialists = -5), task("b", RUNNING, specialists = 3)).activeSpecialistCount,
        )
        assertEquals(
            Int.MAX_VALUE,
            project(
                task("a", RUNNING, specialists = Int.MAX_VALUE),
                task("b", WAITING, specialists = Int.MAX_VALUE),
            ).activeSpecialistCount,
        )
    }

    // ----- Fresh highlight -----

    @Test
    fun `no highlight when nothing is fresh`() {
        assertNull(projectFreshHighlight(shelf(letters = 0, creations = 0)))
        assertNull(projectFreshHighlight(shelf(letters = -1, creations = -4)))
    }

    @Test
    fun `letters win over creations and carry both counts`() {
        assertEquals(
            FreshHighlight(FreshKind.LETTER, totalFreshCount = 6, secondaryCount = 5, previewTitle = "A letter"),
            projectFreshHighlight(shelf(letters = 1, creations = 5)),
        )
    }

    @Test
    fun `creations are highlighted when there are no unread letters`() {
        assertEquals(
            FreshHighlight(FreshKind.CREATION, totalFreshCount = 5, secondaryCount = 0, previewTitle = "A creation"),
            projectFreshHighlight(shelf(letters = 0, creations = 5)),
        )
    }

    @Test
    fun `negative counts are treated as zero and huge ones saturate`() {
        assertEquals(
            FreshHighlight(FreshKind.LETTER, totalFreshCount = 2, secondaryCount = 0, previewTitle = "A letter"),
            projectFreshHighlight(shelf(letters = 2, creations = -3)),
        )
        assertEquals(
            FreshHighlight(FreshKind.CREATION, totalFreshCount = 2, secondaryCount = 0, previewTitle = "A creation"),
            projectFreshHighlight(shelf(letters = -3, creations = 2)),
        )
        assertEquals(
            Int.MAX_VALUE,
            projectFreshHighlight(shelf(letters = Int.MAX_VALUE, creations = 1))?.totalFreshCount,
        )
    }

    @Test
    fun `confidential title is stripped without borrowing the other kind`() {
        val letter = projectFreshHighlight(shelf(letters = 1, creations = 1).copy(confidentialLetter = true))
        assertEquals(FreshHighlight(FreshKind.LETTER, 2, 1, previewTitle = null), letter)

        val creation = projectFreshHighlight(shelf(letters = 0, creations = 1).copy(confidentialCreation = true))
        assertEquals(FreshHighlight(FreshKind.CREATION, 1, 0, previewTitle = null), creation)
    }

    @Test
    fun `the other kind's confidential flag does not strip the title`() {
        val letter = projectFreshHighlight(shelf(letters = 1, creations = 1).copy(confidentialCreation = true))
        assertEquals("A letter", letter?.previewTitle)

        val creation = projectFreshHighlight(shelf(letters = 0, creations = 1).copy(confidentialLetter = true))
        assertEquals("A creation", creation?.previewTitle)
    }

    @Test
    fun `blank or missing title becomes null`() {
        for (title in listOf(null, "", " \n")) {
            assertNull(projectFreshHighlight(shelf(letters = 1).copy(latestLetterTitle = title))?.previewTitle)
            assertNull(projectFreshHighlight(shelf(creations = 1).copy(latestCreationTitle = title))?.previewTitle)
        }
    }

    // ----- Studio layout -----

    @Test
    fun `studio layout at the reference sizes`() {
        assertEquals("small", StudioLayoutBudget(2, 1, false), studioLayout(84f))
        assertEquals("standard", StudioLayoutBudget(2, 1, true), studioLayout(120f))
        assertEquals("large", StudioLayoutBudget(3, 2, true), studioLayout(190f))

        assertEquals("small, large font", StudioLayoutBudget(2, 0, false), studioLayout(84f, 1.3f))
        assertEquals("standard, large font", StudioLayoutBudget(2, 1, true), studioLayout(120f, 1.3f))
        assertEquals("large, large font", StudioLayoutBudget(3, 2, true), studioLayout(190f, 1.3f))
    }

    @Test
    fun `studio tiers switch at 96 and 150 dp`() {
        assertEquals(StudioLayoutBudget(2, 1, false), studioLayout(96f))
        assertEquals(StudioLayoutBudget(2, 1, true), studioLayout(96.5f))
        assertEquals(StudioLayoutBudget(2, 1, true), studioLayout(149.5f))
        assertEquals(StudioLayoutBudget(3, 2, true), studioLayout(150f))
    }

    @Test
    fun `studio layout reserves nothing for absent content`() {
        assertEquals(StudioLayoutBudget(3, 0, true), studioLayout(190f, hasDetail = false))
        assertEquals(StudioLayoutBudget(3, 2, false), studioLayout(190f, hasFooter = false))
        // At this size the footer only fits because there is no detail line.
        assertEquals(StudioLayoutBudget(2, 1, false), studioLayout(100f, 1.3f))
        assertEquals(StudioLayoutBudget(2, 0, true), studioLayout(100f, 1.3f, hasDetail = false))
    }

    @Test
    fun `studio layout stays in range and inside the height for every input`() {
        forEachLayoutCase { height, scale ->
            for (hasDetail in listOf(true, false)) for (hasFooter in listOf(true, false)) {
                val budget = studioLayout(height, scale, hasDetail, hasFooter)
                val case = "height=$height scale=$scale detail=$hasDetail footer=$hasFooter -> $budget"

                assertTrue(case, budget.headlineMaxLines in 1..3)
                assertTrue(case, budget.detailMaxLines in 0..2)
                assertTrue(case, hasDetail || budget.detailMaxLines == 0)
                assertTrue(case, hasFooter || !budget.showFooterCounts)
                if (budget != StudioLayoutBudget(1, 0, false)) {
                    assertTrue(case, studioHeight(budget, scale) <= height + ROUNDING_DP)
                }
            }
        }
    }

    @Test
    fun `growing the studio widget never removes content`() {
        for (scale in SCALES) for (hasDetail in listOf(true, false)) for (hasFooter in listOf(true, false)) {
            HEIGHTS.map { it to studioLayout(it, scale, hasDetail, hasFooter) }.zipWithNext { (_, a), (height, b) ->
                val case = "scale=$scale detail=$hasDetail footer=$hasFooter height=$height: $a -> $b"
                assertTrue(case, b.headlineMaxLines >= a.headlineMaxLines)
                assertTrue(case, b.detailMaxLines >= a.detailMaxLines)
                assertTrue(case, b.showFooterCounts || !a.showFooterCounts)
            }
        }
    }

    // ----- Window layout -----

    @Test
    fun `window layout at the reference sizes`() {
        val both = true
        assertEquals("small", window(36f, false, 1, false, fresh = true), windowLayout(84f))
        assertEquals("standard", window(36f, true, 2, false, fresh = true), windowLayout(120f))
        assertEquals("large", window(42f, true, 2, both, fresh = true), windowLayout(190f))

        assertEquals("small, large font", window(36f, false, 1, false, fresh = false), windowLayout(84f, 1.3f))
        assertEquals("standard, large font", window(36f, true, 1, false, fresh = true), windowLayout(120f, 1.3f))
        assertEquals("large, large font", window(42f, true, 2, both, fresh = true), windowLayout(190f, 1.3f))
    }

    @Test
    fun `reminder takes the secondary row when nothing is fresh`() {
        for (height in listOf(84f, 120f, 190f)) {
            val budget = windowLayout(height, hasFresh = false)
            assertTrue("$height", budget.showNextReminder)
            assertFalse("$height", budget.showFreshHighlight)
        }
    }

    @Test
    fun `place fills a small window when there is no secondary row`() {
        assertEquals(
            window(36f, true, 1, false, fresh = false),
            windowLayout(84f, hasReminder = false, hasFresh = false),
        )
    }

    @Test
    fun `both secondary rows appear only when everything else is at full size`() {
        var sawOneRow = false
        var sawBothRows = false
        forEachLayoutCase { height, scale ->
            val budget = windowLayout(height, scale)
            if (budget.showNextReminder) {
                assertEquals("$height $scale", window(42f, true, 2, true, fresh = true), budget)
                sawBothRows = true
            } else if (budget.showFreshHighlight) {
                sawOneRow = true
            }
        }
        assertTrue(sawOneRow && sawBothRows)
    }

    @Test
    fun `window layout stays in range and inside the height for every input`() {
        val minimum = window(36f, false, 1, false, fresh = false)
        forEachLayoutCase { height, scale ->
            forEachWindowContent { hasPlace, hasReminder, hasFresh ->
                val budget = windowLayout(height, scale, hasPlace, hasReminder, hasFresh)
                val case = "height=$height scale=$scale place=$hasPlace reminder=$hasReminder fresh=$hasFresh -> $budget"

                assertTrue(case, budget.buttonHeightDp == 36f || budget.buttonHeightDp == 42f)
                assertTrue(case, budget.spokenMaxLines in 1..2)
                assertTrue(case, hasPlace || !budget.showPlace)
                assertTrue(case, hasReminder || !budget.showNextReminder)
                assertTrue(case, hasFresh || !budget.showFreshHighlight)
                if (budget != minimum) assertTrue(case, windowHeight(budget, scale) <= height + ROUNDING_DP)
            }
        }
    }

    @Test
    fun `growing the window widget never removes content`() {
        for (scale in SCALES) forEachWindowContent { hasPlace, hasReminder, hasFresh ->
            HEIGHTS.map { it to windowLayout(it, scale, hasPlace, hasReminder, hasFresh) }
                .zipWithNext { (_, a), (height, b) ->
                    val case = "scale=$scale place=$hasPlace reminder=$hasReminder fresh=$hasFresh height=$height: $a -> $b"
                    assertTrue(case, b.buttonHeightDp >= a.buttonHeightDp)
                    assertTrue(case, b.spokenMaxLines >= a.spokenMaxLines)
                    assertTrue(case, b.showPlace || !a.showPlace)
                    assertTrue(case, b.showNextReminder || !a.showNextReminder)
                    assertTrue(case, b.showFreshHighlight || !a.showFreshHighlight)
                }
        }
    }

    // ----- Degenerate measurements -----

    @Test
    fun `unusable heights give the minimum layout`() {
        for (height in listOf(0f, -50f, Float.NaN, Float.NEGATIVE_INFINITY)) {
            assertEquals("$height", StudioLayoutBudget(1, 0, false), studioLayout(height))
            assertEquals("$height", window(36f, false, 1, false, fresh = false), windowLayout(height))
        }
    }

    @Test
    fun `unusable font scales are treated as 1`() {
        for (scale in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            for (height in listOf(84f, 120f, 190f)) {
                assertEquals("$scale", studioLayout(height), studioLayout(height, scale))
                assertEquals("$scale", windowLayout(height), windowLayout(height, scale))
            }
        }
    }
}

// ----- Fixtures -----

/** Every text field embeds [id], so a leak of any of them is visible in the projected state. */
private fun task(
    id: String,
    state: StudioTaskState,
    ageMs: Long = 0,
    needsUser: Boolean = state == WAITING,
    confidential: Boolean = false,
    specialists: Int = 0,
) = StudioTaskInput(
    id = id,
    title = "title-$id",
    statusLine = "status-$id",
    state = state,
    needsUser = needsUser,
    confidential = confidential,
    actorLetter = "letter-$id",
    activeSpecialists = specialists,
    updatedAtMs = NOW - ageMs,
    pendingAskText = "ask-$id",
)

private fun project(vararg tasks: StudioTaskInput): StudioWidgetSummary =
    projectStudioWidget(StudioWidgetInput(tasks.toList(), NOW))

private fun shelf(letters: Int = 0, creations: Int = 0) = FreshShelfInput(
    unreadLetters = letters,
    freshCreations = creations,
    latestLetterTitle = "A letter",
    latestCreationTitle = "A creation",
)

private fun studioLayout(
    height: Float,
    scale: Float = 1f,
    hasDetail: Boolean = true,
    hasFooter: Boolean = true,
) = planStudioLayout(height, scale, hasDetail, hasFooter)

private fun windowLayout(
    height: Float,
    scale: Float = 1f,
    hasPlace: Boolean = true,
    hasReminder: Boolean = true,
    hasFresh: Boolean = true,
) = planWindowLayout(height, scale, hasPlace, hasReminder, hasFresh)

private fun window(button: Float, place: Boolean, spoken: Int, reminder: Boolean, fresh: Boolean) =
    WindowLayoutBudget(button, place, spoken, reminder, fresh)

private val HEIGHTS = (0..600).map { it * 0.5f }
private val SCALES = listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f, 2f)

/** The planner and these checks add the same floats in a different order. */
private const val ROUNDING_DP = 0.001f

private fun forEachLayoutCase(check: (height: Float, scale: Float) -> Unit) {
    for (scale in SCALES) for (height in HEIGHTS) check(height, scale)
}

private fun forEachWindowContent(check: (place: Boolean, reminder: Boolean, fresh: Boolean) -> Unit) {
    val flags = listOf(true, false)
    for (place in flags) for (reminder in flags) for (fresh in flags) check(place, reminder, fresh)
}

/** Height of the Studio widget when every granted line is used. */
private fun studioHeight(budget: StudioLayoutBudget, scale: Float): Float = with(WidgetLayoutMetrics) {
    var height = STUDIO_STATUS_ROW_DP * scale
    height += ROW_GAP_DP + budget.headlineMaxLines * STUDIO_HEADLINE_LINE_DP * scale
    if (budget.detailMaxLines > 0) height += ROW_GAP_DP + budget.detailMaxLines * STUDIO_DETAIL_LINE_DP * scale
    if (budget.showFooterCounts) height += ROW_GAP_DP + STUDIO_FOOTER_ROW_DP * scale
    height
}

/** Height of the Window widget when every granted line is used. */
private fun windowHeight(budget: WindowLayoutBudget, scale: Float): Float = with(WidgetLayoutMetrics) {
    var height = budget.spokenMaxLines * WINDOW_SPOKEN_LINE_DP * scale
    if (budget.showPlace) height += ROW_GAP_DP + WINDOW_PLACE_ROW_DP * scale
    if (budget.showFreshHighlight) height += ROW_GAP_DP + WINDOW_SECONDARY_ROW_DP * scale
    if (budget.showNextReminder) height += ROW_GAP_DP + WINDOW_SECONDARY_ROW_DP * scale
    height + WINDOW_BUTTON_GAP_DP + budget.buttonHeightDp
}
