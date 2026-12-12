package com.ring.icc.ui

import android.app.DatePickerDialog
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.ring.icc.R
import com.ring.icc.planner.AlarmMath
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Max readable width for planner screens on tablets / landscape. */
val PlannerMaxWidth = 600.dp

/** Centers content and caps it at [PlannerMaxWidth]. */
@Composable
fun PlannerScreenFrame(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = PlannerMaxWidth).fillMaxSize(), content = content)
    }
}

/** 16dp rounded card with a 1dp hairline border (monochrome design language). */
@Composable
fun PlannerCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    color: Color = MaterialTheme.colorScheme.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Tokens.Radius2xl)
    Column(
        modifier
            .clip(shape)
            .background(color)
            .border(1.dp, LocalExtraColors.current.border, shape)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, onClick = onClick) else Modifier),
        content = content,
    )
}

@Composable
fun PlannerPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val bg = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val fg = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier
            .heightIn(min = Tokens.ButtonHeight)
            .clip(CircleShape)
            .background(if (enabled) bg else bg.copy(alpha = 0.4f))
            .then(if (primary) Modifier else Modifier.border(1.dp, LocalExtraColors.current.border, CircleShape))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Tokens.SpaceXl, vertical = Tokens.SpaceMd),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Tokens.SpaceSm))
        }
        Text(text, color = if (enabled) fg else fg.copy(alpha = 0.6f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Small selectable pill (filters, list switcher, snooze lengths). Keeps a 48dp touch target. */
@Composable
fun PlannerChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .heightIn(min = Tokens.TouchTarget)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .clip(CircleShape)
                .background(if (selected) colors.primary else colors.surface)
                .border(1.dp, if (selected) colors.primary else LocalExtraColors.current.border, CircleShape)
                .padding(horizontal = Tokens.SpaceLg, vertical = Tokens.SpaceSm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(16.dp), tint = if (selected) colors.onPrimary else colors.onSurface)
                Spacer(Modifier.width(Tokens.SpaceXs))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) colors.onPrimary else colors.onSurface, maxLines = 1)
        }
    }
}

@Composable
fun PlannerSectionTitle(text: String, modifier: Modifier = Modifier, color: Color = LocalExtraColors.current.inkSecondary) {
    Text(
        text,
        modifier = modifier.padding(top = Tokens.SpaceLg, bottom = Tokens.SpaceSm, start = Tokens.SpaceXs),
        style = MaterialTheme.typography.labelLarge,
        color = color,
    )
}

/** Monochrome switch with an accessible label. */
@Composable
fun PlannerSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, description: String, modifier: Modifier = Modifier) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier.semantics { contentDescription = description },
        colors = SwitchDefaults.colors(
            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
            checkedTrackColor = MaterialTheme.colorScheme.primary,
            uncheckedThumbColor = LocalExtraColors.current.inkSecondary,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
            uncheckedBorderColor = LocalExtraColors.current.border,
        ),
    )
}

/** Full-width row with a title/subtitle and a switch; the whole row toggles. */
@Composable
fun PlannerSwitchRow(title: String, subtitle: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.TouchTarget)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = Tokens.SpaceXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.inkSecondary)
        }
        Spacer(Modifier.width(Tokens.SpaceSm))
        PlannerSwitch(checked = checked, onCheckedChange = null, description = title)
    }
}

/** Icon + title + value row (settings style). */
@Composable
fun PlannerSettingRow(icon: ImageVector, title: String, value: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Tokens.SpaceLg, vertical = Tokens.SpaceSm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(Tokens.SpaceMd))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (value != null) Text(value, style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.inkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Mon..Sun circular day toggles; shrinks to fit 320dp screens. */
@Composable
fun PlannerDayChips(mask: Int, onMaskChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Tokens.SpaceXs)) {
        DayOfWeek.entries.forEach { day ->
            val bit = AlarmMath.dayBit(day)
            val on = mask and bit != 0
            val full = day.getDisplayName(TextStyle.FULL, Locale.getDefault())
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = Tokens.TouchTarget)
                    .toggleable(value = on, role = Role.Checkbox) { onMaskChange(if (it) mask or bit else mask and bit.inv()) }
                    .semantics { contentDescription = full },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .sizeIn(maxWidth = 44.dp, maxHeight = 44.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(CircleShape)
                        .background(if (on) colors.primary else colors.surface)
                        .border(1.dp, if (on) colors.primary else LocalExtraColors.current.border, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        day.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                        color = if (on) colors.onPrimary else colors.onSurface,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
fun PlannerEmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(Tokens.Space2xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Tokens.SpaceMd),
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, modifier = Modifier.size(32.dp)) }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = LocalExtraColors.current.inkSecondary, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) PlannerPillButton(actionLabel, onAction)
    }
}

