package com.nphil.marquee.ui.search

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import com.nphil.marquee.R
import com.nphil.marquee.ui.components.BackArrow
import com.nphil.marquee.ui.theme.lucent

/** The search field in the place of a page's title. The keyboard is up as it opens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchTopBar(text: String, placeholder: String, onText: (String) -> Unit, onBack: () -> Unit, onSubmit: () -> Unit = {}) {
	val focus = LocalFocusManager.current
	val requester = remember { FocusRequester() }
	// Coming back from a title leaves the results in view, without the keyboard over them.
	var opened by rememberSaveable { mutableStateOf(false) }
	LaunchedEffect(Unit) {
		if (!opened && text.isEmpty()) requester.requestFocus()
		opened = true
	}
	TopAppBar(
		title = {
			TextField(
				value = text,
				onValueChange = onText,
				modifier = Modifier.fillMaxWidth().focusRequester(requester).testTag("search.field"),
				textStyle = MaterialTheme.typography.bodyLarge,
				placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
				trailingIcon = if (text.isEmpty()) null else {
					{
						IconButton(onClick = { onText("") }) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear search") }
					}
				},
				singleLine = true,
				shape = CircleShape,
				colors = TextFieldDefaults.colors(
					focusedContainerColor = Color.Transparent,
					unfocusedContainerColor = Color.Transparent,
					focusedIndicatorColor = Color.Transparent,
					unfocusedIndicatorColor = Color.Transparent,
				),
				keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
				keyboardActions = KeyboardActions(onSearch = {
					onSubmit()
					focus.clearFocus()
				}),
			)
		},
		navigationIcon = { BackArrow(onBack) },
		colors = TopAppBarDefaults.topAppBarColors(containerColor = lucent.canvas, scrolledContainerColor = lucent.canvas),
	)
}
