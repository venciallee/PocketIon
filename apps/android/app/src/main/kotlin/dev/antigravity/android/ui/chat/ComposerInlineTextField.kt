package dev.antigravity.android.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.AnchoredComposerName
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComposerNameRef
import dev.antigravity.shared.model.InlineTextSnapshot
import dev.antigravity.shared.model.KnownCommands
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.PromptCapsule
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlin.math.roundToInt

/**
 * Mapped transformed bounds for one inline [AnchoredComposerName] after [InlineNameVisualTransformation].
 */
internal data class TransformedNameSpan(
    val ref: ComposerNameRef,
    val originalStart: Int,
    val originalEndExclusive: Int,
    val transformedStart: Int,
    val transformedEndExclusive: Int,
)

/**
 * Replaces `SlashCommandHighlightVisualTransformation`:
 * - For each inline name in [snapshot], reserves exact horizontal room for `inBoxSide + inMessage + inMessageGap`
 *   on the left and `inBoxSide` on the right using non-breaking spacers with `OffsetMapping` monotonicity,
 *   styles the name in `FontWeight.Medium`, keeps it unbroken across lines, and middle-truncates overly long names
 *   keeping at least [UeSpec.Limit.CHIP_NAME] (12) characters.
 * - Colors ONLY the active `/co` or `@buck` trigger at [cursorOffset] (when `!isComposing`) in [accentColor].
 */
