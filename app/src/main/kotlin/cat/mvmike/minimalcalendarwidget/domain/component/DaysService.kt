// Copyright (c) 2016, Miquel Martí <miquelmarti111@gmail.com>
// See LICENSE for licensing information
package cat.mvmike.minimalcalendarwidget.domain.component

import android.content.Context
import android.text.Layout
import android.widget.RemoteViews
import cat.mvmike.minimalcalendarwidget.domain.Cell
import cat.mvmike.minimalcalendarwidget.domain.Colour
import cat.mvmike.minimalcalendarwidget.domain.Day
import cat.mvmike.minimalcalendarwidget.domain.Instance
import cat.mvmike.minimalcalendarwidget.domain.Variant
import cat.mvmike.minimalcalendarwidget.domain.Variant.MONTH
import cat.mvmike.minimalcalendarwidget.domain.Variant.WEEK
import cat.mvmike.minimalcalendarwidget.domain.configuration.BooleanConfigurationItem
import cat.mvmike.minimalcalendarwidget.domain.configuration.BooleanConfigurationItem.CalendarEventColourSelection
import cat.mvmike.minimalcalendarwidget.domain.configuration.BooleanConfigurationItem.CalendarVisibilitySelection
import cat.mvmike.minimalcalendarwidget.domain.configuration.CalendarColourOverride
import cat.mvmike.minimalcalendarwidget.domain.configuration.ColourConfigurationItem
import cat.mvmike.minimalcalendarwidget.domain.configuration.EnumConfigurationItem
import cat.mvmike.minimalcalendarwidget.domain.configuration.IntConfigurationItem.Page
import cat.mvmike.minimalcalendarwidget.domain.configuration.PercentageConfigurationItem
import cat.mvmike.minimalcalendarwidget.domain.configuration.item.SymbolSet
import cat.mvmike.minimalcalendarwidget.domain.configuration.item.TextColour
import cat.mvmike.minimalcalendarwidget.domain.configuration.item.TextSize
import cat.mvmike.minimalcalendarwidget.domain.configuration.item.Theme
import cat.mvmike.minimalcalendarwidget.domain.configuration.item.Transparency
import cat.mvmike.minimalcalendarwidget.domain.configuration.item.TransparencyRange
import cat.mvmike.minimalcalendarwidget.domain.configuration.item.withTransparency
import cat.mvmike.minimalcalendarwidget.domain.getCalendars
import cat.mvmike.minimalcalendarwidget.domain.getInstances
import cat.mvmike.minimalcalendarwidget.domain.intent.ActionableView.CellDay
import cat.mvmike.minimalcalendarwidget.infrastructure.resolver.GraphicResolver
import cat.mvmike.minimalcalendarwidget.infrastructure.resolver.SystemResolver
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale

object DaysService {

    private const val DAYS_IN_WEEK = 7
    private const val WEEK_NUMBER_RELATIVE_SIZE = 0.6f

