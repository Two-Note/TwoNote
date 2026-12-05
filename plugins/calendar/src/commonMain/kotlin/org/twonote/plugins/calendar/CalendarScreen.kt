package org.twonote.plugins.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kizitonwose.calendar.compose.WeekCalendar
import com.kizitonwose.calendar.compose.weekcalendar.rememberWeekCalendarState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import org.twonote.api.LocalAppKernel
import org.twonote.api.UIContext
import org.twonote.api.extensions.getSetting
import org.twonote.api.extensions.setSetting
import org.twonote.components.ButtonType
import org.twonote.components.TwoNoteButton
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize
import kotlin.time.Clock
import org.twonote.api.i18n.Translations

/**
 * Main calendar screen. Loads the iCal URL from settings or shows a setup form.
 * Renders a week calendar view with a time grid once a valid URL is configured.
 */
@Composable
fun CalendarScreen(context: UIContext) {
    val kernel = LocalAppKernel.current
    val scope = rememberCoroutineScope()
    val translations = rememberPluginTranslations()

    var icalUrl by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        val url = kernel.getSetting("icalUrl").getOrNull() as? String
        if (!url.isNullOrBlank()) {
            icalUrl = url
        }
        isLoading = false
    }

    if (isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else if (icalUrl.isNullOrBlank()) {
        UrlSetupContent(
            translations = translations,
            onSave = { url ->
                scope.launch {
                    kernel.setSetting("icalUrl", url)
                    icalUrl = url
                }
            }
        )
    } else {
        CalendarContent(icalUrl = icalUrl!!, translations = translations)
    }
}

/** Header bar with title, week navigation, and "Today" button. Adapts layout for narrow screens. */
@Composable
private fun CalendarHeader(
    isFetching: Boolean,
    dateRangeText: String,
    translations: Translations,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onToday: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(all = 16.dp)) {
        if (maxWidth < 480.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CalendarTitleRow(isFetching, translations)
                CalendarControlsRow(dateRangeText, translations, onPreviousWeek, onNextWeek, onToday)
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CalendarTitleRow(isFetching, translations)
                CalendarControlsRow(dateRangeText, translations, onPreviousWeek, onNextWeek, onToday)
            }
        }
    }
}

@Composable
private fun CalendarTitleRow(isFetching: Boolean, translations: Translations) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppSvgIcon(name = "calendar", size = IconSize.LARGE_MOBILE, tint = MaterialTheme.colorScheme.primary)
        Text(
            text = translations[I18nKeys.calendar],
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        if (isFetching) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp
            )
        }
    }
}

@Composable
private fun CalendarControlsRow(
    dateRangeText: String,
    translations: Translations,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onToday: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onPreviousWeek,
            modifier = Modifier.size(IconSize.MEDIUM.value + 10.dp),
            shape = RoundedCornerShape(percent = 20)
        ) {
            AppSvgIcon(name = "left", size = IconSize.MEDIUM, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(
            onClick = onNextWeek,
            modifier = Modifier.size(IconSize.MEDIUM.value + 10.dp),
            shape = RoundedCornerShape(percent = 20)
        ) {
            AppSvgIcon(name = "right", size = IconSize.MEDIUM, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            text = dateRangeText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        TwoNoteButton(
            onClick = onToday,
            type = ButtonType.SECONDARY,
            text = translations[I18nKeys.today]
        )
    }
}

/** Setup form prompting the user to enter an iCal URL. */
@Composable
private fun UrlSetupContent(
    translations: Translations,
    onSave: (String) -> Unit
) {
    var urlInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        AppSvgIcon(
            name = "calendar",
            size = IconSize.LARGE_DESKTOP,
            tint = MaterialTheme.colorScheme.primary
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = translations[I18nKeys.calendarSetup],
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = translations[I18nKeys.calendarSetupDescription],
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(24.dp))

        OutlinedTextField(
            value = urlInput,
            onValueChange = { urlInput = it },
            label = { Text(translations[I18nKeys.icalUrl]) },
            placeholder = { Text(translations[I18nKeys.icalUrlPlaceholder]) },
            singleLine = true,
            modifier = Modifier.width(400.dp)
        )

        Spacer(modifier = Modifier.height(16.dp))

        TwoNoteButton(
            onClick = { onSave(urlInput.trim()) },
            enabled = urlInput.isNotBlank(),
            text = translations[I18nKeys.saveAndLoad]
        )
    }
}

/** Week calendar view with day headers, time grid, and events loaded from [icalUrl]. */
@Composable
private fun CalendarContent(icalUrl: String, translations: Translations) {
    val kernel = LocalAppKernel.current
    val today = remember { Clock.System.todayIn(TimeZone.currentSystemDefault()) }
    val scope = rememberCoroutineScope()

    val startDate = remember { today.minus(100, DateTimeUnit.WEEK) }
    val endDate = remember { today.plus(100, DateTimeUnit.WEEK) }
    val firstDayOfWeekLocale = remember { DayOfWeek.MONDAY }

    val state = rememberWeekCalendarState(
        startDate = startDate,
        endDate = endDate,
        firstVisibleWeekDate = today,
        firstDayOfWeek = firstDayOfWeekLocale
    )

    var events by remember { mutableStateOf<List<CalendarEvent>>(emptyList()) }
    var isFetching by remember { mutableStateOf(true) }
    var fetchError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(icalUrl) {
        isFetching = true
        fetchError = null
        ICalFetcher.fetchEvents(icalUrl, kernel = kernel)
            .onSuccess { result ->
                events = result.events
                if (result.isStale) {
                    fetchError = translations[I18nKeys.failedToLoad]
                }
            }
            .onFailure { fetchError = translations[I18nKeys.failedToLoad] }
        isFetching = false
    }

    val currentWeek = state.firstVisibleWeek
    val firstDayOfWeek = currentWeek.days.first().date
    val lastDayOfWeek = currentWeek.days.last().date

    val parsedFirstDay =
        "${firstDayOfWeek.day} ${firstDayOfWeek.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }}"
    val parsedLastDay =
        "${lastDayOfWeek.day} ${lastDayOfWeek.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }}"

    Column(modifier = Modifier.fillMaxSize()) {
        CalendarHeader(
            isFetching = isFetching,
            dateRangeText = "$parsedFirstDay – $parsedLastDay ${lastDayOfWeek.year}",
            translations = translations,
            onPreviousWeek = { scope.launch { state.animateScrollToWeek(date = state.firstVisibleWeek.days.first().date.minus(1, DateTimeUnit.WEEK)) } },
            onNextWeek = { scope.launch { state.animateScrollToWeek(date = state.firstVisibleWeek.days.first().date.plus(1, DateTimeUnit.WEEK)) } },
            onToday = { scope.launch { state.animateScrollToWeek(date = today) } }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            // Exchange Calendar library if less then whole week should be rendered. WeekCalendar can only show a whole week
            WeekCalendar(
                state = state,
                modifier = Modifier.padding(start = 60.dp),
                dayContent = { day ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Day(day)
                    }
                }
            )
        }

        if (fetchError != null) {
            Text(
                text = fetchError!!,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        Box(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            TimeGrid(state = state, events = events)
        }
    }
}
