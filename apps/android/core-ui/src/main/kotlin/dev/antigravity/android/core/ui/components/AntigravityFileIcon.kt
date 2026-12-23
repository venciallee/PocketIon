package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.shared.model.FileTypeIconKind
import dev.antigravity.shared.model.FileTypeIconResolver

/**
 * Container presentation modes for [AntigravityFileIcon] per Board 004 & Board 005:
 * - [BARE]: crisp icon glyph directly at `size` (for attachment chips & inline breadcrumbs).
 * - [CAPSULE]: `34×28dp` neutral capsule (`surfaceWell` fill + `1dp` `cardBorder`), `18dp` glyph centered.
 * - [ANDROID_ROW_BOX]: `40×40dp` rounded `12dp` neutral container (`androidIconBoxNeutral`), `22dp` glyph centered.
 *
 * Per Board 004, file icon carriers ALWAYS stay neutral — language colors stay inside the icon glyph
 * itself and never wash the container background, avoiding competition with the 7 semantic accent slots.
 */
enum class AntigravityFileIconContainer {
    BARE,
    CAPSULE,
    ANDROID_ROW_BOX,
}

/**
 * Deterministic filename classifiers matching Board 004 rules:
 * - `go.mod` / `go.sum` / `go.work` use the Material Icon Theme pink Go module icon (`#EC407A`).
 * - `*_test.go`, `*.test.ts`, `*Test.kt`, etc. keep their language icon while signaling a `test` tag.
 */
object AntigravityFileIconHelpers {
    fun isGoModuleFile(pathOrName: String): Boolean {
        val fileName = sanitizeFileName(pathOrName)
        return fileName == "go.mod" ||
            fileName == "go.sum" ||
            fileName == "go.work" ||
            fileName == "go.work.sum"
    }

    fun isTestFile(pathOrName: String): Boolean {
        val fileName = sanitizeFileName(pathOrName)
        return fileName.endsWith("_test.go") ||
            fileName.endsWith("_test.rs") ||
            fileName.endsWith("_test.py") ||
            fileName.startsWith("test_") ||
            fileName.endsWith("test.kt") ||
            fileName.endsWith("tests.kt") ||
            fileName.endsWith("test.swift") ||
            fileName.endsWith("tests.swift") ||
            fileName.contains(".test.") ||
            fileName.contains(".spec.")
    }

    private fun sanitizeFileName(raw: String): String =
        raw.trim()
            .removePrefix("@")
            .substringBefore('#')
            .substringBefore('?')
            .replace('\\', '/')
            .substringAfterLast('/')
            .lowercase()
}

/**
 * Material Icon Theme (MIT) file-type icon with 1:1 parity against Board 004 & iOS `AntigravityFileIconView`.
 *
 * Uses original MIT Material Icon Theme colors without recoloring or tinting the carrier, and clears
 * Compose semantics (`clearAndSetSemantics {}`) so decorative glyphs/monograms never leak into
 * TalkBack or UI test text matchers.
 */
@Composable
fun AntigravityFileIcon(
    path: String,
    modifier: Modifier = Modifier,
    isDirectory: Boolean = false,
    size: Dp = 18.dp,
    container: AntigravityFileIconContainer = AntigravityFileIconContainer.BARE,
) {
    val kind = remember(path, isDirectory) {
        FileTypeIconResolver.resolve(path, isDirectory = isDirectory)
    }
    val isGoMod = remember(path, isDirectory) {
        !isDirectory && AntigravityFileIconHelpers.isGoModuleFile(path)
    }
    AntigravityFileIcon(
        kind = kind,
        modifier = modifier,
        size = size,
        container = container,
        isGoModule = isGoMod,
    )
}

