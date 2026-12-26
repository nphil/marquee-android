package com.nphil.marquee.ui.detail

import android.content.Context
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nphil.marquee.R
import com.nphil.marquee.core.RequestReport
import com.nphil.marquee.core.RequestReport.Step
import com.nphil.marquee.core.RequestState
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrStatus
import com.nphil.marquee.ui.components.ErrorLine
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent
import java.util.Calendar

internal const val StatusTag = "title.status"
internal const val DetailsTag = "title.details"
internal const val AnotherCopyTag = "title.anotherCopy"

private const val OPEN_MS = 220
private const val CLOSE_MS = 180
private const val WORDS_MS = 120

/** Text this much larger than the default no longer fits side by side. */
private const val LARGE_TEXT = 1.3f

/** How the device writes a request's times. */
@Composable
internal fun rememberTitleClock(): TitleClock {
	val context = LocalContext.current
	val configuration = LocalConfiguration.current
	return remember(context, configuration) {
		TitleClock(
			moment = { if (isToday(it)) context.time(it) else context.date(it) },
			exact = { "${if (isToday(it)) "Today" else context.date(it)} ${context.time(it)}" },
			day = { DateUtils.formatDateTime(context, it.millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR) },
		)
	}
}

private val Double.millis: Long get() = (this * 1000).toLong()

private fun isToday(seconds: Double) = DateUtils.isToday(seconds.millis)

private fun Context.time(seconds: Double) = DateUtils.formatDateTime(this, seconds.millis, DateUtils.FORMAT_SHOW_TIME)

private fun Context.date(seconds: Double): String {
	val thisYear = Calendar.getInstance().get(Calendar.YEAR)
	val year = Calendar.getInstance().apply { timeInMillis = seconds.millis }.get(Calendar.YEAR)
	val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
	return DateUtils.formatDateTime(this, seconds.millis, flags or if (year == thisYear) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR)
}