internal data class InlineNameVisualTransformation(
    val snapshot: InlineTextSnapshot,
    val cursorOffset: Int,
    val isComposing: Boolean,
    val accentColor: Color,
    val maxLabelChars: Int = 36,
) : VisualTransformation {

    private var cachedSnapshotText: String? = null
    private var cachedResult: Pair<TransformedText, List<TransformedNameSpan>>? = null

    internal fun buildTransformed(text: String): Pair<TransformedText, List<TransformedNameSpan>> {
        if (text == cachedSnapshotText) {
            cachedResult?.let { return it }
        }
        val sortedSpans = if (snapshot.spans.size <= 1) snapshot.spans else snapshot.spans.sortedBy { it.start }
        val activeTrigger = if (!isComposing && text == snapshot.text) {
            ComposerDraft.activeTriggerInInlineText(snapshot, cursorOffset)
        } else {
            null
        }
        if (sortedSpans.isEmpty() && activeTrigger == null) {
            val result = TransformedText(AnnotatedString(text), OffsetMapping.Identity) to emptyList<TransformedNameSpan>()
            cachedSnapshotText = text
            cachedResult = result
            return result
        }

        val halfLeadSp = ((UeSpec.Chip.IN_BOX_SIDE + UeSpec.Chip.IN_MESSAGE + UeSpec.Chip.IN_MESSAGE_GAP) / 2f)
            .coerceAtLeast(1f).sp
        val trailPadSp = UeSpec.Chip.IN_BOX_SIDE.toFloat().coerceAtLeast(1f).sp

        val origLen = text.length
        val origToTrans = IntArray(origLen + 1)
        val transToOrigList = ArrayList<Int>(origLen + sortedSpans.size * 8 + 1)
        val mappedSpans = ArrayList<TransformedNameSpan>(sortedSpans.size)

        val annotated = buildAnnotatedString {
            var origPos = 0

            fun appendPlain(until: Int) {
                val safeUntil = until.coerceIn(origPos, origLen)
                while (origPos < safeUntil) {
                    origToTrans[origPos] = length
                    transToOrigList.add(origPos)
                    append(text[origPos])
                    origPos += 1
                }
            }

            for (span in sortedSpans) {
                if (span.start < origPos || span.endExclusive > origLen || span.start >= span.endExclusive) {
                    continue
                }
                appendPlain(span.start)

                val transStart = length
                val rawLabel = text.substring(span.start, span.endExclusive)
                val displayLabel = middleTruncateKeepingChipName(rawLabel, maxLabelChars)
                val unbroken = makeUnbroken(displayLabel)

                // Leading spacer: two 12sp EM_SPACEs wrapped in WORD_JOINER so exact left pad + glyph + gap (24sp)
                // is reserved even at column 0 without letterSpacing trimming and without growing 16sp line height.
                transToOrigList.add(span.start)
                append(WORD_JOINER_CHAR)
                val leadStyle = SpanStyle(fontSize = halfLeadSp)
                pushStyle(leadStyle)
                transToOrigList.add(span.start)
                append(EM_SPACE)
                pop()
                transToOrigList.add(span.start)
                append(WORD_JOINER_CHAR)
                pushStyle(leadStyle)
                transToOrigList.add(span.start)
                append(EM_SPACE)
                pop()
                transToOrigList.add(span.start)
                append(WORD_JOINER_CHAR)

                // Medium label
                val labelStart = length
                pushStyle(SpanStyle(fontWeight = FontWeight.Medium))
                for (i in unbroken.indices) {
                    val mappedOrig = span.start + ((i * (span.endExclusive - span.start)) / unbroken.length.coerceAtLeast(1))
                    transToOrigList.add(mappedOrig.coerceIn(span.start, span.endExclusive))
                    append(unbroken[i])
                }
                pop()
                val labelEnd = length

                // Trailing spacer: 6sp EM_SPACE wrapped in WORD_JOINER reserving exact right pad.
                transToOrigList.add(span.endExclusive)
                append(WORD_JOINER_CHAR)
                pushStyle(SpanStyle(fontSize = trailPadSp))
                transToOrigList.add(span.endExclusive)
                append(EM_SPACE)
                pop()
                transToOrigList.add(span.endExclusive)
                append(WORD_JOINER_CHAR)

                val transEnd = length
                origToTrans[span.start] = transStart
                val spanOrigLen = (span.endExclusive - span.start).coerceAtLeast(1)
                for (o in (span.start + 1) until span.endExclusive) {
                    val frac = (o - span.start).toFloat() / spanOrigLen.toFloat()
                    origToTrans[o] = (labelStart + (frac * (labelEnd - labelStart)).roundToInt())
                        .coerceIn(transStart, transEnd)
                }
                origPos = span.endExclusive
                mappedSpans.add(
                    TransformedNameSpan(
                        ref = span.ref,
                        originalStart = span.start,
                        originalEndExclusive = span.endExclusive,
                        transformedStart = transStart,
                        transformedEndExclusive = transEnd,
                    ),
                )
            }

            appendPlain(origLen)
            origToTrans[origLen] = length
            transToOrigList.add(origLen)

            if (activeTrigger != null) {
                val s = activeTrigger.start.coerceIn(0, origLen)
                val e = activeTrigger.endExclusive.coerceIn(s, origLen)
                val ts = origToTrans[s]
                val te = origToTrans[e]
                if (te > ts) {
                    addStyle(SpanStyle(color = accentColor), start = ts, end = te)
                }
            }
        }

        val transLen = annotated.length
        val transToOrig = IntArray(transLen + 1) { idx ->
            transToOrigList.getOrElse(idx) { origLen }.coerceIn(0, origLen)
        }
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                origToTrans[offset.coerceIn(0, origLen)]

            override fun transformedToOriginal(offset: Int): Int =
                transToOrig[offset.coerceIn(0, transLen)]
        }
        val result = TransformedText(annotated, mapping) to mappedSpans
        cachedSnapshotText = text
        cachedResult = result
        return result
    }

    override fun filter(text: AnnotatedString): TransformedText = buildTransformed(text.text).first

    companion object {
        private const val WORD_JOINER_CHAR = '\u2060'
        private const val NON_BREAKING_HYPHEN = '\u2011'
        private const val NON_BREAKING_SPACE = '\u00A0'
        private const val EM_SPACE = '\u2003'

        private fun makeUnbroken(label: String): String = buildString(label.length + 4) {
            for (ch in label) {
                when (ch) {
                    ' ' -> append(NON_BREAKING_SPACE)
                    '-' -> append(NON_BREAKING_HYPHEN)
                    '/' -> {
                        append('/')
                        append(WORD_JOINER_CHAR)
                    }
                    else -> append(ch)
                }
            }
        }

        private fun middleTruncateKeepingChipName(label: String, maxChars: Int): String {
            val limit = maxChars.coerceAtLeast(UeSpec.Limit.CHIP_NAME)
            if (label.length <= limit) return label
            val head = ((limit - 1) + 1) / 2
            val tail = (limit - 1) - head
            return label.take(head) + "…" + label.takeLast(tail)
        }
    }
}

/**
 * Shared inline-name composer field for Android (`BasicTextField` + [InlineNameVisualTransformation] +
 * `onTextLayout` + `drawBehind` grey capsules + exact [PromptCapsuleGlyphIcon] overlays).
 *
 * Used across Home, Conversation, New Automation, and Share Intake.
 */