@Composable
fun AntigravityFileIcon(
    kind: FileTypeIconKind,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    container: AntigravityFileIconContainer = AntigravityFileIconContainer.BARE,
    isGoModule: Boolean = false,
) {
    val colors = LocalAntigravityColors.current
    val metrics = AntigravityDesignTokens.Metrics
    val radii = AntigravityDesignTokens.Radii

    when (container) {
        AntigravityFileIconContainer.BARE -> {
            Box(
                modifier = modifier
                    .size(size)
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                MitFileTypeGlyph(
                    kind = kind,
                    isGoModule = isGoModule,
                    glyphSize = size,
                )
            }
        }

        AntigravityFileIconContainer.CAPSULE -> {
            Surface(
                modifier = modifier
                    .size(width = metrics.iconBadgeWidth, height = metrics.iconBadgeHeight)
                    .clearAndSetSemantics {},
                shape = RoundedCornerShape(radii.iconCapsule),
                color = colors.surfaceWell,
                border = BorderStroke(metrics.iconBadgeBorderWidth, colors.cardBorder),
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    MitFileTypeGlyph(
                        kind = kind,
                        isGoModule = isGoModule,
                        glyphSize = metrics.iconBadgeFileGlyphSize,
                    )
                }
            }
        }

        AntigravityFileIconContainer.ANDROID_ROW_BOX -> {
            Box(
                modifier = modifier
                    .size(metrics.androidIconBoxSize)
                    .clip(RoundedCornerShape(radii.androidIconBox))
                    .background(colors.androidIconBoxNeutral)
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                MitFileTypeGlyph(
                    kind = kind,
                    isGoModule = isGoModule,
                    // The Go logo is wide and flat.
                    glyphSize = if (kind == FileTypeIconKind.GO || isGoModule) {
                        metrics.androidIconBoxWideGlyphSize
                    } else {
                        metrics.androidIconBoxFileGlyphSize
                    },
                )
            }
        }
    }
}

@Composable
private fun MitFileTypeGlyph(
    kind: FileTypeIconKind,
    isGoModule: Boolean,
    glyphSize: Dp,
) {
    val colors = LocalAntigravityColors.current
    val mitVector = remember(kind, isGoModule) {
        MaterialIconThemeVectors.forKind(kind = kind, isGoModule = isGoModule)
    }
    if (mitVector != null) {
        Image(
            imageVector = mitVector,
            contentDescription = null,
            modifier = Modifier.size(glyphSize),
        )
        return
    }

    // Neutral fallback for generic unknown files (Board 004: F.doc neutral document icon)
    if (kind == FileTypeIconKind.GENERIC) {
        Icon(
            imageVector = Icons.Rounded.Description,
            contentDescription = null,
            tint = colors.inkSecondary,
            modifier = Modifier.size(glyphSize),
        )
        return
    }

    // Folder uses neutral/warm folder icon
    if (kind == FileTypeIconKind.FOLDER) {
        Icon(
            imageVector = SolidGlyphs.Folder,
            contentDescription = null,
            tint = colors.inkSecondary,
            modifier = Modifier.size(glyphSize),
        )
        return
    }

    // Remaining specialized file kinds with original MIT-inspired palette colors
    val rgb = if (colors.isDark) kind.darkColorRgb else kind.lightColorRgb
    val accentColor = remember(rgb) { Color(0xFF000000L or rgb) }
    val label = kind.badgeLabel
    if (label != null) {
        val density = LocalDensity.current
        val scale = when (label.length) {
            1 -> 0.62f
            2 -> 0.48f
            else -> 0.36f
        }
        val glyphFontSize = with(density) { (glyphSize.value * scale).coerceAtLeast(6f).dp.toSp() }
        val letterSpacing = when {
            label.length >= 3 -> (-0.4).sp
            label.length == 2 -> (-0.15).sp
            else -> 0.sp
        }
        Text(
            text = label,
            color = accentColor,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
            style = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = glyphFontSize,
                lineHeight = glyphFontSize,
                letterSpacing = letterSpacing,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
            modifier = Modifier.padding(horizontal = 0.5.dp),
        )
    } else {
        Icon(
            imageVector = kind.toMaterialSymbol(),
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(glyphSize),
        )
    }
}

private fun FileTypeIconKind.toMaterialSymbol(): ImageVector = when (this) {
    FileTypeIconKind.SQL -> Icons.Rounded.Storage
    FileTypeIconKind.GIT -> Icons.Rounded.AccountTree
    FileTypeIconKind.BUILD -> Icons.Rounded.Build
    FileTypeIconKind.ENV -> Icons.Rounded.VpnKey
    FileTypeIconKind.LOCKFILE -> Icons.Rounded.Lock
    FileTypeIconKind.CONFIG -> Icons.Rounded.Tune
    FileTypeIconKind.CSV -> Icons.Rounded.TableChart
    FileTypeIconKind.IMAGE -> Icons.Rounded.Image
    FileTypeIconKind.VIDEO -> Icons.Rounded.Movie
    FileTypeIconKind.AUDIO -> Icons.Rounded.GraphicEq
    FileTypeIconKind.ARCHIVE -> Icons.Rounded.FolderZip
    FileTypeIconKind.DIFF -> Icons.Rounded.Difference
    FileTypeIconKind.LICENSE -> Icons.Rounded.Verified
    FileTypeIconKind.FOLDER -> SolidGlyphs.Folder
    else -> Icons.Rounded.Description
}

