package com.nphil.marquee.ui.discover

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nphil.marquee.R
import com.nphil.marquee.container
import com.nphil.marquee.core.DiscoverCatalogue
import com.nphil.marquee.core.DiscoverChoice
import com.nphil.marquee.core.DiscoverTheme
import com.nphil.marquee.core.RatingChoice
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.StreamingChoice
import com.nphil.marquee.core.YearRange
import com.nphil.marquee.discover.FinderModel
import com.nphil.marquee.discover.FinderPlace
import com.nphil.marquee.discover.TitleCount
import com.nphil.marquee.ui.components.TextAction
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent
import java.time.Year

/** The pages of Refine: its rows, and the choices behind each. */
internal enum class RefinePage(val title: String) {
	Main("Refine"),
	Genre("Genre"),
	Years("Years"),
	Themes("Themes"),
	Rating("Rating"),
	Language("Language"),
	Length("Length"),
	Streaming("Streaming on"),
	Country("Country"),
}

/** The scrolling column Refine stands in where nothing around it scrolls. */
@Composable
internal fun RefineScroll(state: ScrollState, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
	Column(modifier.fillMaxWidth().verticalScroll(state).padding(bottom = Space.s4), content = content)
}

/**
 * Refine: rows that say what is chosen, each opening its choices in the same place. Every choice counts at once and
 * the titles behind follow. [list] sizes the pages too long to lay out whole.
 */
@Composable
internal fun RefineContent(finder: FinderModel, page: RefinePage, onPage: (RefinePage) -> Unit, list: Modifier) {
	val choice by finder.choice.collectAsStateWithLifecycle()
	val catalogue by finder.catalogue.collectAsStateWithLifecycle()
	val offered = catalogue ?: return
	RefineHeader(finder, choice, page) { onPage(if (page == RefinePage.Country) RefinePage.Streaming else RefinePage.Main) }
	when (page) {
		RefinePage.Main -> MainRows(finder, choice, onPage)
		RefinePage.Genre -> GenrePage(finder, choice, offered)
		RefinePage.Years -> YearsPage(finder, choice, offered)
		RefinePage.Themes -> ThemesPage(finder, choice, offered)
		RefinePage.Rating -> RatingPage(finder, choice, offered)
		RefinePage.Length -> Choices {
			PickChip("Any", choice.length == null) { finder.change { it.copy(length = null) } }
			for (length in offered.lengths) {
				PickChip(length.title, choice.length?.id == length.id) { finder.change { it.copy(length = length) } }
			}
		}
		RefinePage.Language -> LanguagePage(finder, choice, list)
		RefinePage.Streaming -> StreamingPage(finder, choice, list) { onPage(RefinePage.Country) }
		RefinePage.Country -> CountryPage(finder, list) { onPage(RefinePage.Streaming) }
	}
}

@Composable
private fun RefineHeader(finder: FinderModel, choice: DiscoverChoice, page: RefinePage, onBack: () -> Unit) {
	val found by finder.found.collectAsStateWithLifecycle()
	val seerr by finder.seerr.collectAsStateWithLifecycle()
	val active = finder.chips(choice).isNotEmpty()
	val total = found.total(finder.place == FinderPlace.Discover, seerr)
	var last by remember { mutableStateOf<TitleCount?>(null) }
	if (total != null) last = total
	Row(
		modifier = Modifier.fillMaxWidth().heightIn(min = Size.rowMin).padding(start = if (page == RefinePage.Main) Space.inset else Space.s1, end = Space.s1),
		verticalAlignment = Alignment.CenterVertically,
	) {
		if (page != RefinePage.Main) {
			IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back to Refine") }
		}
		Column(Modifier.weight(1f)) {
			Text(page.title, style = MaterialTheme.typography.titleMedium, color = lucent.ink, modifier = Modifier.semantics { heading() })
			Text(
				last?.takeIf { finder.showsResults(choice) }?.let(::titles) ?: if (finder.showsResults(choice)) "Counting…" else "Nothing picked",
				style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
				color = lucent.ink2,
			)
		}
		if (active) TextAction("Clear all", finder::clear)
	}
}