@Composable
internal fun ComposerInlineTextField(
    draft: ComposerDraft,
    selection: TextRange,
    onDraftAndSelectionChange: (ComposerDraft, TextRange) -> Unit,
    isExpanded: Boolean,
    minHeight: Dp,
    placeholder: String?,
    focusRequester: FocusRequester,
    knownCommands: KnownCommands,
    knownRefs: Map<String, ComposerNameRef> = emptyMap(),
    longTextLimit: Int = LongTextDeviceThreshold.rememberLimit(),
    maxLines: Int = COMPOSER_MAX_LINES,
    testTagName: String = "composer-text-input",
    onAddPastedTextChip: ((ComposerAttachmentChip) -> Unit)? = null,
    onSelectHighlightedAutocomplete: (() -> Boolean)? = null,
    onDismissAutocomplete: (() -> Boolean)? = null,
    onHardwareEnterSubmit: (() -> Boolean)? = null,
    onFocusChanged: (Boolean) -> Unit = {},
    onTouched: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val density = LocalDensity.current

    val snapshot = remember(draft) { draft.toInlineTextSnapshot() }
    var fieldValue by remember {
        mutableStateOf(
            TextFieldValue(text = snapshot.text, selection = selection),
            policy = neverEqualPolicy(),
        )
    }
    var undoStack by remember { mutableStateOf<List<Pair<ComposerDraft, TextRange>>>(emptyList()) }
    var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    val clampedSel = TextRange(
        selection.start.coerceIn(0, snapshot.text.length),
        selection.end.coerceIn(0, snapshot.text.length),
    )
    val resolvedValue = if (fieldValue.text == snapshot.text && fieldValue.selection == clampedSel) {
        fieldValue
    } else if (fieldValue.text == snapshot.text && fieldValue.composition != null) {
        fieldValue
    } else {
        TextFieldValue(text = snapshot.text, selection = clampedSel)
    }
    SideEffect {
        if (fieldValue.text != resolvedValue.text || (fieldValue.composition == null && fieldValue.selection != resolvedValue.selection)) {
            fieldValue = resolvedValue
        }
    }

    val isComposing = resolvedValue.composition != null
    val activeTrigger = remember(snapshot, resolvedValue.selection.end, isComposing) {
        if (!isComposing && resolvedValue.text == snapshot.text) {
            ComposerDraft.activeTriggerInInlineText(snapshot, resolvedValue.selection.end)
        } else {
            null
        }
    }
    val cursorForVisual = if (activeTrigger != null) resolvedValue.selection.end else -1
    val visual: VisualTransformation = remember(
        snapshot,
        activeTrigger,
        cursorForVisual,
        isComposing,
        colors.slotIonBlueText,
    ) {
        if (snapshot.spans.isEmpty() && activeTrigger == null) {
            VisualTransformation.None
        } else {
            InlineNameVisualTransformation(
                snapshot = snapshot,
                cursorOffset = cursorForVisual,
                isComposing = isComposing,
                accentColor = colors.slotIonBlueText,
            )
        }
    }
    val mappedSpans = remember(visual, snapshot.text) {
        (visual as? InlineNameVisualTransformation)?.buildTransformed(snapshot.text)?.second ?: emptyList()
    }

    // Wrap clipboard so Copy/Cut serializes inline names as `/plan`, `@bucket.go`.
    // Keep one stable ClipboardManager instance per parentClipboard so CompositionLocalProvider
    // never invalidates BasicTextField internals on every keystroke.
    val parentClipboard = LocalClipboardManager.current
    val latestSnapshotRef = remember { arrayOf(snapshot) }
    val latestSelectionRef = remember { arrayOf(resolvedValue.selection) }
    latestSnapshotRef[0] = snapshot
    latestSelectionRef[0] = resolvedValue.selection
    val inlineClipboard = remember(parentClipboard) {
        object : ClipboardManager by parentClipboard {
            override fun setText(annotatedString: AnnotatedString) {
                val curSnapshot = latestSnapshotRef[0]
                val sel = latestSelectionRef[0]
                if (!sel.collapsed && curSnapshot.spans.isNotEmpty()) {
                    val serialized = ComposerDraft.copyTextInInlineText(curSnapshot, sel.min, sel.max)
                    parentClipboard.setText(AnnotatedString(serialized))
                } else {
                    parentClipboard.setText(annotatedString)
                }
            }
        }
    }

    val capsuleFillAlpha = if (colors.isDark) 0.12f else 0.07f
    val capsuleFillColor = colors.inkReading.copy(alpha = capsuleFillAlpha)
    val capsuleHeightPx = with(density) { UeSpec.Chip.IN_BOX.sp.toPx() }
    val capsuleCornerPx = with(density) { UeSpec.Chip.IN_BOX_CORNER.sp.toPx() }
    val capsuleSidePx = with(density) { UeSpec.Chip.IN_BOX_SIDE.sp.toPx() }
    val glyphSizeDp = with(density) { UeSpec.Chip.IN_MESSAGE.sp.toDp() }
    val glyphSizePx = with(density) { UeSpec.Chip.IN_MESSAGE.sp.toPx() }

    val spokenAccessibility = remember(draft, lang) {
        if (draft.hasNames) draft.accessibilityText(lang) else null
    }
    val removeActions = remember(draft, lang) {
        if (!draft.hasNames) {
            emptyList()
        } else {
            snapshot.spans.map { span ->
                CustomAccessibilityAction(label = UeWords.removeWhat(span.ref.label, lang)) {
                    val nextText = snapshot.text.removeRange(span.start, span.endExclusive)
                    val res = ComposerDraft.applyInlineEdit(
                        previous = snapshot,
                        previousSelectionStart = span.endExclusive,
                        previousSelectionEnd = span.endExclusive,
                        nextText = nextText,
                        nextSelectionStart = span.start,
                        nextSelectionEnd = span.start,
                        isComposing = false,
                        known = knownCommands,
                        knownRefs = knownRefs,
                    )
                    undoStack = (undoStack + (draft to clampedSel)).takeLast(32)
                    onDraftAndSelectionChange(res.draft, TextRange(res.selectionStart, res.selectionEnd))
                    true
                }
            }
        }
    }

    CompositionLocalProvider(LocalClipboardManager provides inlineClipboard) {
        BasicTextField(
            value = resolvedValue,
            onValueChange = { nextFieldValue ->
                onTouched()
                val nextComposing = nextFieldValue.composition != null
                if (!nextComposing &&
                    MentionContextEngine.isAutocompleteReturnInsertion(
                        previous = snapshot.text,
                        updated = nextFieldValue.text,
                    ) &&
                    onSelectHighlightedAutocomplete?.invoke() == true
                ) {
                    return@BasicTextField
                }

                if (!nextComposing && onAddPastedTextChip != null) {
                    val extraction = LongText.extractLongPaste(
                        previous = snapshot.text,
                        updated = nextFieldValue.text,
                        columns = LongText.DEFAULT_COLUMNS,
                        limit = longTextLimit,
                    )
                    if (extraction != null) {
                        onAddPastedTextChip(
                            ComposerAttachmentChip.pastedText(
                                id = "pasted-${System.nanoTime()}",
                                text = extraction.card.text,
                            ),
                        )
                        val clamped = extraction.cursorOffset.coerceIn(0, extraction.remainingText.length)
                        val editRes = ComposerDraft.applyInlineEdit(
                            previous = snapshot,
                            previousSelectionStart = clampedSel.start,
                            previousSelectionEnd = clampedSel.end,
                            nextText = extraction.remainingText,
                            nextSelectionStart = clamped,
                            nextSelectionEnd = clamped,
                            isComposing = false,
                            known = knownCommands,
                            knownRefs = knownRefs,
                        )
                        fieldValue = TextFieldValue(
                            text = editRes.snapshot.text,
                            selection = TextRange(editRes.selectionStart, editRes.selectionEnd),
                        )
                        onDraftAndSelectionChange(
                            editRes.draft,
                            TextRange(editRes.selectionStart, editRes.selectionEnd),
                        )
                        return@BasicTextField
                    }
                }

                if (nextComposing) {
                    // Never turn anything into a name while IME is composing Chinese/Pinyin.
                    val res = ComposerDraft.applyInlineEdit(
                        previous = snapshot,
                        previousSelectionStart = clampedSel.start,
                        previousSelectionEnd = clampedSel.end,
                        nextText = nextFieldValue.text,
                        nextSelectionStart = nextFieldValue.selection.start,
                        nextSelectionEnd = nextFieldValue.selection.end,
                        isComposing = true,
                        known = knownCommands,
                        knownRefs = knownRefs,
                    )
                    fieldValue = nextFieldValue.copy(
                        text = res.snapshot.text,
                        selection = TextRange(res.selectionStart, res.selectionEnd),
                    )
                    onDraftAndSelectionChange(res.draft, TextRange(res.selectionStart, res.selectionEnd))
                    return@BasicTextField
                }

                val editRes = ComposerDraft.applyInlineEdit(
                    previous = snapshot,
                    previousSelectionStart = clampedSel.start,
                    previousSelectionEnd = clampedSel.end,
                    nextText = nextFieldValue.text,
                    nextSelectionStart = nextFieldValue.selection.start,
                    nextSelectionEnd = nextFieldValue.selection.end,
                    isComposing = false,
                    known = knownCommands,
                    knownRefs = knownRefs,
                )
                if (editRes.draft != draft) {
                    undoStack = (undoStack + (draft to clampedSel)).takeLast(32)
                }
                val nextRange = TextRange(editRes.selectionStart, editRes.selectionEnd)
                fieldValue = TextFieldValue(
                    text = editRes.snapshot.text,
                    selection = nextRange,
                )
                onDraftAndSelectionChange(editRes.draft, nextRange)
            },
            textStyle = style.typography.bodyLarge.copy(color = colors.inkReading),
            visualTransformation = visual,
            cursorBrush = SolidColor(colors.slotIonBlue),
            maxLines = maxLines,
            onTextLayout = {
                if (latestSnapshotRef[0].spans.isNotEmpty() || textLayoutResult != null) {
                    textLayoutResult = it
                }
            },
            modifier = modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = minHeight)
                .focusRequester(focusRequester)
                .onFocusChanged { state ->
                    if (state.isFocused) onTouched()
                    onFocusChanged(state.isFocused)
                }
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if ((keyEvent.isCtrlPressed || keyEvent.isMetaPressed) && keyEvent.key == Key.Z) {
                        val last = undoStack.lastOrNull()
                        if (last != null) {
                            undoStack = undoStack.dropLast(1)
                            onDraftAndSelectionChange(last.first, last.second)
                            return@onPreviewKeyEvent true
                        }
                    }
                    if (keyEvent.key == Key.Escape && onDismissAutocomplete?.invoke() == true) {
                        return@onPreviewKeyEvent true
                    }
                    if ((keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) && !keyEvent.isShiftPressed) {
                        if (onSelectHighlightedAutocomplete?.invoke() == true) {
                            return@onPreviewKeyEvent true
                        }
                        if (onHardwareEnterSubmit?.invoke() == true) {
                            return@onPreviewKeyEvent true
                        }
                    }
                    false
                }
                .semantics {
                    if (spokenAccessibility != null) {
                        contentDescription = spokenAccessibility
                    }
                    if (removeActions.isNotEmpty()) {
                        customActions = removeActions
                    }
                }
                .testTag(testTagName),
            decorationBox = { innerTextField ->
                ComposerFieldFrame(
                    isExpanded = isExpanded,
                    minHeight = minHeight,
                    placeholder = placeholder.takeIf { snapshot.text.isEmpty() && resolvedValue.text.isEmpty() },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .drawBehind {
                                if (mappedSpans.isEmpty()) return@drawBehind
                                val layout = textLayoutResult ?: return@drawBehind
                                val maxIdx = layout.layoutInput.text.length
                                if (maxIdx == 0) return@drawBehind
                                for (span in mappedSpans) {
                                    val s = span.transformedStart.coerceIn(0, maxIdx - 1)
                                    val e = (span.transformedEndExclusive - 1).coerceIn(s, maxIdx - 1)
                                    val line = layout.getLineForOffset(s)
                                    val lineCenterY = (layout.getLineTop(line) + layout.getLineBottom(line)) * 0.5f
                                    val leftBox = layout.getBoundingBox(s)
                                    val rightBox = layout.getBoundingBox(e)
                                    val width = (rightBox.right - leftBox.left).coerceAtLeast(capsuleSidePx * 2)
                                    drawRoundRect(
                                        color = capsuleFillColor,
                                        topLeft = Offset(leftBox.left, lineCenterY - capsuleHeightPx * 0.5f),
                                        size = Size(width, capsuleHeightPx),
                                        cornerRadius = CornerRadius(capsuleCornerPx, capsuleCornerPx),
                                    )
                                }
                            },
                    ) {
                        innerTextField()
                        if (mappedSpans.isNotEmpty()) {
                            val layout = textLayoutResult
                            if (layout != null && layout.layoutInput.text.isNotEmpty()) {
                                val maxIdx = layout.layoutInput.text.length
                                for (span in mappedSpans) {
                                    val s = span.transformedStart.coerceIn(0, maxIdx - 1)
                                    val line = layout.getLineForOffset(s)
                                    val lineCenterY = (layout.getLineTop(line) + layout.getLineBottom(line)) * 0.5f
                                    val leftBox = layout.getBoundingBox(s)
                                    val glyphX = (leftBox.left + capsuleSidePx).roundToInt()
                                    val glyphY = (lineCenterY - glyphSizePx * 0.5f).roundToInt()
                                    Box(
                                        modifier = Modifier.offset { IntOffset(glyphX, glyphY) },
                                    ) {
                                        PromptCapsuleGlyphIcon(
                                            capsule = span.ref.capsule,
                                            size = glyphSizeDp,
                                            ink = colors.inkReading,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
        )
    }
}