/**
 * Lazily constructed, zero-reallocation Compose [ImageVector] catalog sourced directly from
 * `material-extensions/vscode-material-icon-theme` (MIT License) per Board 004.
 */
internal object MaterialIconThemeVectors {
    fun forKind(kind: FileTypeIconKind, isGoModule: Boolean = false): ImageVector? = when {
        kind == FileTypeIconKind.GO && isGoModule -> goMod
        kind == FileTypeIconKind.GO -> go
        kind == FileTypeIconKind.TYPESCRIPT -> typescript
        kind == FileTypeIconKind.TSX -> reactTs
        kind == FileTypeIconKind.JSX -> reactJs
        kind == FileTypeIconKind.JAVASCRIPT -> javascript
        kind == FileTypeIconKind.SWIFT -> swift
        kind == FileTypeIconKind.KOTLIN -> kotlin
        kind == FileTypeIconKind.PYTHON -> python
        kind == FileTypeIconKind.RUST -> rust
        kind == FileTypeIconKind.YAML -> yaml
        kind == FileTypeIconKind.JSON -> json
        kind == FileTypeIconKind.MARKDOWN -> markdown
        kind == FileTypeIconKind.SHELL -> shell
        kind == FileTypeIconKind.DOCKER -> docker
        kind == FileTypeIconKind.PROTOBUF -> protobuf
        kind == FileTypeIconKind.HTML -> html
        kind == FileTypeIconKind.CSS -> css
        kind == FileTypeIconKind.VUE -> vue
        else -> null
    }

    private fun parseNodes(pathData: String) = PathParser().parsePathString(pathData).toNodes()

    /** Go source (`*.go`) — MIT Material Icon Theme `#00ACC1`. */
    private val go: ImageVector by lazy {
        buildGoVector(name = "mit_go", color = Color(0xFF00ACC1))
    }

    /** Go module (`go.mod` / `go.sum` / `go.work`) — MIT Material Icon Theme `#EC407A`. */
    private val goMod: ImageVector by lazy {
        buildGoVector(name = "mit_go_mod", color = Color(0xFFEC407A))
    }