@Composable
private fun MainRows(finder: FinderModel, choice: DiscoverChoice, onPage: (RefinePage) -> Unit) {
	val seerr by finder.seerr.collectAsStateWithLifecycle()
	if (finder.place.kind == null) {
		SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = Space.inset).padding(bottom = Space.s2)) {
			SeerrKind.entries.forEachIndexed { index, kind ->
				SegmentedButton(
					selected = choice.kind == kind,
					onClick = { finder.choose(kind) },
					shape = SegmentedButtonDefaults.itemShape(index, SeerrKind.entries.size),
					modifier = Modifier.heightIn(min = Size.target),
					icon = {},
				) { Text(kind.plural, maxLines = 1, overflow = TextOverflow.Ellipsis) }
			}
		}
	}
	RefineRow(RefinePage.Genre, listed(choice.genres.map { it.title } + listOfNotNull(choice.libraryGenre?.title)), onPage)
	RefineRow(RefinePage.Years, choice.years?.title(), onPage)
	if (seerr) RefineRow(RefinePage.Themes, listed(choice.themes.map { it.name }), onPage)
	RefineRow(RefinePage.Rating, listed(choice.ratings.map { "${it.sourceTitle} ${it.title}" }), onPage)
	if (seerr) RefineRow(RefinePage.Language, choice.language?.name, onPage)
	if (choice.kind == SeerrKind.Movie) RefineRow(RefinePage.Length, choice.length?.title, onPage)
	if (seerr) RefineRow(RefinePage.Streaming, choice.streaming?.name, onPage)
	RefineSwitch("Hide watched", choice.hideWatched) { on -> finder.change { it.copy(hideWatched = on) } }
	if (seerr) {
		RefineSwitch("Not out yet", choice.upcoming) { on -> finder.change { it.copy(upcoming = on) } }
		if (choice.kind == SeerrKind.Movie) {
			val container = LocalContext.current.container
			val real by container.seerr.realFilmsOnly.collectAsStateWithLifecycle()
			RefineSwitch("Real films only", real, "No shorts, TV movies or barely rated films", container.seerr::setRealFilmsOnly)
		}
	} else {
		Note("Themes, languages and streaming services come with Seerr, under Settings › Integrations.")
	}
}

private fun listed(names: List<String>): String? = names.joinToString(", ").ifEmpty { null }

@Composable
private fun RefineRow(page: RefinePage, value: String?, onPage: (RefinePage) -> Unit) {
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.clickable(role = Role.Button) { onPage(page) }
			.heightIn(min = Size.target)
			.padding(start = Space.inset, end = Space.s3, top = Space.s1, bottom = Space.s1)
			.testTag("refine.${page.title}"),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s2),
	) {
		Text(page.title, style = MaterialTheme.typography.bodyLarge, color = lucent.ink, modifier = Modifier.weight(1f))
		Text(
			value ?: "Any",
			style = MaterialTheme.typography.bodyMedium,
			color = if (value == null) lucent.ink2 else lucent.accentText,
			textAlign = TextAlign.End,
			maxLines = 2,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.widthIn(max = 180.dp),
		)
		Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = lucent.ink3, modifier = Modifier.size(20.dp))
	}
}

@Composable
private fun RefineSwitch(title: String, on: Boolean, note: String? = null, onChange: (Boolean) -> Unit) {
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.toggleable(on, role = Role.Switch, onValueChange = onChange)
			.heightIn(min = Size.rowMin)
			.padding(horizontal = Space.inset, vertical = Space.s1)
			.testTag("refine.$title"),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s3),
	) {
		Column(Modifier.weight(1f)) {
			Text(title, style = MaterialTheme.typography.bodyLarge, color = lucent.ink)
			if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = lucent.ink2)
		}
		Switch(checked = on, onCheckedChange = null)
	}
}

@Composable
private fun Note(text: String) {
	Text(
		text,
		style = MaterialTheme.typography.bodySmall,
		color = lucent.ink2,
		modifier = Modifier.padding(horizontal = Space.inset, vertical = Space.s2),
	)
}

/** Choices that fit are chips that wrap. */
@Composable
private fun Choices(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
	FlowRow(
		modifier = modifier.fillMaxWidth().padding(horizontal = Space.inset),
		horizontalArrangement = Arrangement.spacedBy(Space.s2),
	) { content() }
}

@Composable
private fun Heading(text: String) {
	Text(
		text,
		style = MaterialTheme.typography.labelLarge,
		color = lucent.ink2,
		modifier = Modifier.padding(start = Space.inset, end = Space.inset, top = Space.s3).semantics { heading() },
	)
}

@Composable
private fun PickChip(title: String, chosen: Boolean, onClick: () -> Unit) {
	FilterChip(selected = chosen, onClick = onClick, label = { Text(title) })
}