    fun draw(
        context: Context,
        widgetRemoteView: RemoteViews,
        appWidgetId: Int,
        variant: Variant,
        firstDayOfWeek: DayOfWeek,
        widgetTheme: Theme,
        transparency: Transparency,
        textSize: TextSize
    ) {
        val systemLocalDate = SystemResolver.getSystemLocalDate()
        val systemZoneId = SystemResolver.getSystemZoneId()
        val widgetLocalDate = when (BooleanConfigurationItem.AllowPagination.get(context, appWidgetId)) {
            true -> systemLocalDate.plus(Page.get(context, appWidgetId).toLong(), variant.paginationTemporalUnit)
            else -> systemLocalDate
        }
        val initialLocalDate = when (variant) {
            WEEK -> getCurrentWeekInitialLocalDate(widgetLocalDate, firstDayOfWeek)
            MONTH -> when (BooleanConfigurationItem.FocusOnCurrentWeek.get(context, appWidgetId)) {
                true -> getFocusedOnCurrentWeekInitialLocalDate(widgetLocalDate, firstDayOfWeek)
                else -> getNaturalMonthInitialLocalDate(widgetLocalDate, firstDayOfWeek)
            }
        }

        val numberOfDays = (variant.numWeeks * DAYS_IN_WEEK).toLong()

        val instancesSymbolSet = EnumConfigurationItem.InstancesSymbolSet.get(context, appWidgetId)
        val symbolSize = PercentageConfigurationItem.WidgetSymbolSize.get(context, appWidgetId)
        val symbolRelativeSize = instancesSymbolSet.relativeSize * textSize.relativeValue * (0.5f + symbolSize.value / 100f)
        val instancesColour = ColourConfigurationItem.InstancesColour.get(context, appWidgetId).getInstancesColour(widgetTheme)
        val todayColour = ColourConfigurationItem.InstancesTodayColour.get(context, appWidgetId)
        val instancesTodayColour = todayColour.getInstancesColour(widgetTheme)
        val followEventColoursToday = todayColour == TextColour.FollowEventColours
        val useEventColours = BooleanConfigurationItem.UseEventColours.get(context, appWidgetId)
        val useCalendarColourPreferences = useEventColours || followEventColoursToday
        val colourSymbolsPerEvent = useEventColours && instancesSymbolSet.supportsPerEventColours &&
            BooleanConfigurationItem.ColourSymbolsPerEvent.get(context, appWidgetId)
        val showDeclinedEvents = BooleanConfigurationItem.ShowDeclinedEvents.get(context, appWidgetId)
        val underlineToday = BooleanConfigurationItem.UnderlineToday.get(context, appWidgetId)
        val outlineToday = BooleanConfigurationItem.OutlineToday.get(context, appWidgetId)
        val weekFields = when (BooleanConfigurationItem.ShowWeekNumber.get(context, appWidgetId)) {
            true -> getWeekFields(firstDayOfWeek, SystemResolver.getSystemLocale())
            else -> null
        }
        val instanceSet = when (instancesSymbolSet) {
            SymbolSet.NONE -> emptySet()
            else -> getInstances(
                context = context,
                from = initialLocalDate,
                to = initialLocalDate.plusDays(numberOfDays)
            )
        }
        val visibleCalendars = when {
            instanceSet.isEmpty() -> emptyList()
            else -> {
                val defaultVisibleCalendars = BooleanConfigurationItem.DefaultVisibleCalendars.get(context, appWidgetId)
                getCalendars(context)
                    .filter {
                        when {
                            defaultVisibleCalendars -> it.isVisible
                            else -> CalendarVisibilitySelection(it.id).get(context, appWidgetId)
                        }
                    }
            }
        }
        val visibleCalendarIds = visibleCalendars.map { it.id }.toSet()
        val visibleInstanceSet = instanceSet.filterVisibleInstances(visibleCalendarIds, showDeclinedEvents)
        val activeCalendarIds = visibleInstanceSet.map { it.calendarId }.toSet()
        val calendarBaseColours = if (useCalendarColourPreferences) {
            visibleCalendars.filter { it.id in activeCalendarIds }.associate { it.id to it.colour }
        } else {
            emptyMap()
        }
        val calendarsWithoutIndividualColours = if (useCalendarColourPreferences) {
            activeCalendarIds.filterNot { CalendarEventColourSelection(it).get(context, appWidgetId) }.toSet()
        } else {
            emptySet()
        }
        val calendarOverrides = if (useCalendarColourPreferences) {
            activeCalendarIds
                .mapNotNull { calendarId ->
                    CalendarColourOverride(calendarId).get(context, appWidgetId)?.let {
                        calendarId to Colour.Argb(GraphicResolver.getColour(it))
                    }
                }.toMap()
        } else {
            emptyMap()
        }
        val colourOf: (Instance) -> Colour.Argb? = {
            it.displayColourWithOverride(
                calendarOverride = calendarOverrides[it.calendarId],
                useIndividualEventColours = it.calendarId !in calendarsWithoutIndividualColours,
                calendarColour = calendarBaseColours[it.calendarId]
            )
        }

        for (week in 0 until variant.numWeeks) {
            val weekRowRemoteView: RemoteViews = GraphicResolver.createDaysRow(context)

            weekFields?.let {
                val weekNumber = initialLocalDate.toCurrentWeekAndWeekDay(week, 0).get(it.weekOfWeekBasedYear())
                val weekNumberCell = widgetTheme.getCellWeekNumber()
                val weekNumberRemoteView = GraphicResolver.createDayLayout(context)
                GraphicResolver.addWeekNumberToDaysRow(
                    context = context,
                    weekRowRemoteView = weekRowRemoteView,
                    weekNumberRemoteView = weekNumberRemoteView,
                    cell = Cell(
                        text = "$weekNumber",
                        colour = weekNumberCell.textColour,
                        relativeSize = textSize.relativeValue * WEEK_NUMBER_RELATIVE_SIZE
                    )
                )
            }

            for (weekDay in 0 until DAYS_IN_WEEK) {
                val currentDay = Day(initialLocalDate.toCurrentWeekAndWeekDay(week, weekDay))
                val isToday = currentDay.isToday(systemLocalDate)
                val dayCell = widgetTheme.getCellDay(
                    inMonth = currentDay.isInMonth(widgetLocalDate),
                    dayOfWeek = currentDay.getDayOfWeek()
                )
                val dayInstances = visibleInstanceSet.getInstancesForDay(currentDay, systemZoneId)
                val instancesSymbol = instancesSymbolSet.get(dayInstances.size)
                val useColoursForDay = if (isToday) followEventColoursToday else useEventColours
                val fallbackColour = if (isToday) instancesTodayColour else instancesColour
                val sharedColour = if (useColoursForDay) dayInstances.sharedDisplayColour(colourOf) else null
                val dayInstancesColour = sharedColour ?: fallbackColour
                val backgroundWithTransparency = dayCell.background
                    ?.let { GraphicResolver.getColourAsString(context, it) }
                    ?.withTransparency(
                        transparency = transparency,
                        transparencyRange = when {
                            currentDay.isWeekend() -> TransparencyRange.MODERATE
                            else -> TransparencyRange.LOW
                        }
                    )

                val dayOfMonthRemoteView = GraphicResolver.createDayLayout(context)
                val dotColours = if (colourSymbolsPerEvent && useColoursForDay) {
                    dayInstances.perEventSymbolColours(fallbackColour, colourOf)
                } else {
                    null
                }
                val drawnSymbol = dotColours?.let {
                    GraphicResolver.createEventDots(context, instancesSymbolSet, symbolRelativeSize, it)
                }
                val instancesSymbolRemoteView = drawnSymbol ?: when {
                    instancesSymbolSet == SymbolSet.NONE -> null
                    visibleInstanceSet.isEmpty() -> null
                    else -> GraphicResolver.createDayLayout(context)
                }
                val isOutlined = isToday && outlineToday
                GraphicResolver.addDayToDaysRow(
                    context = context,
                    weekRowRemoteView = weekRowRemoteView,
                    backgroundColour = backgroundWithTransparency,
                    outlineLayout = widgetTheme.dayOutlineLayout.takeIf { isOutlined },
                    outlineAlpha = transparency.getAlpha(TransparencyRange.COMPLETE).takeIf { isOutlined },
                    cells = listOf(
                        dayOfMonthRemoteView to Cell(
                            text = currentDay.getDayOfMonthString(),
                            colour = dayCell.textColour,
                            relativeSize = textSize.relativeValue,
                            bold = isToday,
                            highlightDrawable = when {
                                isToday && underlineToday -> widgetTheme.dayHighlightDrawable.get(
                                    text = currentDay.getDayOfMonthString(),
                                    isCentered = instancesSymbolRemoteView == null
                                )
                                else -> null
                            },
                            alignment = instancesSymbolRemoteView?.let {
                                Layout.Alignment.ALIGN_OPPOSITE
                            }
                        ),
                        instancesSymbolRemoteView to Cell(
                            text = instancesSymbol.toString(),
                            colour = dayInstancesColour,
                            relativeSize = symbolRelativeSize,
                            bold = true
                        ).takeIf { drawnSymbol == null }
                    )
                )
                CellDay.addListener(
                    context = context,
                    remoteViews = arrayOf(dayOfMonthRemoteView, instancesSymbolRemoteView),
                    appWidgetId = appWidgetId,
                    variant = variant,
                    startOfDay = currentDay.dayLocalDate.atStartOfDay(systemZoneId).toInstant()
                )
            }

            GraphicResolver.addToWidget(
                widgetRemoteView = widgetRemoteView,
                remoteView = weekRowRemoteView
            )
        }
    }