    private fun buildGoVector(name: String, color: Color): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 32f,
            viewportHeight = 32f,
        ).apply {
            val fill = SolidColor(color)
            addPath(
                pathData = parseNodes(
                    "M2 12h4v2H2zm-2 4h6v2H0zm4 4h2v2H4zm16.954-5H14v3h3.239a4.42 4.42 0 0 1-3.531 2a2.65 2.65 0 0 1-2.053-.858a2.86 2.86 0 0 1-.628-2.28A4.515 4.515 0 0 1 15.292 13a2.73 2.73 0 0 1 1.749.584l2.962-1.185A5.6 5.6 0 0 0 15.292 10a7.526 7.526 0 0 0-7.243 6.5a5.614 5.614 0 0 0 5.659 6.5a7.526 7.526 0 0 0 7.243-6.5a6.4 6.4 0 0 0 .003-1.5",
                ),
                fill = fill,
            )
            addPath(
                pathData = parseNodes(
                    "M26.292 10a7.526 7.526 0 0 0-7.243 6.5a5.614 5.614 0 0 0 5.659 6.5a7.526 7.526 0 0 0 7.243-6.5a5.614 5.614 0 0 0-5.659-6.5m2.681 6.137A4.515 4.515 0 0 1 24.708 20a2.65 2.65 0 0 1-2.053-.858a2.86 2.86 0 0 1-.628-2.28A4.515 4.515 0 0 1 26.292 13a2.65 2.65 0 0 1 2.053.858a2.86 2.86 0 0 1 .628 2.28Z",
                ),
                fill = fill,
            )
        }.build()

    /** TypeScript (`*.ts`) — MIT Material Icon Theme `#0288D1`. */
    private val typescript: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_typescript",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 16f,
            viewportHeight = 16f,
        ).apply {
            addPath(
                pathData = parseNodes(
                    "M2 2v12h12V2zm4 6h3v1H8v4H7V9H6zm5 0h2v1h-2v1h1a1.003 1.003 0 0 1 1 1v1a1.003 1.003 0 0 1-1 1h-2v-1h2v-1h-1a1.003 1.003 0 0 1-1-1V9a1.003 1.003 0 0 1 1-1",
                ),
                fill = SolidColor(Color(0xFF0288D1)),
            )
        }.build()
    }

    /** JavaScript (`*.js`) — MIT Material Icon Theme `#FFCA28`. */
    private val javascript: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_javascript",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 16f,
            viewportHeight = 16f,
        ).apply {
            addPath(
                pathData = parseNodes(
                    "M2 2v12h12V2zm6 5h1v4.5a1.5 1.5 0 0 1-1.5 1.5h-1v-1h1a.5.5 0 0 0 .5-.5zm3 1h2v1h-2v1h1a1 1 0 0 1 1 1v1a1 1 0 0 1-1 1h-2v-1h2v-1h-1a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1",
                ),
                fill = SolidColor(Color(0xFFFFCA28)),
            )
        }.build()
    }

    /** TypeScript React (`*.tsx`) — MIT Material Icon Theme `#0288D1`. */
    private val reactTs: ImageVector by lazy {
        buildReactVector(name = "mit_react_ts", color = Color(0xFF0288D1))
    }

    /** JavaScript React (`*.jsx`) — MIT Material Icon Theme `#00BCD4`. */
    private val reactJs: ImageVector by lazy {
        buildReactVector(name = "mit_react_js", color = Color(0xFF00BCD4))
    }

    private fun buildReactVector(name: String, color: Color): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 32f,
            viewportHeight = 32f,
        ).apply {
            val fill = SolidColor(color)
            addPath(
                pathData = parseNodes(
                    "M16 12c7.444 0 12 2.59 12 4s-4.556 4-12 4s-12-2.59-12-4s4.556-4 12-4m0-2c-7.732 0-14 2.686-14 6s6.268 6 14 6s14-2.686 14-6s-6.268-6-14-6",
                ),
                fill = fill,
            )
            addPath(
                pathData = parseNodes("M16 14a2 2 0 1 0 2 2a2 2 0 0 0-2-2"),
                fill = fill,
            )
            addPath(
                pathData = parseNodes(
                    "M10.458 5.507c2.017 0 5.937 3.177 9.006 8.493c3.722 6.447 3.757 11.687 2.536 12.392a.9.9 0 0 1-.457.1c-2.017 0-5.938-3.176-9.007-8.492C8.814 11.553 8.779 6.313 10 5.608a.9.9 0 0 1 .458-.1m-.001-2A2.87 2.87 0 0 0 9 3.875C6.13 5.532 6.938 12.304 10.804 19c3.284 5.69 7.72 9.493 10.74 9.493A2.87 2.87 0 0 0 23 28.124c2.87-1.656 2.062-8.428-1.804-15.124c-3.284-5.69-7.72-9.493-10.74-9.493Z",
                ),
                fill = fill,
            )
            addPath(
                pathData = parseNodes(
                    "M21.543 5.507a.9.9 0 0 1 .457.1c1.221.706 1.186 5.946-2.536 12.393c-3.07 5.316-6.99 8.493-9.007 8.493a.9.9 0 0 1-.457-.1C8.779 25.686 8.814 20.446 12.536 14c3.07-5.316 6.99-8.493 9.007-8.493m0-2c-3.02 0-7.455 3.804-10.74 9.493C6.939 19.696 6.13 26.468 9 28.124a2.87 2.87 0 0 0 1.457.369c3.02 0 7.455-3.804 10.74-9.493C25.061 12.304 25.87 5.532 23 3.876a2.87 2.87 0 0 0-1.457-.369",
                ),
                fill = fill,
            )
        }.build()

    /** Swift (`*.swift`) — MIT Material Icon Theme `#FF6E40`. */
    private val swift: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_swift",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = parseNodes(
                    "M17.087 19.721c-2.36 1.36-5.59 1.5-8.86.1a13.8 13.8 0 0 1-6.23-5.32c.67.55 1.46 1 2.3 1.4c3.37 1.57 6.73 1.46 9.1 0c-3.37-2.59-6.24-5.96-8.37-8.71c-.45-.45-.78-1.01-1.12-1.51c8.28 6.05 7.92 7.59 2.41-1.01c4.89 4.94 9.43 7.74 9.43 7.74c.16.09.25.16.36.22c.1-.25.19-.51.26-.78c.79-2.85-.11-6.12-2.08-8.81c4.55 2.75 7.25 7.91 6.12 12.24c-.03.11-.06.22-.05.39c2.24 2.83 1.64 5.78 1.35 5.22c-1.21-2.39-3.48-1.65-4.62-1.17",
                ),
                fill = SolidColor(Color(0xFFFF6E40)),
            )
        }.build()
    }

    /** Kotlin (`*.kt` / `*.kts`) — MIT Material Icon Theme gradient `#7C4DFF → #D500F9 → #EF5350`. */
    private val kotlin: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_kotlin",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = parseNodes(
                    "M2.975 2.976v18.048h18.05v-.03l-4.478-4.511l-4.48-4.515l4.48-4.515l4.443-4.477z",
                ),
                fill = Brush.linearGradient(
                    0.0f to Color(0xFF7C4DFF),
                    0.5f to Color(0xFFD500F9),
                    1.0f to Color(0xFFEF5350),
                    start = Offset(2.847f, 21.379f),
                    end = Offset(21.122f, 2.899f),
                ),
            )
        }.build()
    }

    /** Python (`*.py`) — MIT Material Icon Theme `#0288D1` + `#FDD835`. */
    private val python: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_python",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = parseNodes(
                    "M9.86 2A2.86 2.86 0 0 0 7 4.86v1.68h4.29c.39 0 .71.57.71.96H4.86A2.86 2.86 0 0 0 2 10.36v3.781a2.86 2.86 0 0 0 2.86 2.86h1.18v-2.68a2.85 2.85 0 0 1 2.85-2.86h5.25c1.58 0 2.86-1.271 2.86-2.851V4.86A2.86 2.86 0 0 0 14.14 2zm-.72 1.61c.4 0 .72.12.72.71s-.32.891-.72.891c-.39 0-.71-.3-.71-.89s.32-.711.71-.711",
                ),
                fill = SolidColor(Color(0xFF0288D1)),
            )
            addPath(
                pathData = parseNodes(
                    "M17.959 7v2.68a2.85 2.85 0 0 1-2.85 2.859H9.86A2.85 2.85 0 0 0 7 15.389v3.75a2.86 2.86 0 0 0 2.86 2.86h4.28A2.86 2.86 0 0 0 17 19.14v-1.68h-4.291c-.39 0-.709-.57-.709-.96h7.14A2.86 2.86 0 0 0 22 13.64V9.86A2.86 2.86 0 0 0 19.14 7zM8.32 11.513l-.004.004l.038-.004zm6.54 7.276c.39 0 .71.3.71.89a.71.71 0 0 1-.71.71c-.4 0-.72-.12-.72-.71s.32-.89.72-.89",
                ),
                fill = SolidColor(Color(0xFFFDD835)),
            )
        }.build()
    }

    /** Rust (`*.rs` / `Cargo.toml`) — MIT Material Icon Theme `#FF7043`. */
    private val rust: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_rust",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 32f,
            viewportHeight = 32f,
        ).apply {
            addPath(
                pathData = parseNodes(
                    "m30 12l-4-2V6h-4l-2-4l-4 2l-4-2l-2 4H6v4l-4 2l2 4l-2 4l4 2v4h4l2 4l4-2l4 2l2-4h4v-4l4-2l-2-4ZM6 16a9.9 9.9 0 0 1 .842-4H10v8H6.842A9.9 9.9 0 0 1 6 16m10 10a9.98 9.98 0 0 1-7.978-4H16v-2h-2v-2h4c.819.819.297 2.308 1.179 3.37a1.89 1.89 0 0 0 1.46.63h3.34A9.98 9.98 0 0 1 16 26m-2-12v-2h4a1 1 0 0 1 0 2Zm11.158 6H24a2.006 2.006 0 0 1-2-2a2 2 0 0 0-2-2a3 3 0 0 0 3-3q0-.08-.004-.161A3.115 3.115 0 0 0 19.83 10H8.022a9.986 9.986 0 0 1 17.136 10",
                ),
                fill = SolidColor(Color(0xFFFF7043)),
            )
        }.build()
    }

    /** YAML (`*.yaml` / `*.yml`) — MIT Material Icon Theme `#FF5252`. */
    private val yaml: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_yaml",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = parseNodes(
                    "M13 9h5.5L13 3.5zM6 2h8l6 6v12c0 1.1-.9 2-2 2H6c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2m12 16v-2H9v2zm-4-4v-2H6v2z",
                ),
                fill = SolidColor(Color(0xFFFF5252)),
            )
        }.build()
    }

    /** JSON (`*.json`) — MIT Material Icon Theme `#F9A825`. */
    private val json: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_json",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 960f,
            viewportHeight = 960f,
        ).apply {
            group(translationY = 960f) {
                addPath(
                    pathData = parseNodes(
                        "M560-160v-80h120q17 0 28.5-11.5T720-280v-80q0-38 22-69t58-44v-14q-36-13-58-44t-22-69v-80q0-17-11.5-28.5T680-720H560v-80h120q50 0 85 35t35 85v80q0 17 11.5 28.5T840-560h40v160h-40q-17 0-28.5 11.5T800-360v80q0 50-35 85t-85 35zm-280 0q-50 0-85-35t-35-85v-80q0-17-11.5-28.5T120-400H80v-160h40q17 0 28.5-11.5T160-600v-80q0-50 35-85t85-35h120v80H280q-17 0-28.5 11.5T240-680v80q0 38-22 69t-58 44v14q36 13 58 44t22 69v80q0 17 11.5 28.5T280-240h120v80z",
                    ),
                    fill = SolidColor(Color(0xFFF9A825)),
                )
            }
        }.build()
    }

    /** Markdown (`*.md`) — MIT Material Icon Theme `#42A5F5`. */
    private val markdown: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_markdown",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 32f,
            viewportHeight = 32f,
        ).apply {
            addPath(
                pathData = parseNodes(
                    "m14 10l-4 3.5L6 10H4v12h4v-6l2 2l2-2v6h4V10zm12 6v-6h-4v6h-4l6 8l6-8z",
                ),
                fill = SolidColor(Color(0xFF42A5F5)),
            )
        }.build()
    }

    /** Shell script (`*.sh` / `*.zsh` / `*.bash`) — MIT Material Icon Theme `#FF7043`. */
    private val shell: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_shell",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 16f,
            viewportHeight = 16f,
        ).apply {
            addPath(
                pathData = parseNodes(
                    "M2 2a1 1 0 0 0-1 1v10c0 .554.446 1 1 1h12c.554 0 1-.446 1-1V3a1 1 0 0 0-1-1zm0 3h12v8H2zm1 2l2 2l-2 2l1 1l3-3l-3-3zm5 3.5V12h5v-1.5z",
                ),
                fill = SolidColor(Color(0xFFFF7043)),
            )
        }.build()
    }

    /** Docker (`Dockerfile` / `compose.yml`) — MIT Material Icon Theme `#0288D1`. */
    private val docker: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_docker",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = parseNodes(
                    "M21.81 10.25c-.06-.04-.56-.43-1.64-.43c-.28 0-.56.03-.84.08c-.21-1.4-1.38-2.11-1.43-2.14l-.29-.17l-.18.27c-.24.36-.43.77-.51 1.19c-.2.8-.08 1.56.33 2.21c-.49.28-1.29.35-1.46.35H2.62c-.34 0-.62.28-.62.63c0 1.15.18 2.3.58 3.38c.45 1.19 1.13 2.07 2 2.61c.98.6 2.59.94 4.42.94c.79 0 1.61-.07 2.42-.22c1.12-.2 2.2-.59 3.19-1.16A8.3 8.3 0 0 0 16.78 16c1.05-1.17 1.67-2.5 2.12-3.65h.19c1.14 0 1.85-.46 2.24-.85c.26-.24.45-.53.59-.87l.08-.24zm-17.96.99h1.76c.08 0 .16-.07.16-.16V9.5c0-.08-.07-.16-.16-.16H3.85c-.09 0-.16.07-.16.16v1.58c.01.09.07.16.16.16m2.43 0h1.76c.08 0 .16-.07.16-.16V9.5c0-.08-.07-.16-.16-.16H6.28c-.09 0-.16.07-.16.16v1.58c.01.09.07.16.16.16m2.47 0h1.75c.1 0 .17-.07.17-.16V9.5c0-.08-.06-.16-.17-.16H8.75c-.08 0-.15.07-.15.16v1.58c0 .09.06.16.15.16m2.44 0h1.77c.08 0 .15-.07.15-.16V9.5c0-.08-.06-.16-.15-.16h-1.77c-.08 0-.15.07-.15.16v1.58c0 .09.07.16.15.16M6.28 9h1.76c.08 0 .16-.09.16-.18V7.25c0-.09-.07-.16-.16-.16H6.28c-.09 0-.16.06-.16.16v1.57c.01.09.07.18.16.18m2.47 0h1.75c.1 0 .17-.09.17-.18V7.25c0-.09-.06-.16-.17-.16H8.75c-.08 0-.15.06-.15.16v1.57c0 .09.06.18.15.18m2.44 0h1.77c.08 0 .15-.09.15-.18V7.25c0-.09-.07-.16-.15-.16h-1.77c-.08 0-.15.06-.15.16v1.57c0 .09.07.18.15.18m0-2.28h1.77c.08 0 .15-.07.15-.16V5c0-.1-.07-.17-.15-.17h-1.77c-.08 0-.15.06-.15.17v1.56c0 .08.07.16.15.16m2.46 4.52h1.76c.09 0 .16-.07.16-.16V9.5c0-.08-.07-.16-.16-.16h-1.76c-.08 0-.15.07-.15.16v1.58c0 .09.07.16.15.16",
                ),
                fill = SolidColor(Color(0xFF0288D1)),
            )
        }.build()
    }

    /** Protobuf (`*.proto`) — MIT Material Icon Theme multi-ribbon. */
    private val protobuf: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_protobuf",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 32f,
            viewportHeight = 32f,
        ).apply {
            addPath(pathData = parseNodes("M16 27L2 19v-5l14 8z"), fill = SolidColor(Color(0xFF00BFA5)))
            addPath(pathData = parseNodes("m30 14l-14 8v5l14-8z"), fill = SolidColor(Color(0xFFFFEB3B)))
            addPath(pathData = parseNodes("M16 6L2 14v5l14-8z"), fill = SolidColor(Color(0xFFFF5722)))
            addPath(pathData = parseNodes("m30 19l-14-8V6l14 8z"), fill = SolidColor(Color(0xFF00E676)))
            addPath(pathData = parseNodes("M16 27L2 19v-5l14 8z"), fill = SolidColor(Color(0xFF03A9F4)))
        }.build()
    }

    /** HTML (`*.html`) — MIT Material Icon Theme `#E44D26`. */
    private val html: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_html",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = parseNodes("M4 3l1.45 16.2L12 21l6.55-1.8L20 3H4zm12.9 5.3H9.3l.2 2.2h7.2l-.55 6.1L12 17.8l-4.15-1.2l-.28-3.1h2.05l.15 1.55l2.23.6l2.23-.6l.23-2.55H7.65L7.1 6.3h9.98l-.18 2z"),
                fill = SolidColor(Color(0xFFE44D26)),
            )
        }.build()
    }

    /** CSS (`*.css`) — MIT Material Icon Theme `#42A5F5`. */
    private val css: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_css",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = parseNodes("M4 3l1.45 16.2L12 21l6.55-1.8L20 3H4zm12.8 5.2l-.7 8.1L12 17.5l-4.1-1.2l-.28-3.1h2.05l.15 1.55l2.18.6l2.18-.6l.23-2.55H7.55l-.18-2h7.2l.18-2H7.2l-.18-2h9.96l-.18 2z"),
                fill = SolidColor(Color(0xFF42A5F5)),
            )
        }.build()
    }

    /** Vue (`*.vue`) — MIT Material Icon Theme `#41B883` + `#35495E`. */
    private val vue: ImageVector by lazy {
        ImageVector.Builder(
            name = "mit_vue",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = parseNodes("M2 4h4l6 10.4L18 4h4L12 21.3L2 4z"),
                fill = SolidColor(Color(0xFF41B883)),
            )
            addPath(
                pathData = parseNodes("M6 4h3.7L12 8l2.3-4H18l-6 10.4L6 4z"),
                fill = SolidColor(Color(0xFF35495E)),
            )
        }.build()
    }
}
