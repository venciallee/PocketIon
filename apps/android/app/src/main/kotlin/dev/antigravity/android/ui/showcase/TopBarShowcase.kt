package dev.antigravity.android.ui.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.PocketIonHostMark
import dev.antigravity.android.core.ui.components.PocketIonHostPill
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.ui.chat.ConversationBarPlace
import dev.antigravity.android.ui.chat.ConversationBarTitle

/** Every use of the one top bar on one page, in the order of the iPhone's. Names and computers are made up. */
@Composable
fun TopBarShowcase(modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(style.colors.canvasObsidian)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .testTag("top-bar-showcase"),
        verticalArrangement = Arrangement.spacedBy(style.spacing.s8),
    ) {
        PocketIonTopAppBar(title = "Settings", onNavigateBack = {}, modifier = sample(1))
        PocketIonTopAppBar(title = "Features & What's New", onNavigateBack = {}, modifier = sample(2)) { ShareAndMore() }
        PocketIonTopAppBar(title = "开源许可与致谢", onNavigateBack = {}, modifier = sample(3))
        PocketIonTopAppBar(
            title = "Implementation Plan",
            subtitle = "Add rate limiter",
            onNavigateBack = {},
            modifier = sample(4),
        ) {
            BarButton(Icons.Rounded.Share, "Share")
        }
        PocketIonTopAppBar(title = "", onNavigateBack = {}, modifier = sample(5)) {
            BarButton(LineGlyphs.Edit, "Edit")
            BarButton(Icons.Rounded.MoreVert, "More")
        }
        PocketIonTopAppBar(
            title = "",
            titleStaysInBar = true,
            navigationIcon = { BarButton(Icons.Rounded.Menu, "Open sidebar") },
            titleContent = {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PocketIonHostPill(
                        name = "MacBook Pro",
                        word = null,
                        mark = PocketIonHostMark.DOT,
                        slot = PocketIonAccentSlot.EMERALD,
                        switchLabel = "Switch host",
                        animated = false,
                    )
                }
            },
            modifier = sample(6),
        ) {
            BarButton(LineGlyphs.Search, "Search")
        }
        ConversationSample(
            number = 7,
            place = ConversationBarPlace(
                label = "ledger-svc · MacBook Pro",
                project = "ledger-svc",
                computer = "MacBook Pro",
                branch = "feat/rate-limit",
            ),
        )
        ConversationSample(
            number = 8,
            place = ConversationBarPlace(
                label = "ledger-svc · Offline · MacBook Pro",
                project = "ledger-svc",
                computer = "MacBook Pro",
                state = "Offline",
            ),
        )
    }
}

@Composable
private fun ConversationSample(number: Int, place: ConversationBarPlace) {
    PocketIonTopAppBar(
        title = "",
        onNavigateBack = {},
        titleContent = {
            ConversationBarTitle(
                name = "Add a rate limiter to the transfers endpoint",
                place = place,
                isPopoverOpen = false,
                onPlaceClick = {},
                popover = {},
            )
        },
        modifier = sample(number),
    ) {
        BarButton(Icons.Rounded.MoreVert, "More options")
    }
}

@Composable
private fun ShareAndMore() {
    BarButton(Icons.Rounded.Share, "Share")
    BarButton(Icons.Rounded.MoreVert, "More")
}

@Composable
private fun BarButton(icon: ImageVector, description: String) {
    PocketIonTopBarIconButton(icon = icon, contentDescription = description, onClick = {})
}

private fun sample(number: Int): Modifier = Modifier.testTag("top-bar-sample-$number")
