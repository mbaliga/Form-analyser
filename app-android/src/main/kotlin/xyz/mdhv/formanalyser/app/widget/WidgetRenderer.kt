package xyz.mdhv.formanalyser.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import xyz.mdhv.formanalyser.app.R
import xyz.mdhv.formanalyser.equipment.PoundageSource
import xyz.mdhv.formanalyser.model.BowType

/**
 * Turns [WidgetContent] into RemoteViews in the app's own words (string resources) and palette
 * (widget_colors, with a values-night pair). Text colours never depend on a state: every state is
 * carried by a shape and a word, so the widget means the same thing to a colour-blind athlete.
 */
internal object WidgetRenderer {
    /**
     * API 31+: one RemoteViews per size, keyed by the size each layout needs at the current font
     * scale, and the launcher picks the largest that fits without waking the app. Below 31: the
     * layouts for the portrait and landscape sizes the launcher last reported.
     */
    fun views(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        kind: WidgetKind,
        content: WidgetContent,
        now: ZonedDateTime,
    ): RemoteViews {
        val template = templateOf(kind, content)
        val fontScale = context.resources.configuration.fontScale
        fun at(size: WidgetSize) = build(context, appWidgetId, kind, content, size, now)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return RemoteViews(
                WidgetSizing.keys(template, fontScale).entries.associate { (size, key) ->
                    SizeF(key.first, key.second) to at(size)
                },
            )
        }
        val (portrait, landscape) = sizesFromOptions(context, manager, appWidgetId, template, fontScale)
        return if (portrait == landscape) at(portrait) else RemoteViews(at(landscape), at(portrait))
    }

    /** The template whose sizes apply: a widget showing a state draws the message layout. */
    fun templateOf(kind: WidgetKind, content: WidgetContent): WidgetTemplate =
        if (content.isState()) WidgetTemplate.MESSAGE else kind.template

    private fun sizesFromOptions(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        template: WidgetTemplate,
        fontScale: Float,
    ): Pair<WidgetSize, WidgetSize> {
        val options = manager.getAppWidgetOptions(id)
        var minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
        var maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).toFloat()
        var minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).toFloat()
        var maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
        if (minW <= 0f || maxW <= 0f || minH <= 0f || maxH <= 0f) {
            // Not reported yet: fall back to the provider's default size (minWidth is in pixels).
            val info = manager.getAppWidgetInfo(id)
            val density = context.resources.displayMetrics.density
            minW = (info?.minWidth ?: 0) / density
            minH = (info?.minHeight ?: 0) / density
            maxW = minW
            maxH = minH
        }
        return WidgetSizing.portraitAndLandscape(template, minW, maxW, minH, maxH, fontScale)
    }

    private fun WidgetContent.isState() =
        this is WidgetContent.FirstRun ||
            this is WidgetContent.NeedsApp ||
            this is WidgetContent.Error ||
            this is WidgetContent.Empty

    fun build(
        context: Context,
        appWidgetId: Int,
        kind: WidgetKind,
        content: WidgetContent,
        size: WidgetSize,
        now: ZonedDateTime,
    ): RemoteViews =
        when (content) {
            is WidgetContent.LastScorecard -> lastScorecard(context, appWidgetId, content.model, size)
            is WidgetContent.ThisWeek -> thisWeek(context, appWidgetId, content.model, size)
            is WidgetContent.NextPhysio -> nextPhysio(context, appWidgetId, content.model, size, now)
            is WidgetContent.Readiness -> readiness(context, appWidgetId, content.model, size)
            is WidgetContent.ActiveRig -> activeRig(context, appWidgetId, content.model, size)
            is WidgetContent.QuickStart -> quickStart(context, appWidgetId, content, size)
            else -> state(context, appWidgetId, kind, content, size)
        }

    // -----------------------------------------------------------------------------------------
    // States
    // -----------------------------------------------------------------------------------------

    private fun state(
        context: Context,
        id: Int,
        kind: WidgetKind,
        content: WidgetContent,
        size: WidgetSize,
    ): RemoteViews {
        val (title, body) =
            when (content) {
                WidgetContent.FirstRun -> R.string.widget_first_run_title to R.string.widget_first_run_body
                WidgetContent.NeedsApp -> R.string.widget_needs_app_title to R.string.widget_needs_app_body
                is WidgetContent.Empty ->
                    when (content.kind) {
                        WidgetKind.LAST_SCORECARD ->
                            R.string.widget_empty_last_scorecard_title to R.string.widget_empty_last_scorecard_body
                        WidgetKind.NEXT_PHYSIO ->
                            R.string.widget_empty_next_physio_title to R.string.widget_empty_next_physio_body
                        WidgetKind.ACTIVE_RIG ->
                            R.string.widget_empty_active_rig_title to R.string.widget_empty_active_rig_body
                        else -> R.string.widget_error_title to R.string.widget_error_body
                    }
                else -> R.string.widget_error_title to R.string.widget_error_body
            }
        // A widget in a state still goes somewhere useful: the app decides what comes next.
        val destination =
            if (content is WidgetContent.Empty) destinationOf(kind) else WidgetDestination.HOME
        val spoken =
            "${context.getString(nameOf(kind))}. ${context.getString(title)}. ${context.getString(body)}"
        // One row has room for the title alone; the whole message is still read aloud.
        if (size == WidgetSize.COMPACT) return compact(context, id, context.getString(title), null, destination, spoken)
        if (size == WidgetSize.STACK) {
            val rv = RemoteViews(context.packageName, R.layout.widget_stack)
            rv.show(R.id.widget_value, null)
            rv.show(R.id.widget_caption, null)
            rv.show(R.id.widget_title, context.getString(title))
            open(context, rv, id, destination, spoken)
            return rv
        }
        val rv = RemoteViews(context.packageName, R.layout.widget_message)
        rv.setTextViewText(R.id.widget_label, context.getString(shortNameOf(kind)))
        rv.setTextViewText(R.id.widget_title, context.getString(title))
        // As many lines as WidgetSizing.need(MESSAGE, size) counts for this size. In 2x1 a short
        // title keeps its sentence; a long one takes the sentence's place.
        val titleOnly = size == WidgetSize.SMALL && (content is WidgetContent.Empty || content is WidgetContent.Error)
        rv.show(R.id.widget_caption, if (titleOnly) null else context.getString(body))
        rv.setTextViewTextSize(
            R.id.widget_title,
            TypedValue.COMPLEX_UNIT_SP,
            if (size == WidgetSize.SMALL && !titleOnly) 14f else 15f,
        )
        rv.setInt(
            R.id.widget_title,
            "setMaxLines",
            when (size) {
                WidgetSize.LARGE -> 3
                WidgetSize.SMALL -> if (titleOnly) 3 else 1
                else -> 2
            },
        )
        rv.setInt(
            R.id.widget_caption,
            "setMaxLines",
            when (size) {
                WidgetSize.LARGE -> 4
                WidgetSize.SMALL -> 2
                else -> 3
            },
        )
        open(context, rv, id, destination, spoken)
        return rv
    }

    /** One line, the value and a short caption: a single tappable summary for a very short widget. */
    private fun compact(
        context: Context,
        id: Int,
        value: CharSequence,
        caption: String?,
        destination: WidgetDestination,
        spoken: String,
    ): RemoteViews = summary(context, R.layout.widget_compact, id, value, caption, destination, spoken)

    /** The value over its caption: a 1-row widget whose font is too large for the small layout. */
    private fun stack(
        context: Context,
        id: Int,
        value: CharSequence,
        caption: String,
        destination: WidgetDestination,
        spoken: String,
    ): RemoteViews = summary(context, R.layout.widget_stack, id, value, caption, destination, spoken)

    private fun summary(
        context: Context,
        layout: Int,
        id: Int,
        value: CharSequence,
        caption: String?,
        destination: WidgetDestination,
        spoken: String,
    ): RemoteViews {
        val rv = RemoteViews(context.packageName, layout)
        if (layout == R.layout.widget_stack) rv.show(R.id.widget_title, null)
        rv.show(R.id.widget_value, value)
        rv.show(R.id.widget_caption, caption)
        open(context, rv, id, destination, spoken)
        return rv
    }

    /**
     * A value and its smaller unit in one text, so a narrow column shrinks both together. No colour
     * span: it would be fixed at build time and wrong after a switch between day and night.
     */
    private fun withUnit(value: String, unit: String, size: WidgetSize): CharSequence {
        if (unit.isEmpty()) return value
        val text = SpannableString("$value $unit")
        val from = value.length + 1
        // The one-row values are smaller, so their unit is nearer to them in size.
        val factor = if (size == WidgetSize.COMPACT || size == WidgetSize.STACK) 0.7f else 0.55f
        text.setSpan(RelativeSizeSpan(factor), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(TypefaceSpan("sans-serif"), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }

    private fun sized(text: String, factor: Float): CharSequence =
        SpannableString(text).apply { setSpan(RelativeSizeSpan(factor), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }

    /**
     * A line that only some sizes or states of a layout show. Its visibility is always set: a launcher
     * reuses the views of the last size or state when the layout is the same.
     */
    private fun RemoteViews.show(view: Int, text: CharSequence?) {
        if (text.isNullOrBlank()) {
            setViewVisibility(view, View.GONE)
        } else {
            setViewVisibility(view, View.VISIBLE)
            setTextViewText(view, text)
        }
    }

    /** Lets the lines of a wide (4x2) layout wrap, and keeps the first one small enough for a 4x1. */
    private fun RemoteViews.wrapDetails(size: WidgetSize, first: Int, second: Int, third: Int) {
        val wide = size == WidgetSize.WIDE
        setInt(R.id.widget_caption, "setMaxLines", if (wide) 2 else 1)
        setInt(R.id.widget_detail1, "setMaxLines", if (wide) first else 1)
        setInt(R.id.widget_detail2, "setMaxLines", if (wide) second else 1)
        setInt(R.id.widget_detail3, "setMaxLines", if (wide) third else 1)
        setTextViewTextSize(R.id.widget_detail1, TypedValue.COMPLEX_UNIT_SP, if (wide) 14f else 13f)
    }

    // -----------------------------------------------------------------------------------------
    // Last scorecard: stat
    // -----------------------------------------------------------------------------------------

    private fun lastScorecard(context: Context, id: Int, m: LastScorecardModel, size: WidgetSize): RemoteViews {
        val res = context.resources
        val value: String
        val unit: String
        if (m.setPoints != null) {
            value = context.getString(R.string.widget_score_set_points, m.setPoints.first, m.setPoints.second)
            unit = context.getString(R.string.widget_score_sets)
        } else {
            value = m.total.toString()
            unit = m.maxScore?.let { context.getString(R.string.widget_score_out_of, it) }.orEmpty()
        }
        val arrows =
            if (m.arrowsShot < m.arrowsPlanned)
                res.getQuantityString(R.plurals.widget_arrows_of, m.arrowsPlanned, m.arrowsShot, m.arrowsPlanned)
            else res.getQuantityString(R.plurals.widget_arrows, m.arrowsShot, m.arrowsShot)
        val spoken = context.getString(R.string.widget_score_content, m.roundName, "$value $unit, $arrows")
        val total = withUnit(value, unit, size)
        if (size == WidgetSize.COMPACT) return compact(context, id, total, arrows, WidgetDestination.PROGRESS, spoken)
        if (size == WidgetSize.STACK) return stack(context, id, total, arrows, WidgetDestination.PROGRESS, spoken)
        val rv = RemoteViews(context.packageName, statLayout(size))
        rv.setTextViewText(R.id.widget_caption, arrows)
        if (size == WidgetSize.LARGE) {
            rv.setTextViewText(R.id.widget_label, context.getString(R.string.widget_last_scorecard_name))
            rv.setTextViewText(R.id.widget_value, value)
            rv.setTextViewText(R.id.widget_unit, unit)
        } else {
            rv.setTextViewText(R.id.widget_label, context.getString(R.string.widget_last_scorecard_short))
            rv.setTextViewText(R.id.widget_value, total)
        }
        // The arrows are printed beside it, and most rounds name their distance themselves.
        val shortName = LastScorecard.shortRoundName(m.roundName) ?: m.roundName
        val round =
            if (LastScorecard.namesDistance(shortName, m.distanceMeters)) shortName
            else sep(context, context.getString(R.string.widget_distance, m.distanceMeters), shortName)
        val detail =
            listOfNotNull(
                    context.getString(R.string.widget_score_x_count, m.xCount).takeIf { m.setPoints == null },
                    m.arrowAverage?.let { context.getString(R.string.widget_score_average, it) },
                    context.getString(R.string.widget_score_set_match).takeIf { m.setPoints != null },
                )
                .joinToString(" · ")
        when (size) {
            WidgetSize.COMPACT, WidgetSize.STACK -> Unit
            WidgetSize.SMALL, WidgetSize.TALL -> {
                val tall = size == WidgetSize.TALL
                rv.setInt(R.id.widget_caption, "setMaxLines", if (tall) 2 else 1)
                rv.show(R.id.widget_detail1, round.takeIf { tall })
                rv.show(R.id.widget_detail2, date(m.finishedOn).takeIf { tall })
            }
            WidgetSize.MEDIUM, WidgetSize.WIDE -> {
                rv.wrapDetails(size, 3, 2, 3)
                rv.setTextViewText(R.id.widget_detail1, round)
                rv.setTextViewText(R.id.widget_detail2, date(m.finishedOn))
                rv.setTextViewText(R.id.widget_detail3, detail)
            }
            WidgetSize.LARGE -> {
                rv.setTextViewText(R.id.widget_detail1, sep(context, date(m.finishedOn), round))
                rows(
                    context,
                    rv,
                    listOfNotNull(
                        if (m.setPoints == null) R.string.widget_score_x_label to m.xCount.toString()
                        else R.string.widget_score_kind_label to context.getString(R.string.widget_score_set_match),
                        m.arrowAverage?.let {
                            R.string.widget_score_average_label to context.getString(R.string.widget_score_average_value, it)
                        },
                        m.roundBest?.let { R.string.widget_score_round_best to it.toString() },
                        m.rigName?.let { R.string.widget_score_rig to it },
                    ),
                    4,
                )
                rv.setTextViewText(R.id.widget_footer, context.getString(R.string.widget_provenance_native))
            }
        }
        open(context, rv, id, WidgetDestination.PROGRESS, spoken)
        return rv
    }

    // -----------------------------------------------------------------------------------------
    // This week: progress
    // -----------------------------------------------------------------------------------------

    private fun thisWeek(context: Context, id: Int, m: WeekModel, size: WidgetSize): RemoteViews {
        val res = context.resources
        val unitText =
            m.target?.let { res.getQuantityString(R.plurals.widget_week_target_unit, it, it) }
                ?: context.getString(if (m.minutes) R.string.widget_week_unit_minutes else R.string.widget_week_unit)
        val fraction = m.fraction
        val over = m.over
        val caption =
            when {
                m.minutes -> context.getString(R.string.widget_week_all_sports)
                m.target == null -> context.getString(R.string.widget_week_no_target)
                over != null -> res.getQuantityString(R.plurals.widget_week_over, over, over)
                else -> context.getString(R.string.widget_week_percent, ((fraction ?: 0.0) * 100).roundToInt())
            }
        val sessions = res.getQuantityString(R.plurals.widget_sessions, m.sessions, m.sessions)
        val spoken = context.getString(R.string.widget_week_content, "${m.total} $unitText, $caption, $sessions")
        val short = withUnit(m.total.toString(), m.target?.let { context.getString(R.string.widget_week_target_short, it) } ?: unitText, size)
        if (size == WidgetSize.COMPACT) return compact(context, id, short, caption, WidgetDestination.PROGRESS, spoken)
        if (size == WidgetSize.STACK) return stack(context, id, short, caption, WidgetDestination.PROGRESS, spoken)
        val layout =
            when (size) {
                WidgetSize.MEDIUM, WidgetSize.WIDE -> R.layout.widget_progress_medium
                WidgetSize.LARGE -> R.layout.widget_progress_large
                else -> R.layout.widget_progress_small
            }
        val rv = RemoteViews(context.packageName, layout)
        rv.setTextViewText(R.id.widget_label, context.getString(R.string.widget_this_week_name))
        val narrow = size == WidgetSize.SMALL || size == WidgetSize.TALL
        rv.setTextViewText(R.id.widget_value, if (narrow) short else m.total.toString())
        if (!narrow) rv.setTextViewText(R.id.widget_unit, unitText)
        if (fraction != null) {
            rv.setViewVisibility(R.id.widget_progress, View.VISIBLE)
            rv.setProgressBar(R.id.widget_progress, 1000, (fraction * 1000).roundToInt(), false)
        } else {
            rv.setViewVisibility(R.id.widget_progress, View.GONE)
        }
        rv.setTextViewText(R.id.widget_caption, caption)
        if (narrow) {
            rv.setInt(R.id.widget_caption, "setMaxLines", if (size == WidgetSize.TALL) 2 else 1)
            rv.show(R.id.widget_detail1, sessions.takeIf { size == WidgetSize.TALL })
        } else {
            rv.setTextViewText(R.id.widget_meta, context.getString(R.string.widget_week_from, dayMonth(m.weekStart)))
            rv.setTextViewText(R.id.widget_detail1, sessions)
        }
        if (size == WidgetSize.LARGE) {
            val dayIds =
                listOf(
                    Triple(R.id.widget_day1, R.id.widget_day1_count, R.id.widget_day1_label),
                    Triple(R.id.widget_day2, R.id.widget_day2_count, R.id.widget_day2_label),
                    Triple(R.id.widget_day3, R.id.widget_day3_count, R.id.widget_day3_label),
                    Triple(R.id.widget_day4, R.id.widget_day4_count, R.id.widget_day4_label),
                    Triple(R.id.widget_day5, R.id.widget_day5_count, R.id.widget_day5_label),
                    Triple(R.id.widget_day6, R.id.widget_day6_count, R.id.widget_day6_label),
                    Triple(R.id.widget_day7, R.id.widget_day7_count, R.id.widget_day7_label),
                )
            val locale = Locale.getDefault()
            dayIds.forEachIndexed { i, (column, count, label) ->
                val day = m.weekStart.plusDays(i.toLong()).dayOfWeek
                val arrows = m.days[i]
                val countText =
                    if (arrows > 0) arrows.toString() else context.getString(R.string.widget_week_no_arrows)
                val letter = day.getDisplayName(TextStyle.NARROW, locale)
                rv.setTextViewText(count, countText)
                // Today is marked with a shape (▸), not a colour.
                rv.setTextViewText(
                    label,
                    if (i == m.todayIndex) context.getString(R.string.widget_week_today, letter) else letter,
                )
                val full = day.getDisplayName(TextStyle.FULL, locale)
                val spokenCount =
                    res.getQuantityString(if (m.minutes) R.plurals.widget_minutes else R.plurals.widget_arrows, arrows, arrows)
                rv.setContentDescription(
                    column,
                    context.getString(
                        if (i == m.todayIndex) R.string.widget_week_day_today_content
                        else R.string.widget_week_day_content,
                        full,
                        spokenCount,
                    ),
                )
            }
            if (m.planTitle != null) {
                rv.setViewVisibility(R.id.widget_detail2, View.VISIBLE)
                rv.setTextViewText(R.id.widget_detail2, context.getString(R.string.widget_week_plan, m.planTitle))
            } else {
                rv.setViewVisibility(R.id.widget_detail2, View.GONE)
            }
            rv.setTextViewText(R.id.widget_footer, context.getString(R.string.widget_provenance_native))
        }
        open(context, rv, id, WidgetDestination.PROGRESS, spoken)
        return rv
    }

    // -----------------------------------------------------------------------------------------
    // Next physio day: next
    // -----------------------------------------------------------------------------------------

    private fun nextPhysio(
        context: Context,
        id: Int,
        m: NextPhysioModel,
        size: WidgetSize,
        now: ZonedDateTime,
    ): RemoteViews {
        val res = context.resources
        val today = now.toLocalDate()
        val distance = WidgetDates.daysFrom(today, m.next.date)
        val dayName =
            when (distance) {
                0L -> context.getString(R.string.widget_physio_today)
                1L -> context.getString(R.string.widget_physio_tomorrow)
                else -> m.next.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            }
        // The absolute date stays true even if a redraw at midnight is late.
        val absolute = date(m.next.date)
        val caption =
            if (distance >= 2) {
                // The weekday is the value above it.
                sep(
                    context,
                    res.getQuantityString(R.plurals.widget_physio_in_days, distance.toInt(), distance.toInt()),
                    dayMonth(m.next.date),
                )
            } else {
                absolute
            }
        val holds = holds(context, m.next)
        val spoken = context.getString(R.string.widget_physio_content, "$dayName, $caption, $holds")
        if (size == WidgetSize.COMPACT) {
            // No label fits, so the caption says what the day is for.
            val what = context.getString(R.string.widget_physio_compact, dayMonth(m.next.date))
            return compact(context, id, dayName, what, WidgetDestination.BODY, spoken)
        }
        if (size == WidgetSize.STACK) {
            val what = context.getString(R.string.widget_physio_compact, dayMonth(m.next.date))
            return stack(context, id, dayName, what, WidgetDestination.BODY, spoken)
        }
        val layout =
            when (size) {
                WidgetSize.MEDIUM, WidgetSize.WIDE -> R.layout.widget_next_medium
                WidgetSize.LARGE -> R.layout.widget_next_large
                else -> R.layout.widget_next_small
            }
        val rv = RemoteViews(context.packageName, layout)
        rv.setTextViewText(
            R.id.widget_label,
            context.getString(if (size == WidgetSize.LARGE) R.string.widget_next_physio_name else R.string.widget_next_physio_short),
        )
        rv.setTextViewText(R.id.widget_value, dayName)
        rv.setTextViewText(R.id.widget_caption, caption)
        val adherence =
            m.adherence?.let { w ->
                res.getQuantityString(
                    R.plurals.widget_physio_adherence,
                    w.expected,
                    w.completed,
                    w.expected,
                    (w.percent ?: 0.0).roundToInt(),
                )
            }
        when (size) {
            WidgetSize.COMPACT, WidgetSize.STACK -> Unit
            WidgetSize.SMALL, WidgetSize.TALL -> {
                val tall = size == WidgetSize.TALL
                rv.setInt(R.id.widget_caption, "setMaxLines", if (tall) 2 else 1)
                // One count to a line: joined, they are wider than two cells at a large font.
                val lines = "${exercises(context, m.next)}\n${plans(context, m.next)}"
                rv.show(R.id.widget_detail1, lines.takeIf { tall })
            }
            WidgetSize.MEDIUM, WidgetSize.WIDE -> {
                rv.wrapDetails(size, 2, 2, 3)
                rv.setTextViewText(R.id.widget_detail1, holds)
                rv.show(
                    R.id.widget_detail2,
                    if (m.todayLogged) context.getString(R.string.widget_physio_today_logged) else null,
                )
                rv.show(
                    R.id.widget_detail3,
                    m.adherence?.let { w ->
                        if (size == WidgetSize.WIDE) {
                            sep(context, context.getString(R.string.widget_physio_adherence_label), adherence.orEmpty())
                        } else {
                            context.getString(R.string.widget_physio_adherence_short, w.completed, w.expected)
                        }
                    },
                )
            }
            WidgetSize.LARGE -> {
                rv.setInt(R.id.widget_detail1, "setMaxLines", 2)
                rv.setTextViewText(
                    R.id.widget_detail1,
                    if (m.todayLogged) sep(context, holds, context.getString(R.string.widget_physio_today_logged)) else holds,
                )
                val upcoming =
                    m.upcoming.drop(1).map { day ->
                        date(day.date) to exercises(context, day)
                    }
                val adherenceRow =
                    m.adherence?.let {
                        context.getString(R.string.widget_physio_adherence_label) to
                            context.getString(R.string.widget_physio_adherence_count, it.completed, it.expected)
                    }
                rowsText(rv, listOfNotNull(*upcoming.toTypedArray(), adherenceRow), 4)
                rv.setTextViewText(R.id.widget_footer, context.getString(R.string.widget_physio_privacy))
            }
        }
        open(context, rv, id, WidgetDestination.BODY, spoken)
        return rv
    }

    private fun holds(context: Context, day: PhysioDay): String =
        sep(context, exercises(context, day), plans(context, day))

    private fun exercises(context: Context, day: PhysioDay): String =
        context.resources.getQuantityString(R.plurals.widget_exercises, day.exercises, day.exercises)

    private fun plans(context: Context, day: PhysioDay): String =
        context.resources.getQuantityString(R.plurals.widget_plans, day.plans, day.plans)

    // -----------------------------------------------------------------------------------------
    // Readiness: stat
    // -----------------------------------------------------------------------------------------

    fun readinessWord(context: Context, mark: ReadinessMark): String =
        context.getString(
            when (mark) {
                ReadinessMark.READY -> R.string.widget_readiness_ready
                ReadinessMark.CAUTION -> R.string.widget_readiness_caution
                ReadinessMark.REST_ADVISED -> R.string.widget_readiness_rest
                ReadinessMark.ON_PAUSE -> R.string.widget_readiness_pause
                ReadinessMark.NO_DATA -> R.string.widget_readiness_no_data
            },
        )

    private fun readiness(context: Context, id: Int, m: ReadinessModel, size: WidgetSize): RemoteViews {
        val res = context.resources
        val word = readinessWord(context, m.mark)
        val level = context.getString(R.string.widget_readiness_value, m.mark.glyph, word)
        // Readiness can lapse unseen (a check-in goes stale), so it always prints when it was read.
        val asOf = context.getString(R.string.widget_as_of, time(context, m.computedAtMs))
        val noCheckin = context.getString(R.string.widget_readiness_no_checkin)
        // With no check-in at all the cascade has nothing to lower the level with; say so wherever
        // the level is shown, so missing data never reads as readiness.
        val shortCaption = if (m.checkin == null) sep(context, noCheckin, asOf) else asOf
        val spoken = context.getString(R.string.widget_readiness_content, "$word, $shortCaption")
        if (size == WidgetSize.COMPACT || size == WidgetSize.STACK) {
            val caption = if (m.checkin == null) context.getString(R.string.widget_readiness_no_checkin_short) else asOf
            return if (size == WidgetSize.COMPACT) compact(context, id, level, caption, WidgetDestination.HOME, spoken)
            else stack(context, id, level, caption, WidgetDestination.HOME, spoken)
        }
        val rv = RemoteViews(context.packageName, statLayout(size))
        rv.setTextViewText(R.id.widget_label, context.getString(R.string.widget_readiness_name))
        if (size == WidgetSize.LARGE) {
            rv.setTextViewText(R.id.widget_value, level)
            rv.setTextViewTextSize(R.id.widget_value, TypedValue.COMPLEX_UNIT_SP, 24f)
            rv.show(R.id.widget_unit, null)
        } else {
            // The word is a step smaller than a score, and shrinks further where the column is narrow.
            rv.setTextViewText(R.id.widget_value, sized(level, 0.86f))
        }
        rv.setContentDescription(R.id.widget_value, word)
        // Medium and larger print the check-in (or its absence) on their own line. In 2x1 a missing
        // check-in matters more than the time.
        rv.setTextViewText(
            R.id.widget_caption,
            when (size) {
                WidgetSize.SMALL -> if (m.checkin == null) noCheckin else asOf
                WidgetSize.TALL -> shortCaption
                else -> asOf
            },
        )
        val checkinLine =
            m.checkin?.let { context.getString(R.string.widget_readiness_checkin, weekdayTime(context, it.atMs)) }
                ?: noCheckin
        val energy = m.checkin?.energy?.let { context.getString(R.string.widget_readiness_out_of_five, it) }
        val sleep = m.checkin?.sleep?.let { context.getString(R.string.widget_readiness_out_of_five, it) }
        val soreness =
            m.checkin?.let { res.getQuantityString(R.plurals.widget_regions, it.sorenessRegions, it.sorenessRegions) }
        val acwr =
            m.acwr?.let { context.getString(R.string.widget_readiness_acwr_value, it) }
                ?: context.getString(R.string.widget_readiness_acwr_building)
        when (size) {
            WidgetSize.COMPACT, WidgetSize.STACK -> Unit
            WidgetSize.SMALL, WidgetSize.TALL -> {
                // Only the level: what is behind it stays off the smallest squares (docs/widgets.md).
                rv.setInt(R.id.widget_caption, "setMaxLines", if (size == WidgetSize.TALL) 3 else 1)
            }
            WidgetSize.MEDIUM, WidgetSize.WIDE -> {
                rv.wrapDetails(size, 3, 2, 3)
                rv.setTextViewText(R.id.widget_detail1, checkinLine)
                rv.setTextViewText(
                    R.id.widget_detail2,
                    listOfNotNull(
                            energy?.let { context.getString(R.string.widget_fact, context.getString(R.string.widget_readiness_energy), it) },
                            sleep?.let { context.getString(R.string.widget_fact, context.getString(R.string.widget_readiness_sleep), it) },
                        )
                        .joinToString(" · "),
                )
                rv.setTextViewText(
                    R.id.widget_detail3,
                    context.getString(R.string.widget_fact, context.getString(R.string.widget_readiness_acwr_short), acwr),
                )
            }
            WidgetSize.LARGE -> {
                rv.setTextViewText(R.id.widget_detail1, checkinLine)
                rows(
                    context,
                    rv,
                    listOfNotNull(
                        energy?.let { R.string.widget_readiness_energy to it },
                        sleep?.let { R.string.widget_readiness_sleep to it },
                        soreness?.let { R.string.widget_readiness_soreness to it },
                        R.string.widget_readiness_acwr to acwr,
                    ),
                    4,
                )
                rv.setTextViewText(R.id.widget_footer, context.getString(R.string.widget_provenance_native_short))
                rv.setViewVisibility(R.id.widget_action, View.VISIBLE)
                rv.setTextViewText(R.id.widget_action, context.getString(R.string.widget_readiness_log))
                rv.setOnClickPendingIntent(R.id.widget_action, openIntent(context, id, WidgetDestination.LOG))
                rv.setContentDescription(
                    R.id.widget_action,
                    context.getString(
                        R.string.widget_open_description,
                        context.getString(R.string.widget_readiness_log),
                        context.getString(R.string.widget_destination_log),
                    ),
                )
            }
        }
        open(context, rv, id, WidgetDestination.HOME, spoken)
        return rv
    }

    // -----------------------------------------------------------------------------------------
    // Active rig: card
    // -----------------------------------------------------------------------------------------

    private fun activeRig(context: Context, id: Int, m: RigModel, size: WidgetSize): RemoteViews {
        val bow =
            context.getString(
                when (m.bowType) {
                    BowType.RECURVE -> R.string.widget_bow_recurve
                    BowType.COMPOUND -> R.string.widget_bow_compound
                    BowType.BAREBOW -> R.string.widget_bow_barebow
                },
            )
        val poundage =
            m.poundageLbs?.let { lbs ->
                when (m.poundageSource) {
                    PoundageSource.MEASURED -> context.getString(R.string.widget_rig_lbs_measured, lbs)
                    PoundageSource.ESTIMATED -> context.getString(R.string.widget_rig_lbs_estimated, lbs)
                    else -> context.getString(R.string.widget_rig_lbs_marked, lbs)
                }
            }
        val meta = poundage?.let { sep(context, bow, it) } ?: bow
        val spoken = context.getString(R.string.widget_rig_content, "${m.name}, $meta")
        if (size == WidgetSize.COMPACT) return compact(context, id, m.name, poundage ?: bow, WidgetDestination.RIGS, spoken)
        if (size == WidgetSize.STACK) return stack(context, id, m.name, poundage ?: bow, WidgetDestination.RIGS, spoken)
        val layout =
            when (size) {
                WidgetSize.MEDIUM, WidgetSize.WIDE -> R.layout.widget_card_medium
                WidgetSize.LARGE -> R.layout.widget_card_large
                else -> R.layout.widget_card_small
            }
        val rv = RemoteViews(context.packageName, layout)
        rv.setTextViewText(R.id.widget_label, context.getString(R.string.widget_active_rig_name))
        rv.setTextViewText(R.id.widget_title, m.name)
        rv.setTextViewText(R.id.widget_caption, meta)
        val facts = m.facts.map { fact -> context.getString(factLabel(fact.key)) to factValue(context, fact) }
        when (size) {
            WidgetSize.COMPACT, WidgetSize.STACK -> Unit
            WidgetSize.SMALL, WidgetSize.TALL -> {
                val tall = size == WidgetSize.TALL
                val fact =
                    facts.firstOrNull()?.let { (k, v) ->
                        // The unit stays with its number when the line wraps.
                        context.getString(R.string.widget_fact, k, v.replace(Regex(" (?=[a-z]+$)"), "\u00A0"))
                    } ?: context.getString(R.string.widget_rig_no_tuning)
                rv.setInt(R.id.widget_title, "setMaxLines", if (tall) 2 else 1)
                rv.setInt(R.id.widget_caption, "setMaxLines", if (tall) 3 else 2)
                rv.show(R.id.widget_detail1, fact.takeIf { tall })
            }
            WidgetSize.MEDIUM, WidgetSize.WIDE -> {
                val lines = facts.map { (k, v) -> context.getString(R.string.widget_fact, k, v) }
                rv.setTextViewText(
                    R.id.widget_detail1,
                    lines.getOrNull(0) ?: context.getString(R.string.widget_rig_no_tuning),
                )
                rv.setTextViewText(R.id.widget_detail2, lines.getOrNull(1).orEmpty())
            }
            WidgetSize.LARGE -> {
                if (facts.isEmpty()) {
                    rv.setViewVisibility(R.id.widget_detail1, View.VISIBLE)
                    rv.setTextViewText(R.id.widget_detail1, context.getString(R.string.widget_rig_no_tuning))
                } else {
                    rv.setViewVisibility(R.id.widget_detail1, View.GONE)
                }
                rowsText(rv, facts, 6)
                rv.setTextViewText(R.id.widget_footer, "")
            }
        }
        open(context, rv, id, WidgetDestination.RIGS, spoken)
        return rv
    }

    private fun factLabel(key: RigFactKey): Int =
        when (key) {
            RigFactKey.BRACE_HEIGHT -> R.string.widget_rig_brace
            RigFactKey.TILLER -> R.string.widget_rig_tiller
            RigFactKey.ARROW_SPINE -> R.string.widget_rig_spine
            RigFactKey.ARROW_LENGTH -> R.string.widget_rig_arrow_length
            RigFactKey.POINT_MASS -> R.string.widget_rig_point
            RigFactKey.ARROW_MASS -> R.string.widget_rig_arrow_mass
            RigFactKey.FOC -> R.string.widget_rig_foc
            RigFactKey.GPP -> R.string.widget_rig_gpp
        }

    private fun factValue(context: Context, fact: RigFact): String {
        val v = fact.values
        return when (fact.key) {
            RigFactKey.BRACE_HEIGHT, RigFactKey.ARROW_LENGTH -> context.getString(R.string.widget_value_mm, v[0])
            RigFactKey.TILLER -> context.getString(R.string.widget_value_tiller, v[0], v[1])
            RigFactKey.ARROW_SPINE -> context.getString(R.string.widget_value_number, v[0])
            RigFactKey.POINT_MASS, RigFactKey.ARROW_MASS -> context.getString(R.string.widget_value_grains, v[0])
            RigFactKey.FOC -> context.getString(R.string.widget_value_percent, v[0])
            RigFactKey.GPP -> context.getString(R.string.widget_value_decimal, v[0])
        }
    }

    // -----------------------------------------------------------------------------------------
    // Start training: pads
    // -----------------------------------------------------------------------------------------

    private val padIds =
        listOf(
            Triple(R.id.widget_pad1, R.id.widget_pad1_icon, R.id.widget_pad1_label),
            Triple(R.id.widget_pad2, R.id.widget_pad2_icon, R.id.widget_pad2_label),
            Triple(R.id.widget_pad3, R.id.widget_pad3_icon, R.id.widget_pad3_label),
            Triple(R.id.widget_pad4, R.id.widget_pad4_icon, R.id.widget_pad4_label),
            Triple(R.id.widget_pad5, R.id.widget_pad5_icon, R.id.widget_pad5_label),
            Triple(R.id.widget_pad6, R.id.widget_pad6_icon, R.id.widget_pad6_label),
        )

    private fun quickStart(context: Context, id: Int, content: WidgetContent.QuickStart, size: WidgetSize): RemoteViews {
        val open = content.open.takeIf { content.archer }
        val layout =
            when (size) {
                WidgetSize.COMPACT -> R.layout.widget_pads_compact
                WidgetSize.STACK, WidgetSize.SMALL, WidgetSize.TALL -> R.layout.widget_pads_small
                WidgetSize.MEDIUM, WidgetSize.WIDE -> R.layout.widget_pads_medium
                WidgetSize.LARGE -> R.layout.widget_pads_large
            }
        val rv = RemoteViews(context.packageName, layout)
        val pads = QuickStart.pads(size, content.archer)
        pads.forEachIndexed { i, pad ->
            val (container, icon, label) = padIds[i]
            val resume = pad == Pad.SCORE && open != null
            val (iconRes, labelRes, descriptionRes) =
                when (pad) {
                    Pad.SCORE ->
                        if (resume) Triple(R.drawable.ic_widget_score, R.string.widget_pad_resume, R.string.widget_pad_resume_description)
                        else Triple(R.drawable.ic_widget_score, R.string.widget_pad_score, R.string.widget_pad_score_description)
                    Pad.TRAIN -> Triple(R.drawable.ic_widget_train, R.string.widget_pad_train, R.string.widget_pad_train_description)
                    Pad.LOG -> Triple(R.drawable.ic_widget_log, R.string.widget_pad_log, R.string.widget_pad_log_description)
                    Pad.PROGRESS ->
                        Triple(R.drawable.ic_widget_progress, R.string.widget_pad_progress, R.string.widget_pad_progress_description)
                    Pad.BODY -> Triple(R.drawable.ic_widget_body, R.string.widget_pad_body, R.string.widget_pad_body_description)
                    Pad.CALENDAR ->
                        Triple(R.drawable.ic_widget_calendar, R.string.widget_pad_calendar, R.string.widget_pad_calendar_description)
                }
            rv.setImageViewResource(icon, iconRes)
            rv.setTextViewText(label, context.getString(labelRes))
            rv.setContentDescription(container, context.getString(descriptionRes))
            rv.setOnClickPendingIntent(container, openIntent(context, id, pad.destination))
        }
        if (size == WidgetSize.LARGE) {
            // The sixth place stays empty rather than stretching the row above it.
            if (pads.size < padIds.size) rv.setViewVisibility(padIds.last().first, View.INVISIBLE)
            if (!content.archer) rv.setTextViewText(R.id.widget_caption, context.getString(R.string.widget_pads_caption))
            else rv.setTextViewText(
                R.id.widget_caption,
                open?.let {
                    context.resources.getQuantityString(
                        R.plurals.widget_pads_open_card,
                        it.arrowsPlanned,
                        LastScorecard.shortRoundName(it.roundName) ?: it.roundName,
                        it.arrowsShot,
                        it.arrowsPlanned,
                    )
                } ?: context.getString(R.string.widget_pads_no_open_card),
            )
        }
        return rv
    }

    // -----------------------------------------------------------------------------------------
    // Shared helpers
    // -----------------------------------------------------------------------------------------

    private fun statLayout(size: WidgetSize) =
        when (size) {
            WidgetSize.MEDIUM, WidgetSize.WIDE -> R.layout.widget_stat_medium
            WidgetSize.LARGE -> R.layout.widget_stat_large
            else -> R.layout.widget_stat_small
        }

    private val rowIds =
        listOf(
            Triple(R.id.widget_row1, R.id.widget_row1_key, R.id.widget_row1_value),
            Triple(R.id.widget_row2, R.id.widget_row2_key, R.id.widget_row2_value),
            Triple(R.id.widget_row3, R.id.widget_row3_key, R.id.widget_row3_value),
            Triple(R.id.widget_row4, R.id.widget_row4_key, R.id.widget_row4_value),
            Triple(R.id.widget_row5, R.id.widget_row5_key, R.id.widget_row5_value),
            Triple(R.id.widget_row6, R.id.widget_row6_key, R.id.widget_row6_value),
        )

    private fun rows(context: Context, rv: RemoteViews, rows: List<Pair<Int, String>>, capacity: Int) =
        rowsText(rv, rows.map { (key, value) -> context.getString(key) to value }, capacity)

    /** Fills rows 1..[capacity] of the layout; unused rows stay gone. */
    private fun rowsText(rv: RemoteViews, rows: List<Pair<String, String>>, capacity: Int) {
        rowIds.take(capacity).forEachIndexed { i, (row, key, value) ->
            val entry = rows.getOrNull(i)
            if (entry == null) {
                rv.setViewVisibility(row, View.GONE)
            } else {
                rv.setViewVisibility(row, View.VISIBLE)
                rv.setTextViewText(key, entry.first)
                rv.setTextViewText(value, entry.second)
            }
        }
    }

    private fun sep(context: Context, a: String, b: String) = context.getString(R.string.widget_separator, a, b)

    private fun date(day: LocalDate): String = formatted(day, "EEEdMMM")

    private fun dayMonth(day: LocalDate): String = unbroken(formatted(day, "dMMM"))

    /** A day and its month, or an hour and its AM or PM, stay on one line when the text wraps. */
    private fun unbroken(text: String) = text.replace(' ', '\u00A0')

    private fun formatted(day: LocalDate, skeleton: String): String {
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
        return day.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
    }

    /** A check-in counts for a day and a half, so its weekday is enough to place it. */
    private fun weekdayTime(context: Context, epochMs: Long): String {
        val day = java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneId.systemDefault()).dayOfWeek
        return "${day.getDisplayName(TextStyle.SHORT, Locale.getDefault())} ${time(context, epochMs)}"
    }

    private fun time(context: Context, epochMs: Long): String =
        unbroken(DateFormat.getTimeFormat(context).format(Date(epochMs)))

    fun nameOf(kind: WidgetKind): Int =
        when (kind) {
            WidgetKind.LAST_SCORECARD -> R.string.widget_last_scorecard_name
            WidgetKind.THIS_WEEK -> R.string.widget_this_week_name
            WidgetKind.NEXT_PHYSIO -> R.string.widget_next_physio_name
            WidgetKind.READINESS -> R.string.widget_readiness_name
            WidgetKind.ACTIVE_RIG -> R.string.widget_active_rig_name
            WidgetKind.QUICK_START -> R.string.widget_quick_start_name
        }

    /** The label where the column is narrow: one or two short words that fit at every font size. */
    private fun shortNameOf(kind: WidgetKind): Int =
        when (kind) {
            WidgetKind.LAST_SCORECARD -> R.string.widget_last_scorecard_short
            WidgetKind.NEXT_PHYSIO -> R.string.widget_next_physio_short
            WidgetKind.QUICK_START -> R.string.widget_quick_start_short
            else -> nameOf(kind)
        }

    fun destinationOf(kind: WidgetKind): WidgetDestination =
        when (kind) {
            WidgetKind.LAST_SCORECARD -> WidgetDestination.PROGRESS
            WidgetKind.THIS_WEEK -> WidgetDestination.PROGRESS
            WidgetKind.NEXT_PHYSIO -> WidgetDestination.BODY
            WidgetKind.READINESS -> WidgetDestination.HOME
            WidgetKind.ACTIVE_RIG -> WidgetDestination.RIGS
            WidgetKind.QUICK_START -> WidgetDestination.SCORE
        }

    private fun destinationName(context: Context, d: WidgetDestination): String =
        context.getString(
            when (d) {
                WidgetDestination.HOME -> R.string.widget_destination_home
                WidgetDestination.SCORE -> R.string.widget_destination_score
                WidgetDestination.TRAIN -> R.string.widget_destination_train
                WidgetDestination.LOG -> R.string.widget_destination_log
                WidgetDestination.PROGRESS -> R.string.widget_destination_progress
                WidgetDestination.BODY -> R.string.widget_destination_body
                WidgetDestination.CALENDAR -> R.string.widget_destination_calendar
                WidgetDestination.RIGS -> R.string.widget_destination_rigs
            },
        )

    /** The whole widget is one tap target that opens [destination]; TalkBack reads [spoken]. */
    private fun open(context: Context, rv: RemoteViews, id: Int, destination: WidgetDestination, spoken: String) {
        rv.setOnClickPendingIntent(android.R.id.background, openIntent(context, id, destination))
        rv.setContentDescription(
            android.R.id.background,
            context.getString(R.string.widget_open_description, spoken, destinationName(context, destination)),
        )
    }

    /**
     * An explicit intent for the app's own WidgetTapActivity: a fixed action plus a destination
     * name it validates. Immutable, and keyed per widget id and destination so two widgets never
     * share one. No CLEAR_TOP: WidgetTapActivity decides, from what is on top of the app's task,
     * whether the tap may navigate (see WidgetLaunch.tapAction).
     */
    fun openIntent(context: Context, appWidgetId: Int, destination: WidgetDestination): PendingIntent {
        val intent =
            Intent(context, WidgetTapActivity::class.java)
                .setAction(WidgetLaunch.ACTION_OPEN)
                .putExtra(WidgetLaunch.EXTRA_DESTINATION, destination.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        return PendingIntent.getActivity(
            context,
            WidgetLaunch.requestCode(appWidgetId, destination),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