@Composable
private fun GenrePage(finder: FinderModel, choice: DiscoverChoice, catalogue: DiscoverCatalogue) {
	val library by finder.libraryGenres.collectAsStateWithLifecycle()
	val seerr by finder.seerr.collectAsStateWithLifecycle()
	val offered = catalogue.genres(choice.kind)
	val named = remember(library) { library.map { DiscoverChoice.LibraryGenre(it.key, it.title) } }
	Choices {
		for (genre in offered) {
			PickChip(genre.title, choice.holds(genre)) { finder.change { it.togglingGenre(genre, offered, named, alone = !seerr) } }
		}
	}
	val own = remember(named, offered) { named.filter { genre -> offered.none { it.title.equals(genre.title, ignoreCase = true) } } }
	if (own.isNotEmpty()) {
		Heading("Only in this library")
		Choices {
			for (genre in own) {
				val chosen = choice.libraryGenre?.key == genre.key
				PickChip(genre.title, chosen) { finder.change { it.copy(libraryGenre = if (chosen) null else genre) } }
			}
		}
	}
}

@Composable
private fun YearsPage(finder: FinderModel, choice: DiscoverChoice, catalogue: DiscoverCatalogue) {
	val quick = remember(catalogue) {
		listOf("This year" to catalogue.thisYear, "Last 5 years" to catalogue.lastFiveYears) +
			(2020 downTo 1960 step 10).map { "${it}s" to YearRange.decade(it) } + ("Older" to YearRange(to = 1959))
	}
	val set = { years: YearRange? -> finder.change { it.copy(years = years) } }
	Choices {
		PickChip("Any", choice.years == null) { set(null) }
		for ((title, years) in quick) PickChip(title, choice.years == years) { set(if (choice.years == years) null else years) }
	}
	Row(
		modifier = Modifier.fillMaxWidth().padding(horizontal = Space.inset, vertical = Space.s3),
		horizontalArrangement = Arrangement.spacedBy(Space.s3),
	) {
		YearField("From", choice.years?.from, Modifier.weight(1f)) { from ->
			set(yearRange(from, choice.years?.to?.takeIf { from == null || it >= from }))
		}
		YearField("To", choice.years?.to, Modifier.weight(1f)) { to ->
			set(yearRange(choice.years?.from?.takeIf { to == null || it <= to }, to))
		}
	}
}

private fun yearRange(from: Int?, to: Int?): YearRange? = if (from == null && to == null) null else YearRange(from, to)

/** A year typed in full counts; until then the range stays as it was. */
@Composable
private fun YearField(label: String, year: Int?, modifier: Modifier, onYear: (Int?) -> Unit) {
	var text by rememberSaveable(year) { mutableStateOf(year?.toString().orEmpty()) }
	OutlinedTextField(
		value = text,
		onValueChange = { typed ->
			text = typed.filter(Char::isDigit).take(4)
			if (text.isEmpty()) onYear(null) else text.toIntOrNull()?.takeIf { it in 1880..Year.now().value + 10 }?.let(onYear)
		},
		modifier = modifier,
		label = { Text(label) },
		singleLine = true,
		keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
	)
}

@Composable
private fun ThemesPage(finder: FinderModel, choice: DiscoverChoice, catalogue: DiscoverCatalogue) {
	var text by rememberSaveable { mutableStateOf("") }
	val found by finder.themes.collectAsStateWithLifecycle()
	OutlinedTextField(
		value = text,
		onValueChange = {
			text = it
			finder.findThemes(it)
		},
		modifier = Modifier.fillMaxWidth().padding(horizontal = Space.inset).testTag("refine.themes.search"),
		placeholder = { Text("Search all themes") },
		leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
		trailingIcon = if (text.isEmpty()) null else {
			{
				IconButton(onClick = { text = ""; finder.findThemes("") }) {
					Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear")
				}
			}
		},
		singleLine = true,
	)
	// A theme found by typing is in no family, so a picked one keeps a place of its own.
	ThemeChips(finder, choice, choice.themes.filterNot { it.catalogued })
	if (text.isBlank()) {
		for (family in catalogue.themes) {
			Heading(family.title)
			ThemeChips(finder, choice, family.themes)
		}
		return
	}
	when (val themes = found) {
		null -> CircularProgressIndicator(Modifier.padding(Space.inset).size(24.dp), strokeWidth = 2.dp)
		else -> if (themes.isEmpty()) Note("No theme called “${text.trim()}”.") else ThemeChips(finder, choice, themes)
	}
}

@Composable
private fun ThemeChips(finder: FinderModel, choice: DiscoverChoice, themes: List<DiscoverTheme>) {
	if (themes.isEmpty()) return
	Choices {
		for (theme in themes) PickChip(theme.name, choice.themes.any { it.id == theme.id }) { finder.change { it.toggling(theme) } }
	}
}