    internal fun getWeekFields(
        firstDayOfWeek: DayOfWeek,
        locale: Locale
    ): WeekFields = WeekFields.of(
        firstDayOfWeek,
        WeekFields.of(locale).minimalDaysInFirstWeek
    )

    internal fun getFocusedOnCurrentWeekInitialLocalDate(
        systemLocalDate: LocalDate,
        firstDayOfWeek: DayOfWeek
    ): LocalDate = getCurrentWeekInitialLocalDate(systemLocalDate, firstDayOfWeek).minusWeeks(1)

    internal fun getCurrentWeekInitialLocalDate(
        systemLocalDate: LocalDate,
        firstDayOfWeek: DayOfWeek
    ): LocalDate {
        val systemLocalDateWithFirstDayOfWeek = systemLocalDate.with(firstDayOfWeek)
        return when (systemLocalDateWithFirstDayOfWeek.isAfter(systemLocalDate)) {
            true -> systemLocalDateWithFirstDayOfWeek.minusWeeks(1)
            else -> systemLocalDateWithFirstDayOfWeek
        }
    }

    internal fun getNaturalMonthInitialLocalDate(
        systemLocalDate: LocalDate,
        firstDayOfWeek: DayOfWeek
    ): LocalDate {
        val firstDayOfMonth = LocalDate.of(systemLocalDate.year, systemLocalDate.monthValue, 1)
        val difference = firstDayOfWeek.ordinal - firstDayOfMonth[ChronoField.DAY_OF_WEEK] + 1
        val adjustedInitialLocalDate = firstDayOfMonth.plus(difference.toLong(), ChronoUnit.DAYS)

        return when (adjustedInitialLocalDate[ChronoField.DAY_OF_MONTH]) {
            in 2..15 -> adjustedInitialLocalDate.minusDays(DAYS_IN_WEEK.toLong())
            else -> adjustedInitialLocalDate
        }
    }

