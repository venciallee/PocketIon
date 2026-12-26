package dev.antigravity.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDestructiveButton
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AppLanguage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every button there is, idle and working, light and dark, at 100 % and 200 %. The iPhone shows the same in `UE18_PARTS_BUTTONS`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PartsButtonsScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun light() = capture("light_100", isDark = false)

    @Test
    fun dark() = capture("dark_100", isDark = true)

    @Test
    fun lightAtTwiceTheTextSize() = capture("light_200", isDark = false, fontScale = 2f)

    @Test
    fun darkAtTwiceTheTextSize() = capture("dark_200", isDark = true, fontScale = 2f)

    @Test
    fun chinese() = capture("light_100_zh", isDark = false, language = AppLanguage.ZH_HANS)

    private fun capture(
        name: String,
        isDark: Boolean,
        fontScale: Float = 1f,
        language: AppLanguage = AppLanguage.ENGLISH,
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = isDark, language = language) { PartsButtonsGallery() }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("parts-buttons-gallery").captureRoboImage("build/outputs/android_parts/parts_buttons_$name.png")
    }
}

/** The same buttons in the same order as on the iPhone. All words are made up. */
@Composable
internal fun PartsButtonsGallery() {
    val style = LocalPocketIonStyle.current
    Column(
        modifier = Modifier
            .testTag("parts-buttons-gallery")
            .fillMaxWidth()
            .background(style.colors.canvasObsidian)
            .padding(style.spacing.s16),
        verticalArrangement = Arrangement.spacedBy(style.spacing.s12),
    ) {
        PocketIonButtonSize.entries.forEach { size ->
            GalleryLine {
                val save = tr("Save", "保存")
                PocketIonPrimaryButton(text = save, onClick = {}, size = size)
                PocketIonPrimaryButton(text = save, onClick = {}, size = size, isLoading = true)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PocketIonPrimaryButton(text = save, onClick = {}, size = size, enabled = false)
                    Text(
                        text = tr("Write a prompt first", "先写提示词"),
                        style = style.typography.secondary,
                        color = style.colors.inkSecondary,
                    )
                }
            }
        }
        GalleryLine {
            val retry = tr("Retry", "重试")
            PocketIonSecondaryButton(text = retry, onClick = {}, size = PocketIonButtonSize.SMALL_40)
            PocketIonSecondaryButton(text = retry, onClick = {}, size = PocketIonButtonSize.SMALL_40, isLoading = true)
        }
        GalleryLine {
            val delete = tr("Delete", "删除")
            PocketIonDestructiveButton(text = delete, onClick = {}, size = PocketIonButtonSize.SMALL_40)
            PocketIonDestructiveButton(text = delete, onClick = {}, size = PocketIonButtonSize.SMALL_40, isLoading = true)
        }
        GalleryLine {
            val cancel = tr("Cancel", "取消")
            PocketIonTextActionButton(text = cancel, onClick = {})
            PocketIonTextActionButton(text = cancel, onClick = {}, isLoading = true)
        }
        GalleryLine {
            val refresh = tr("Refresh", "刷新")
            PocketIonTopBarIconButton(icon = Icons.Rounded.Refresh, contentDescription = refresh, onClick = {})
            PocketIonTopBarIconButton(icon = Icons.Rounded.Refresh, contentDescription = refresh, onClick = {}, isLoading = true)
        }
        listOf(false, true).forEach { isWorking ->
            PocketIonPrimaryButton(
                text = tr("Save", "保存"),
                onClick = {},
                size = PocketIonButtonSize.MEDIUM_56,
                isLoading = isWorking,
                leadingIcon = Icons.Rounded.Send,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        PocketIonPrimaryButton(
            text = tr("Continue with GitHub", "连接 GitHub 并提交"),
            onClick = {},
            modifier = Modifier.width(200.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalleryLine(content: @Composable () -> Unit) {
    val spacing = LocalPocketIonStyle.current.spacing
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
        verticalArrangement = Arrangement.spacedBy(spacing.s8),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) { content() }
}
