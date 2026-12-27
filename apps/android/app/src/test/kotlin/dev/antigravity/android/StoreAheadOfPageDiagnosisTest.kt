package dev.antigravity.android

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.components.PocketIonInkButton
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Temporary: says in the log of GitHub why two tests of Home came and went. Goes with the next commit. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class StoreAheadOfPageDiagnosisTest {

    private val workerHasTheChange = CountDownLatch(1)

    /** Before Compose listens: the worker stops between taking a change and telling the page about it. */
    @get:Rule(order = 0)
    val slowWorker = object : ExternalResource() {
        private var handle: ObserverHandle? = null

        override fun before() {
            handle = Snapshot.registerApplyObserver { _, _ ->
                if (Thread.currentThread().name == WORKER) {
                    workerHasTheChange.countDown()
                    Thread.sleep(HOLD_MS)
                }
            }
        }

        override fun after() {
            handle?.dispose()
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    /** Like the pull on Home: a worker writes the store, the test looks into the store and then at the page. */
    @Test
    fun theStoreHasItBeforeThePage() {
        val store = MutableStateFlow("")
        composeRule.setContent {
            LaunchedEffect(Unit) { store.collect { if (it == ROW) Thread.sleep(HOLD_MS) } }
            val shown by store.collectAsState()
            if (shown == ROW) Text(ROW, Modifier.testTag(ROW))
        }
        composeRule.waitForIdle()
        val worker = thread(name = "store") { store.value = ROW }
        composeRule.waitUntil(5_000L) { store.value == ROW }
        composeRule.waitForIdle()
        val early = isShown(ROW)
        worker.join()
        fail("REPORT store first: right after waitForIdle displayed=$early, when the worker is done displayed=${isShown(ROW)}")
    }

    /** Like the project picker: a worker that is still busy with the choice before takes the change of the tap with it. */
    @Test
    fun aWorkerTakesTheTapWithIt() {
        composeRule.setContent {
            AntigravityTheme {
                var isOpen by remember { mutableStateOf(false) }
                Column {
                    PocketIonInkButton("Open", { isOpen = true }, Modifier.testTag("open"))
                    if (isOpen) Text(ROW, Modifier.testTag(ROW))
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open").performClick()
        val worker = thread(name = WORKER) { Snapshot.sendApplyNotifications() }
        val hasTaken = workerHasTheChange.await(2, TimeUnit.SECONDS)
        val early = isShown(ROW)
        worker.join()
        fail("REPORT tap: worker took it=$hasTaken, meanwhile displayed=$early, when the worker is done displayed=${isShown(ROW)}")
    }

    private fun isShown(tag: String): Boolean = composeRule.onNodeWithTag(tag).isDisplayed()

    private companion object {
        const val WORKER = "worker"
        const val ROW = "row"
        const val HOLD_MS = 1_000L
    }
}
