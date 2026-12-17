package com.example.nickbar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.TextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** Semantic action styles shared by every native screen. */
@Composable
internal fun NbButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = NickDesign.control,
    colors: ButtonColors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccentColor,
        disabledContainerColor = PanelHi, disabledContentColor = TextDim.copy(alpha = .65f)),
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) = Button(onClick = onClick, modifier = modifier.heightIn(min = NickDesign.touch), enabled = enabled,
    shape = shape, colors = colors, contentPadding = contentPadding, content = content)

@Composable
internal fun NbTonalButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = NickDesign.control,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(containerColor = PanelHi, contentColor = TextMain,
        disabledContainerColor = Panel, disabledContentColor = TextDim.copy(alpha = .65f)),
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) = FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = NickDesign.touch), enabled = enabled,
    shape = shape, colors = colors, contentPadding = contentPadding, content = content)

@Composable
internal fun NbOutlinedButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = NickDesign.control,
    border: BorderStroke? = BorderStroke(1.dp, if (enabled) Accent.copy(alpha = .5f) else PanelHi),
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain, disabledContentColor = TextDim.copy(alpha = .65f)),
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) = OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = NickDesign.touch), enabled = enabled,
    shape = shape, colors = colors, border = border, contentPadding = contentPadding, content = content)

@Composable
internal fun NbTextButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = NickDesign.touch), enabled = enabled,
    shape = NickDesign.control,
    border = BorderStroke(1.dp, if (enabled) Accent.copy(alpha = .48f) else TextDim.copy(alpha = .22f)),
    colors = ButtonDefaults.outlinedButtonColors(containerColor = PanelHi.copy(alpha = .55f),
        contentColor = Accent, disabledContainerColor = Panel.copy(alpha = .5f),
        disabledContentColor = TextDim.copy(alpha = .65f)),
    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp), content = content)

@Composable
internal fun NbField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, readOnly: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null, supportingText: (@Composable () -> Unit)? = null, isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1,
    shape: Shape = NickDesign.control,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = TextMain, unfocusedTextColor = TextMain,
        focusedBorderColor = Accent, unfocusedBorderColor = PanelHi,
        focusedContainerColor = Panel, unfocusedContainerColor = Panel,
        cursorColor = Accent, focusedLabelColor = Accent, unfocusedLabelColor = TextDim,
        focusedPlaceholderColor = TextDim, unfocusedPlaceholderColor = TextDim,
    ),
) = OutlinedTextField(
    value = value, onValueChange = onValueChange, modifier = modifier,
    enabled = enabled, readOnly = readOnly, textStyle = textStyle, label = label, placeholder = placeholder,
    leadingIcon = leadingIcon, trailingIcon = trailingIcon, prefix = prefix, supportingText = supportingText, isError = isError,
    keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, singleLine = singleLine,
    maxLines = maxLines, minLines = minLines, shape = shape, colors = colors,
)
