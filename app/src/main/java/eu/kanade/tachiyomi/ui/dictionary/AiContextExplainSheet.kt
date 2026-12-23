package eu.kanade.tachiyomi.ui.dictionary

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val AI_PANEL_DESKTOP_MIN_WIDTH_DP = 840
private val AiJapaneseLocale = LocaleList("ja")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiContextExplainPanel(
    baseRequest: AiExplainRequest,
    config: AiExplainConfig,
    screenshotLoader: (suspend () -> Bitmap?)? = null,
    pageContextLoader: (suspend () -> List<String>)? = null,
    onSimpleJapaneseChanged: (Boolean) -> Unit = {},
    onIncludePanelImageChanged: (Boolean) -> Unit = {},
    onWordLookup: ((word: String, sentence: String, offset: Int, dpX: Float, dpY: Float) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val isDesktop = LocalConfiguration.current.screenWidthDp >= AI_PANEL_DESKTOP_MIN_WIDTH_DP

    var simpleJapanese by remember(baseRequest) { mutableStateOf(baseRequest.simpleJapanese) }
    var includePanelImage by remember(baseRequest) {
        mutableStateOf(baseRequest.includePanelImage && screenshotLoader != null)
    }
    var refreshNonce by remember(baseRequest) { mutableIntStateOf(0) }
    var surroundingBubbles by remember(baseRequest) { mutableStateOf(baseRequest.surroundingBubbles) }
    var contextLoaded by remember(baseRequest) {
        mutableStateOf(pageContextLoader == null || baseRequest.surroundingBubbles.isNotEmpty())
    }

    LaunchedEffect(baseRequest, pageContextLoader) {
        if (pageContextLoader != null && surroundingBubbles.isEmpty()) {
            surroundingBubbles = runCatching { pageContextLoader() }.getOrDefault(emptyList())
        }
        contextLoaded = true
    }

    val effectiveRequest = remember(baseRequest, surroundingBubbles, simpleJapanese, includePanelImage) {
        baseRequest.copy(
            surroundingBubbles = surroundingBubbles,
            simpleJapanese = simpleJapanese,
            includePanelImage = includePanelImage && screenshotLoader != null,
        )
    }

    var responseText by remember { mutableStateOf("") }
    var isStreaming by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(effectiveRequest, config, contextLoaded, refreshNonce) {
        if (!contextLoaded) return@LaunchedEffect
        if (!config.canStreamInApp) {
            responseText = ""
            isStreaming = false
            errorMessage = null
            return@LaunchedEffect
        }

        val cacheKey = effectiveRequest.cacheKey(config.resolvedModel)
        if (refreshNonce == 0) {
            AiExplainCache.get(cacheKey)?.let { cached ->
                responseText = cached
                isStreaming = false
                errorMessage = null
                return@LaunchedEffect
            }
        } else {
            AiExplainCache.remove(cacheKey)
        }

        responseText = ""
        errorMessage = null
        isStreaming = true
        try {
            val panelBitmap = if (effectiveRequest.includePanelImage && screenshotLoader != null) {
                runCatching { screenshotLoader() }.getOrNull()
            } else {
                null
            }
            val acc = StringBuilder()
            val finalText = AiContextExplainer.streamExplain(
                config = config,
                request = effectiveRequest,
                panelBitmap = panelBitmap,
                onDelta = { delta ->
                    acc.append(delta)
                    val snapshot = acc.toString()
                    responseText = snapshot
                },
            )
            if (finalText.isNotBlank()) {
                responseText = finalText
                AiExplainCache.put(cacheKey, finalText)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = e.message ?: "Failed to get explanation"
        } finally {
            isStreaming = false
        }
    }

    val panelBody: @Composable () -> Unit = {
        AiExplainPanelBody(
            request = effectiveRequest,
            config = config,
            simpleJapanese = simpleJapanese,
            onToggleSimpleJapanese = { next ->
                simpleJapanese = next
                onSimpleJapaneseChanged(next)
            },
            canAttachImage = screenshotLoader != null,
            includePanelImage = includePanelImage,
            onToggleIncludePanelImage = { next ->
                includePanelImage = next
                onIncludePanelImageChanged(next)
            },
            responseText = responseText,
            isStreaming = isStreaming,
            errorMessage = errorMessage,
            onRegenerate = { refreshNonce++ },
            onCopyResponse = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Chimahon AI Explanation", responseText))
                Toast.makeText(context, "Explanation copied", Toast.LENGTH_SHORT).show()
            },
            onOpenInGemini = {
                AiContextExplainer.copyPromptAndOpenGemini(context, effectiveRequest)
            },
            onWordLookup = onWordLookup,
            onDismiss = onDismiss,
            fillHeight = isDesktop,
        )
    }

    if (isDesktop) {
        // Non-blocking right-docked side panel so the manga artwork stays visible.
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Surface(
                modifier = Modifier
                    .width(430.dp)
                    .fillMaxHeight()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(top = 12.dp, bottom = 12.dp, end = 12.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                tonalElevation = 6.dp,
                shadowElevation = 12.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            ) {
                panelBody()
            }
        }
    } else if (context.findActivityOrNull() != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
            panelBody()
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 540.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                shape = BottomSheetDefaults.ExpandedShape,
                color = BottomSheetDefaults.ContainerColor,
                tonalElevation = BottomSheetDefaults.Elevation,
            ) {
                Column(
                    modifier = Modifier.navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BottomSheetDefaults.DragHandle()
                    panelBody()
                }
            }
        }
    }
}