/** Warning notice with one action (used by the reliability card). */
@Composable
fun PlannerNotice(title: String, body: String, actionLabel: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = Tokens.SpaceSm), verticalAlignment = Alignment.Top) {
        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = LocalExtraColors.current.warning, modifier = Modifier.padding(top = 2.dp).size(20.dp))
        Spacer(Modifier.width(Tokens.SpaceMd))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Tokens.SpaceXs)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = LocalExtraColors.current.inkSecondary)
            PlannerPillButton(actionLabel, onAction, primary = false)
        }
    }
}

/** Material 3 time picker (dial with keyboard toggle) honoring the system 12/24-hour setting. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannerTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit,
) {
    val context = LocalContext.current
    val state = rememberTimePickerState(initialHour, initialMinute, DateFormat.is24HourFormat(context))
    var keyboard by rememberSaveable { mutableStateOf(false) }
    val colors = TimePickerDefaults.colors(
        clockDialColor = MaterialTheme.colorScheme.surfaceVariant,
        selectorColor = MaterialTheme.colorScheme.primary,
        periodSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary,
        periodSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
        periodSelectorBorderColor = LocalExtraColors.current.border,
        timeSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary,
        timeSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
        timeSelectorUnselectedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    )
    BasicAlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(Tokens.SpaceSm).widthIn(max = 400.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, LocalExtraColors.current.border),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(Tokens.SpaceXl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = LocalExtraColors.current.inkSecondary, modifier = Modifier.fillMaxWidth().padding(bottom = Tokens.SpaceLg))
                if (keyboard) TimeInput(state = state, colors = colors) else TimePicker(state = state, colors = colors)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { keyboard = !keyboard }) {
                        Icon(
                            if (keyboard) Icons.Outlined.Schedule else Icons.Outlined.Keyboard,
                            contentDescription = stringResource(if (keyboard) R.string.time_switch_to_dial else R.string.time_switch_to_keyboard),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                    TextButton(onClick = { onConfirm(state.hour, state.minute) }) { Text(stringResource(R.string.action_ok), fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

/** Platform date picker: fits 320dp screens, unlike the fixed-width Material 3 date picker. */
fun showPlannerDatePicker(context: Context, initial: LocalDate, onPicked: (LocalDate) -> Unit) {
    DatePickerDialog(context, { _, y, m, d -> onPicked(LocalDate.of(y, m + 1, d)) }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
}

// ------------------------------------------------------------------ formatting helpers

fun plannerIs24h(context: Context): Boolean = DateFormat.is24HourFormat(context)

/** ("7:05", "AM") in 12h, ("07:05", null) in 24h. */
fun plannerClockParts(hour: Int, minute: Int, is24h: Boolean): Pair<String, String?> {
    if (is24h) return String.format(Locale.getDefault(), "%02d:%02d", hour, minute) to null
    val h = if (hour % 12 == 0) 12 else hour % 12
    val period = java.text.DateFormatSymbols.getInstance(Locale.getDefault()).amPmStrings[if (hour < 12) 0 else 1]
    return String.format(Locale.getDefault(), "%d:%02d", h, minute) to period
}

fun plannerClockText(hour: Int, minute: Int, is24h: Boolean): String =
    plannerClockParts(hour, minute, is24h).let { (t, p) -> if (p == null) t else "$t $p" }

/** "Every day", "Weekdays", "Weekends", "Once" or "Mon, Wed, Fri". */
fun plannerRepeatText(context: Context, mask: Int): String = when (mask and AlarmMath.EVERY_DAY) {
    0 -> context.getString(R.string.repeat_once)
    AlarmMath.EVERY_DAY -> context.getString(R.string.repeat_every_day)
    AlarmMath.WEEKDAYS -> context.getString(R.string.repeat_weekdays)
    AlarmMath.WEEKEND -> context.getString(R.string.repeat_weekends)
    else -> AlarmMath.days(mask).joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
}

/** "7 hr 20 min", "2 days 3 hr", "less than 1 min". */
fun plannerDurationText(context: Context, nowMs: Long, atMs: Long): String {
    val (d, h, m) = AlarmMath.untilParts(nowMs, atMs)
    val parts = buildList {
        if (d > 0) add(context.resources.getQuantityString(R.plurals.duration_days, d, d))
        if (h > 0) add(context.getString(R.string.duration_hours, h))
        if (m > 0 && d == 0) add(context.getString(R.string.duration_minutes, m))
    }
    return if (parts.isEmpty()) context.getString(R.string.duration_less_than_minute) else parts.joinToString(" ")
}

/** "Today", "Tomorrow", "Yesterday", "Mon, 14 Dec" (with year when not this year). */
fun plannerDateText(context: Context, date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
    today -> context.getString(R.string.date_today)
    today.plusDays(1) -> context.getString(R.string.date_tomorrow)
    today.minusDays(1) -> context.getString(R.string.date_yesterday)
    else -> {
        val pattern = if (date.year == today.year) "EEE, d MMM" else "EEE, d MMM yyyy"
        val best = DateFormat.getBestDateTimePattern(Locale.getDefault(), pattern.replace(",", ""))
        date.format(java.time.format.DateTimeFormatter.ofPattern(best, Locale.getDefault()))
    }
}