@Composable
private fun RatingPage(finder: FinderModel, choice: DiscoverChoice, catalogue: DiscoverCatalogue) {
	val sources = catalogue.ratings(choice.kind)
	for (source in sources) {
		Heading(source.title)
		Choices {
			val held = choice.ratings.firstOrNull { it.source == source.source }
			PickChip("Any", held == null) { finder.change { it.without(DiscoverChoice.Part.Rating(source.source)) } }
			for (option in source.choices) {
				PickChip(option.title, held?.minimum == option.minimum) {
					finder.change { it.toggling(RatingChoice(source.source, source.title, option.minimum, option.title)) }
				}
			}
		}
	}
	if (choice.kind == SeerrKind.Movie && sources.none { it.source == "imdb" }) {
		Note("IMDb, critics and audience scores come with MDBList, under Settings › Integrations.")
	}
}

/** One choice of a long list. */
@Composable
private fun ListChoice(title: String, chosen: Boolean, onClick: () -> Unit) {
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.selectable(chosen, role = Role.RadioButton, onClick = onClick)
			.heightIn(min = Size.target)
			.padding(horizontal = Space.inset, vertical = Space.s1),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Text(title, style = MaterialTheme.typography.bodyLarge, color = lucent.ink, modifier = Modifier.weight(1f))
		if (chosen) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = lucent.accentText)
	}
}

private fun LazyListScope.loading() = item(key = "loading") {
	CircularProgressIndicator(Modifier.padding(Space.inset).size(24.dp), strokeWidth = 2.dp)
}

/** Shown first; the others follow by name. */
private val COMMON_LANGUAGES = listOf("en", "nl", "fr", "de", "es", "it", "da", "sv", "no", "ja", "ko", "zh", "hi")

@Composable
private fun LanguagePage(finder: FinderModel, choice: DiscoverChoice, modifier: Modifier) {
	LaunchedEffect(finder) { finder.loadLanguages() }
	val options by finder.options.collectAsStateWithLifecycle()
	val languages = remember(options.languages) { options.languages.sortedBy { COMMON_LANGUAGES.indexOf(it.code).takeIf { at -> at >= 0 } ?: COMMON_LANGUAGES.size } }
	LazyColumn(modifier) {
		item(key = "any") { ListChoice("Any", choice.language == null) { finder.change { it.copy(language = null) } } }
		if (languages.isEmpty()) loading()
		items(languages, key = { it.code }) { language ->
			ListChoice(language.name, choice.language?.code == language.code) { finder.change { it.copy(language = language) } }
		}
	}
}

@Composable
private fun StreamingPage(finder: FinderModel, choice: DiscoverChoice, modifier: Modifier, onCountry: () -> Unit) {
	LaunchedEffect(finder, choice.kind) { finder.loadStreaming() }
	val options by finder.options.collectAsStateWithLifecycle()
	LazyColumn(modifier) {
		item(key = "country") {
			Row(
				modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onCountry).heightIn(min = Size.target).padding(horizontal = Space.inset),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(Space.s2),
			) {
				Text("Country", style = MaterialTheme.typography.bodyLarge, color = lucent.ink, modifier = Modifier.weight(1f))
				Text(
					options.regions.firstOrNull { it.code == options.region }?.name ?: options.region,
					style = MaterialTheme.typography.bodyMedium,
					color = lucent.ink2,
				)
				Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = lucent.ink3, modifier = Modifier.size(20.dp))
			}
			HorizontalDivider(color = lucent.edge)
		}
		item(key = "any") { ListChoice("Any", choice.streaming == null) { finder.change { it.copy(streaming = null) } } }
		val providers = options.providers
		when {
			options.failed -> item(key = "failed") {
				Row(Modifier.fillMaxWidth().padding(start = Space.inset), verticalAlignment = Alignment.CenterVertically) {
					Text("The services didn't load.", style = MaterialTheme.typography.bodyMedium, color = lucent.ink2, modifier = Modifier.weight(1f))
					TextAction("Retry", finder::loadProviders)
				}
			}
			providers == null -> loading()
			else -> items(providers, key = { it.id }) { provider ->
				ListChoice(provider.name, choice.streaming?.provider == provider.id) {
					finder.change { it.copy(streaming = StreamingChoice(provider.id, provider.name, options.region)) }
				}
			}
		}
	}
}

@Composable
private fun CountryPage(finder: FinderModel, modifier: Modifier, onChosen: () -> Unit) {
	val options by finder.options.collectAsStateWithLifecycle()
	LazyColumn(modifier) {
		items(options.regions, key = { it.code }) { region ->
			ListChoice(region.name, region.code == options.region) {
				finder.chooseRegion(region.code)
				onChosen()
			}
		}
	}
}