@Composable
private fun AiExplainPanelBody(
    request: AiExplainRequest,
    config: AiExplainConfig,
    simpleJapanese: Boolean,
    onToggleSimpleJapanese: (Boolean) -> Unit,
    canAttachImage: Boolean,
    includePanelImage: Boolean,
    onToggleIncludePanelImage: (Boolean) -> Unit,
    responseText: String,
    isStreaming: Boolean,
    errorMessage: String?,
    onRegenerate: () -> Unit,
    onCopyResponse: () -> Unit,
    onOpenInGemini: () -> Unit,
    onWordLookup: ((word: String, sentence: String, offset: Int, dpX: Float, dpY: Float) -> Unit)?,
    onDismiss: () -> Unit,
    fillHeight: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (fillHeight) Modifier.fillMaxHeight() else Modifier.heightIn(max = 520.dp)),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = buildString {
                        append(request.term)
                        if (request.reading.isNotBlank() && request.reading != request.term) {
                            append(" (${request.reading})")
                        }
                    },
                    style = MaterialTheme.typography.titleMedium.copy(localeList = AiJapaneseLocale),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (config.canStreamInApp) config.resolvedModel else "Gemini (copy & open)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (config.canStreamInApp) {
                IconButton(onClick = onRegenerate, enabled = !isStreaming) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Regenerate",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            IconButton(onClick = onOpenInGemini) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = "Copy prompt & open Gemini",
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Close",
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Quick mode chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = simpleJapanese,
                onClick = { onToggleSimpleJapanese(!simpleJapanese) },
                label = {
                    Text(
                        text = "日本語",
                        style = MaterialTheme.typography.labelMedium.copy(localeList = AiJapaneseLocale),
                    )
                },
            )
            if (canAttachImage && config.canStreamInApp) {
                FilterChip(
                    selected = includePanelImage,
                    onClick = { onToggleIncludePanelImage(!includePanelImage) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Image,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = {
                        Text(
                            text = "Panel image",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                )
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(top = 6.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )

        // Scrollable body
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = fillHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (request.sentence.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = request.sentence,
                        style = MaterialTheme.typography.bodyMedium.copy(localeList = AiJapaneseLocale),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            when {
                !config.canStreamInApp -> {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Use your Gemini subscription by copying the grounded prompt (word, reading, dictionary glosses, and page bubbles) and pasting it into Gemini — or add a free Google AI Studio API key in Settings → Dictionary → AI In-Context Explainer for instant in-app streaming.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = onOpenInGemini,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Copy prompt & open Gemini")
                        }
                    }
                }
                errorMessage != null -> {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = onRegenerate) {
                                    Text("Retry")
                                }
                                TextButton(onClick = onOpenInGemini) {
                                    Text("Open in Gemini")
                                }
                            }
                        }
                    }
                }
                isStreaming && responseText.isBlank() -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(vertical = 12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            text = if (includePanelImage) "Analyzing panel & context…" else "Explaining in context…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    SelectionContainer {
                        RubyMarkdownText(
                            raw = responseText,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                localeList = AiJapaneseLocale,
                                lineHeight = 29.sp,
                            ),
                            rubyColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            onWordLookup = onWordLookup,
                        )
                    }
                    if (isStreaming) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                }
            }
        }

        // Footer
        if (responseText.isNotBlank() && !isStreaming) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onCopyResponse) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy")
                }
            }
        }
    }
}

private val BOLD_SPAN_REGEX = Regex("\\*\\*(.+?)\\*\\*")
private val RUBY_PAIR_REGEX = Regex("([\\u4E00-\\u9FFF\\u3400-\\u4DBF々ヶヵ]+)[(（]([ぁ-ゖァ-ヶー]+)[)）]")