    internal fun Set<Instance>.filterVisibleInstances(
        visibleCalendarIds: Set<Int>,
        includeDeclinedEvents: Boolean
    ) = filter {
        it.calendarId in visibleCalendarIds && (includeDeclinedEvents || !it.isDeclined)
    }.toSet()

    internal fun Set<Instance>.getInstancesForDay(
        day: Day,
        systemZoneId: ZoneId
    ) = filter { it.isInDay(day.dayLocalDate, systemZoneId) }

    internal fun Instance.displayColourWithOverride(
        calendarOverride: Colour.Argb?,
        useIndividualEventColours: Boolean = true,
        calendarColour: Colour.Argb? = null
    ): Colour.Argb? = when {
        !useIndividualEventColours -> calendarOverride ?: calendarColour
        calendarOverride != null -> eventColour ?: calendarOverride
        else -> displayColour
    }

    internal fun List<Instance>.sharedDisplayColour(colourOf: (Instance) -> Colour.Argb? = Instance::displayColour) =
        firstOrNull()?.let(colourOf)?.takeIf { colour -> all { colourOf(it) == colour } }

    internal fun List<Instance>.perEventSymbolColours(fallback: Colour, colourOf: (Instance) -> Colour.Argb? = Instance::displayColour): List<Colour>? {
        if (size !in 2..4) return null
        val colours = sortedBy { it.id }.map { colourOf(it) ?: fallback }
        return colours.takeIf { colours.any { it != colours.first() } }
    }

    private fun LocalDate.toCurrentWeekAndWeekDay(
        week: Int,
        weekDay: Int
    ) = plus((week * DAYS_IN_WEEK + weekDay).toLong(), ChronoUnit.DAYS)
}