/** The main button of a title on its way: how it stands, filled as far as it has come; a tap opens the details under it. */
@Composable
internal fun StatusButton(report: RequestReport, open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
	val face = TitleWords.face(report)
	val fraction by animateFloatAsState(TitleWords.fill(report) ?: 0f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "fill")
	val turn by animateFloatAsState(if (open) 180f else 0f, tween(if (open) OPEN_MS else CLOSE_MS), label = "chevron")
	val fill = lucent.accent.copy(alpha = 0.35f)
	val percent = TitleWords.fill(report)?.let { "${(it * 100).toInt()} percent" }
	Row(
		modifier = modifier
			.testTag(StatusTag)
			.heightIn(min = Size.target)
			.clip(CircleShape)
			.background(lucent.glassRaised)
			.drawBehind { drawRect(fill, size = size.copy(width = size.width * fraction)) }
			.clickable(role = Role.Button, onClickLabel = if (open) "Hide details" else "Show details", onClick = onToggle)
			.semantics(mergeDescendants = true) { if (percent != null) stateDescription = percent },
		verticalAlignment = Alignment.CenterVertically,
	) {
		Crossfade(face, Modifier.weight(1f), animationSpec = tween(WORDS_MS), label = "words") { shown ->
			Row(
				Modifier.fillMaxWidth().padding(start = Space.s4, end = Space.s2),
				horizontalArrangement = Arrangement.Center,
				verticalAlignment = Alignment.CenterVertically,
			) {
				Icon(
					painterResource(shown.icon), contentDescription = null, modifier = Modifier.size(20.dp),
					tint = if (shown == StatusFace.Problem) lucent.warning else lucent.ink,
				)
				Spacer(Modifier.width(Space.s2))
				Text(shown.words, style = MaterialTheme.typography.labelLarge, color = lucent.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		Box(Modifier.width(1.dp).height(Space.s6).background(lucent.ink3.copy(alpha = 0.4f)))
		Icon(
			painterResource(R.drawable.ic_expand_more), contentDescription = null, tint = lucent.ink,
			modifier = Modifier.padding(horizontal = Space.s3).size(20.dp).graphicsLayer { rotationZ = turn },
		)
	}
}

/** Under the button: one line while it is closed, the whole story while it is open. */
@Composable
internal fun StatusDetails(
	report: RequestReport,
	status: SeerrStatus?,
	searches: Boolean,
	open: Boolean,
	sending: Boolean,
	width: Dp,
	onAnotherCopy: () -> Unit,
) {
	Column {
		AnimatedVisibility(!open, enter = fadeIn(tween(OPEN_MS)) + expandVertically(tween(OPEN_MS)), exit = fadeOut(tween(CLOSE_MS)) + shrinkVertically(tween(CLOSE_MS))) {
			Text(
				TitleWords.line(report, searches),
				style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
				color = lucent.ink2,
				modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
			)
		}
		AnimatedVisibility(open, enter = fadeIn(tween(OPEN_MS)) + expandVertically(tween(OPEN_MS)), exit = fadeOut(tween(CLOSE_MS)) + shrinkVertically(tween(CLOSE_MS))) {
			DetailsCard(report, status, searches, sending, width, onAnotherCopy)
		}
	}
}

@Composable
private fun DetailsCard(report: RequestReport, status: SeerrStatus?, searches: Boolean, sending: Boolean, width: Dp, onAnotherCopy: () -> Unit) {
	val clock = rememberTitleClock()
	val steps = remember(report, status, clock) { TitleWords.steps(report, status, clock) }
	val figures = remember(report, clock) { TitleWords.figures(report, clock) }
	Column(
		Modifier.testTag(DetailsTag).fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(lucent.glassRaised).padding(Space.s4),
		verticalArrangement = Arrangement.spacedBy(Space.s3),
	) {
		if (report.unreachable != null) ErrorLine(TitleWords.line(report, searches))
		when (report.state) {
			RequestState.NeedsAttention -> {
				Headline(
					TitleWords.line(report.copy(unreachable = null), searches),
					report.reason?.let { "${report.app ?: if (report.kind == SeerrKind.Movie) "Radarr" else "Sonarr"} says: $it" },
				)
				if (report.problem != null) {
					FilledTonalButton(onClick = onAnotherCopy, enabled = !sending, modifier = Modifier.testTag(AnotherCopyTag).heightIn(min = Size.target)) {
						Text("Look for another copy", style = MaterialTheme.typography.labelLarge)
					}
				}
			}
			RequestState.WaitingForRelease -> Headline("Waiting for a release", "No copy exists yet. It downloads by itself when one does.")
			else -> Unit
		}
		steps.forEach { StepLine(it) }
		if (figures.isNotEmpty()) {
			HorizontalDivider(color = lucent.edge)
			Figures(figures, width)
			if (report.download != null) Text(TitleWords.source(report), style = MaterialTheme.typography.bodySmall, color = lucent.ink2)
		}
	}
}

@Composable
private fun Headline(text: String, detail: String?) {
	Column(verticalArrangement = Arrangement.spacedBy(Space.s1)) {
		Text(text, style = MaterialTheme.typography.titleMedium, color = lucent.ink)
		if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = lucent.ink2)
	}
}

@Composable
private fun StepLine(step: StepRow) {
	val spoken = when (step.state) {
		Step.State.Done -> "Done"
		Step.State.Now -> "Now"
		Step.State.Ahead -> "Still to come"
		Step.State.Failed -> "Stopped here"
	}
	Row(
		Modifier.fillMaxWidth().semantics(mergeDescendants = true) { stateDescription = spoken },
		horizontalArrangement = Arrangement.spacedBy(Space.s3),
	) {
		Box(Modifier.height(with(LocalDensity.current) { MaterialTheme.typography.bodyLarge.lineHeight.toDp() }).width(20.dp), contentAlignment = Alignment.Center) {
			when (step.state) {
				Step.State.Done -> Mark(R.drawable.ic_check, lucent.positive)
				Step.State.Now -> Mark(R.drawable.ic_radio_button_checked, lucent.accentText)
				Step.State.Ahead -> Mark(R.drawable.ic_radio_button_unchecked, lucent.ink3)
				Step.State.Failed -> Mark(R.drawable.ic_error, lucent.danger)
			}
		}
		Text(
			step.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f),
			color = if (step.state == Step.State.Ahead) lucent.ink2 else lucent.ink,
		)
		if (step.fact != null) {
			Text(
				step.fact, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = lucent.ink2,
				textAlign = TextAlign.End, modifier = Modifier.align(Alignment.CenterVertically),
			)
		}
	}
}

@Composable
private fun Mark(@DrawableRes icon: Int, tint: Color) =
	Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))

/** Side by side where they fit, in pairs on a phone, one by one with the largest text. */
@Composable
private fun Figures(figures: List<Figure>, width: Dp) {
	val scale = LocalDensity.current.fontScale
	val columns = if (scale > LARGE_TEXT) 1 else minOf(figures.size, if (width / scale >= FourAcross) 4 else 2)
	Column(verticalArrangement = Arrangement.spacedBy(Space.s3)) {
		figures.chunked(columns).forEach { row ->
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
				row.forEach { figure ->
					Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
						Text(
							figure.value, color = lucent.ink, fontWeight = FontWeight.SemiBold,
							style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
						)
						Text(figure.label, style = MaterialTheme.typography.bodySmall, color = lucent.ink2)
					}
				}
				repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
			}
		}
	}
}

/** The narrowest card whose four figures fit in one row. */
private val FourAcross = 340.dp