@Composable
private fun RubyMarkdownText(
    raw: String,
    style: TextStyle,
    rubyColor: Color,
    onWordLookup: ((word: String, sentence: String, offset: Int, dpX: Float, dpY: Float) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    var textCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val baseFontSp = if (style.fontSize.value > 0f) style.fontSize.value else 14f
    val rubyFontSp = (baseFontSp * 0.56f).coerceIn(8f, 9.5f)
    val rubyLineSp = rubyFontSp + 1f
    val baseLineSp = baseFontSp + 1.5f
    val noFontPadding = PlatformTextStyle(includeFontPadding = false)

    val (annotated, inlineContent) = remember(raw, style, rubyColor) {
        val inlineMap = HashMap<String, InlineTextContent>()
        var rubyCounter = 0

        fun AnnotatedString.Builder.appendSegmentWithRuby(segment: String, isBold: Boolean) {
            var cursor = 0
            for (match in RUBY_PAIR_REGEX.findAll(segment)) {
                if (match.range.first > cursor) {
                    val plain = segment.substring(cursor, match.range.first)
                    if (isBold) {
                        val s = length
                        append(plain)
                        addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), s, length)
                    } else {
                        append(plain)
                    }
                }
                val base = match.groupValues[1]
                val reading = match.groupValues[2]
                val id = "ruby_${rubyCounter++}"
                val widthEm = maxOf(base.length * 1.05f, reading.length * 0.62f)
                val heightSp = (rubyLineSp + baseLineSp).sp
                inlineMap[id] = InlineTextContent(
                    placeholder = Placeholder(
                        width = (widthEm * baseFontSp).sp,
                        height = heightSp,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.TextBottom,
                    ),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Text(
                            text = reading,
                            style = style.copy(
                                fontSize = rubyFontSp.sp,
                                lineHeight = rubyLineSp.sp,
                                fontWeight = FontWeight.Normal,
                                color = rubyColor,
                                platformStyle = noFontPadding,
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            text = base,
                            style = style.copy(
                                fontSize = baseFontSp.sp,
                                lineHeight = baseLineSp.sp,
                                fontWeight = if (isBold) FontWeight.SemiBold else style.fontWeight,
                                platformStyle = noFontPadding,
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                appendInlineContent(id, alternateText = base)
                cursor = match.range.last + 1
            }
            if (cursor < segment.length) {
                val tail = segment.substring(cursor)
                if (isBold) {
                    val s = length
                    append(tail)
                    addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), s, length)
                } else {
                    append(tail)
                }
            }
        }

        val text = buildAnnotatedString {
            var cursor = 0
            for (match in BOLD_SPAN_REGEX.findAll(raw)) {
                if (match.range.first > cursor) {
                    appendSegmentWithRuby(raw.substring(cursor, match.range.first), isBold = false)
                }
                appendSegmentWithRuby(match.groupValues[1], isBold = true)
                cursor = match.range.last + 1
            }
            if (cursor < raw.length) {
                appendSegmentWithRuby(raw.substring(cursor), isBold = false)
            }
        }
        text to inlineMap
    }

    val tapModifier = if (onWordLookup != null) {
        Modifier
            .onGloballyPositioned { textCoordinates = it }
            .pointerInput(annotated, onWordLookup) {
                detectTapGestures { tapOffset ->
                    val layout = textLayoutResult ?: return@detectTapGestures
                    val plain = annotated.text
                    if (plain.isEmpty()) return@detectTapGestures
                    val index = layout.getOffsetForPosition(tapOffset).coerceIn(0, plain.lastIndex)
                    val ch = plain[index]
                    if (ch.isWhitespace()) return@detectTapGestures

                    // Extract up to 24 chars from tap offset (stopping at newline / sentence end) for dictionary matching.
                    var queryEnd = index
                    while (queryEnd < plain.length && queryEnd - index < 24) {
                        val c = plain[queryEnd]
                        if (c == '\n' || c == '。') break
                        queryEnd++
                    }
                    val query = plain.substring(index, queryEnd).trim()
                    if (query.isEmpty()) return@detectTapGestures

                    // Extract surrounding sentence for Anki mining context.
                    var sentStart = index
                    while (sentStart > 0 && plain[sentStart - 1] != '\n' && plain[sentStart - 1] != '。') {
                        sentStart--
                    }
                    var sentEnd = index
                    while (sentEnd < plain.length && plain[sentEnd] != '\n') {
                        val c = plain[sentEnd]
                        sentEnd++
                        if (c == '。') break
                    }
                    val sentence = plain.substring(sentStart, sentEnd).trim()
                    val leadingTrimmed = plain.substring(sentStart, index).indexOfFirst { !it.isWhitespace() }
                        .let { if (it < 0) index - sentStart else (index - sentStart) - it }
                        .coerceAtLeast(0)

                    val winPos = textCoordinates?.localToWindow(tapOffset) ?: tapOffset
                    val dpX = winPos.x / density.density
                    val dpY = winPos.y / density.density
                    onWordLookup(query, sentence, leadingTrimmed, dpX, dpY)
                }
            }
    } else {
        Modifier
    }

    Text(
        text = annotated,
        inlineContent = inlineContent,
        style = style,
        onTextLayout = { textLayoutResult = it },
        modifier = modifier.then(tapModifier),
    )
}

private tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}
