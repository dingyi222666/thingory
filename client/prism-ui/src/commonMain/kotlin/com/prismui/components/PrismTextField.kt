package com.prismui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.input.ImeAction
import com.prismui.glass.LiquidGlass
import com.prismui.glass.LiquidGlassStyle
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel

@Composable
fun PrismTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    supportingText: String? = null,
    errorText: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    shape: Shape = AppShape.Md,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val isError = errorText != null

    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> colorScheme.error
            isFocused -> colorScheme.primary
            else -> colorScheme.outlineVariant.copy(alpha = 0.65f)
        },
        animationSpec = tween(167, easing = PrismMotion.Standard),
        label = "fieldBorder",
    )
    val fillColor = SurfaceLevel.Inset.colorOf(colorScheme)

    Column(modifier = modifier.fillMaxWidth()) {
        if (label != null) {
            PrismText(
                text = label,
                style = typography.footnoteEmphasized,
                color = if (isError) colorScheme.error else colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            readOnly = readOnly,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            textStyle = typography.body.copy(
                color = if (enabled) colorScheme.onSurface else colorScheme.onSurface.copy(alpha = 0.38f),
            ),
            cursorBrush = SolidColor(colorScheme.primary),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            interactionSource = interactionSource,
            decorationBox = { innerTextField ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(shape)
                        .background(fillColor, shape)
                        .border(BorderStroke(if (isFocused || isError) 1.5.dp else 1.dp, borderColor), shape)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                ) {
                    if (leading != null) {
                        leading()
                        Spacer(Modifier.width(10.dp))
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        if (value.isEmpty() && placeholder != null) {
                            PrismText(
                                text = placeholder,
                                style = typography.body,
                                color = colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                maxLines = maxLines,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                    if (trailing != null) {
                        Spacer(Modifier.width(8.dp))
                        trailing()
                    }
                }
            },
        )
        val helper = errorText ?: supportingText
        if (helper != null) {
            PrismText(
                text = helper,
                style = typography.caption1,
                color = if (isError) colorScheme.error else colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 5.dp),
            )
        }
    }
}

@Composable
fun PrismSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索",
    onSearch: (() -> Unit)? = null,
    useGlass: Boolean = PrismTheme.liquidGlassEnabled,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val glassEnabled = useGlass && PrismTheme.liquidGlassEnabled
    val solidFill = SurfaceLevel.floatingOf(colorScheme).colorOf(colorScheme)

    Box(modifier = modifier.fillMaxWidth().height(44.dp)) {
        if (glassEnabled) {
            LiquidGlass(
                style = LiquidGlassStyle.pill(colorScheme),
                modifier = Modifier.matchParentSize(),
                shape = AppShape.Full,
            )
        } else {
            Box(Modifier.matchParentSize().background(solidFill, AppShape.Full))
        }
        BasicTextField(
            value = value,
            onValueChange = { onValueChange(it.take(256)) },
            singleLine = true,
            textStyle = typography.body.copy(color = colorScheme.onSurface),
            cursorBrush = SolidColor(colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
            modifier = Modifier.matchParentSize(),
            decorationBox = { innerTextField ->
                Row(modifier = Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.width(41.dp).padding(start = 12.dp), contentAlignment = Alignment.CenterStart) {
                        GlyphIcon(glyph = Glyphs.Search, size = 20.dp, color = colorScheme.onSurfaceVariant)
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        if (value.isEmpty()) {
                            PrismText(
                                text = placeholder,
                                style = typography.body,
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                    trailing?.invoke()
                    if (value.isNotEmpty()) {
                        PressSurface(
                            onClick = { onValueChange("") },
                            shape = AppShape.Circle,
                            role = androidx.compose.ui.semantics.Role.Button,
                            modifier = Modifier.size(width = 49.dp, height = 44.dp),
                        ) {
                            GlyphIcon(
                                glyph = Glyphs.ClearField,
                                size = 24.dp,
                                fill = 1f,
                                contentDescription = "清除搜索",
                                color = colorScheme.onSurface,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        }
                    } else {
                        Spacer(Modifier.width(if (trailing == null) 12.dp else 8.dp))
                    }
                }
            },
        )
    }
}
