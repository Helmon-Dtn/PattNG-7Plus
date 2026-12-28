package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R

@Composable
fun FormTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    placeholder: String? = null,
    maxLines: Int = 5,
    isError: Boolean = false,
    supportingText: String? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            isError = isError,
            supportingText = supportingText?.let { { Text(it) } },
            trailingIcon = trailingIcon,
            visualTransformation = visualTransformation,
            singleLine = false,
            maxLines = maxLines,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                cursorColor = MaterialTheme.colorScheme.secondary,
                selectionColors = TextSelectionColors(
                    handleColor = MaterialTheme.colorScheme.secondary,
                    backgroundColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                )
            ),
            modifier = Modifier
                .fillMaxWidth()
                .then(LocalEditorFocus.current?.target() ?: Modifier)
        )
    }
}

@Composable
fun FormDropdownField(
    label: String,
    value: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    editable: Boolean = false,
    enabled: Boolean = true,
    placeholder: String? = null,
    supportingText: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    defaultOption: String? = null,
    /** Adds the name the field holds to the list, from the + beside the arrow; null for no +. */
    onAddCurrent: (() -> Unit)? = null,
    onRemoveOption: ((String) -> Unit)? = null,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    // The arrow shows the full registered list; a typed filter keeps what it matches. The menu
    // renders whichever list opened it, both filled from the same options (PattNG-7Plus).
    var menuShowsAll by rememberSaveable { mutableStateOf(false) }
    val menuScrollState = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val trimmed = value.trim()
    val visibleOptions = remember(value, options, editable) {
        if (editable) filterDropdownOptions(options, value) else options
    }
    // The + is on only for a name that is typed and that the list does not keep yet.
    val canAdd = onAddCurrent != null && trimmed.isNotEmpty() && trimmed !in options

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {
                if (editable) {
                    onValueChange(it)
                    // Typing never opens the menu — only the arrow does — so deleting a letter
                    // neither pops the list nor closes the keyboard.
                }
            },
            readOnly = !editable,
            enabled = enabled,
            label = { Text(label) },
            placeholder = { if (placeholder != null) Text(placeholder) },
            supportingText = supportingText?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                cursorColor = MaterialTheme.colorScheme.secondary,
                selectionColors = TextSelectionColors(
                    handleColor = MaterialTheme.colorScheme.secondary,
                    backgroundColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                )
            ),
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onAddCurrent != null) {
                        IconButton(
                            enabled = enabled && canAdd,
                            onClick = { onAddCurrent?.invoke() }
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_add_24dp),
                                contentDescription = null
                            )
                        }
                    }
                    IconButton(
                        enabled = enabled,
                        onClick = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            // The arrow always opens the full registered list: a typed name must not
                            // hide the menu just because it matches no preset (PattNG-7Plus).
                            menuShowsAll = true
                            expanded = !expanded && dropdownHasEntries(options, defaultOption)
                        }
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_expand_more_24dp),
                            contentDescription = null,
                            modifier = Modifier.rotate(if (expanded) 180f else 0f)
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .then(LocalEditorFocus.current?.target() ?: Modifier)
                .onFocusChanged { focusState ->
                    if (!editable && focusState.isFocused) {
                        keyboardController?.hide()
                    }
                }
        )
        DropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false; menuShowsAll = false },
            offset = DpOffset(16.dp, 0.dp),
            modifier = Modifier.verticalScrollbar(menuScrollState),
            scrollState = menuScrollState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            val shownOptions = if (menuShowsAll) options else visibleOptions
            // A first entry, by its name, whose pick blanks the field, as the default of a preset field does.
            defaultOption?.let { name ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        onValueChange("")
                        expanded = false
                        menuShowsAll = false
                        focusManager.clearFocus()
                    }
                )
                HorizontalDivider()
            }
            shownOptions.forEach { option ->
                DropdownMenuItem(
                    text = {
                        if (onRemoveOption != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(option, modifier = Modifier.weight(1f))
                                IconButton(
                                    onClick = {
                                        onRemoveOption(option)
                                        // keep or close the menu? close: the list changed under it
                                        expanded = false
                                        menuShowsAll = false
                                    }
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_close_red_16dp),
                                        contentDescription = null
                                    )
                                }
                            }
                        } else {
                            Text(option)
                        }
                    },
                    onClick = {
                        onValueChange(option)
                        expanded = false
                        menuShowsAll = false
                        focusManager.clearFocus()
                    }
                )
            }
        }
    }
}

/**
 * Options an editable dropdown offers for the text the user has typed.
 *
 * A blank query, or one that already equals an option, keeps every option so the menu still works
 * as a plain picker. Any other query keeps the options containing it anywhere, ignoring case, so a
 * partly remembered or mid-string fragment still finds its entry.
 */
internal fun filterDropdownOptions(options: List<String>, query: String): List<String> {
    val trimmed = query.trim()
    return if (trimmed.isEmpty() || trimmed in options) {
        options
    } else {
        options.filter { it.contains(trimmed, ignoreCase = true) }
    }
}

/**
 * PattNG: whether a dropdown's menu has anything to list, its default entry or an option [visibleOptions] keeps. A tap
 * opens no empty menu, as typing never does.
 */
internal fun dropdownHasEntries(visibleOptions: List<String>, defaultOption: String?): Boolean =
    defaultOption != null || visibleOptions.isNotEmpty()
