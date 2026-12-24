package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Twin of `AntigravityData` `RemoteControlPairingTests`. */
class RemoteControlPairingTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS
    private val ours = "https://antigravity.google.com/r/11111111-2222-3333-4444-555555555555"
    private val lan = "pocketion://pair?url=https%3A%2F%2F192.0.2.10%3A42100&csrf=abc"
    private val foreign = "https://example.com/menu"

    @Test
    fun everySentenceTakesThePathFromOneConstant() {
        assertEquals("Settings → Environments", RemoteControlPairingGuide.PATH)
        assertEquals("Antigravity → Settings → Environments", RemoteControlPairingGuide.FULL_PATH)
        for (language in AppLanguage.entries) {
            assertTrue(RemoteControlPairingGuide.FULL_PATH in RemoteControlPairingGuide.welcome(language))
            assertTrue(RemoteControlPairingGuide.FULL_PATH in RemoteControlPairingGuide.pasteLink(language))
            assertEquals(RemoteControlPairingGuide.PATH, RemoteControlPairingGuide.steps(language).first().text)
        }
    }

    @Test
    fun english() {
        assertEquals(
            "On your computer: Antigravity → Settings → Environments. Scan the code there.",
            RemoteControlPairingGuide.welcome(en),
        )
        assertEquals("On your computer, in Antigravity", RemoteControlPairingGuide.stepsTitle(en))
        assertEquals(
            listOf(
                RemoteControlPairingGuide.Step("Settings → Environments", "Environments"),
                RemoteControlPairingGuide.Step("Turn on Remote Control", "Remote Control"),
                RemoteControlPairingGuide.Step("Scan the code next to Device name", "Device name"),
            ),
            RemoteControlPairingGuide.steps(en),
        )
        assertEquals("From “copy link” next to the code", RemoteControlPairingGuide.linkHint(en))
        assertEquals(
            "Paste the link from Antigravity → Settings → Environments, next to the QR code.",
            RemoteControlPairingGuide.pasteLink(en),
        )
        assertEquals("Turn Remote Control off there to end the access.", RemoteControlPairingGuide.endAccess(en))
        assertEquals("Allow the camera in Settings", RemoteControlPairingGuide.allowCamera(en))
    }

    @Test
    fun chineseKeepsTheNamesThatAreOnTheComputerInEnglish() {
        assertEquals(
            "在电脑上打开 Antigravity → Settings → Environments，扫描那里的二维码。",
            RemoteControlPairingGuide.welcome(zh),
        )
        assertEquals("在电脑上的 Antigravity 里", RemoteControlPairingGuide.stepsTitle(zh))
        assertEquals(
            listOf(
                RemoteControlPairingGuide.Step("Settings → Environments", "Environments"),
                RemoteControlPairingGuide.Step("打开 Remote Control", "Remote Control"),
                RemoteControlPairingGuide.Step("扫描 Device name 旁边的二维码", "Device name"),
            ),
            RemoteControlPairingGuide.steps(zh),
        )
        assertEquals("点二维码旁边的 copy link 复制", RemoteControlPairingGuide.linkHint(zh))
        assertEquals(
            "粘贴 Antigravity → Settings → Environments 里二维码旁边的链接。",
            RemoteControlPairingGuide.pasteLink(zh),
        )
        assertEquals("在电脑上关闭 Remote Control 即可停止访问。", RemoteControlPairingGuide.endAccess(zh))
        assertEquals("在系统设置里允许使用相机", RemoteControlPairingGuide.allowCamera(zh))
    }

    @Test
    fun theNameToLookForIsInItsRowAndNoArrowIsReadAloud() {
        for (step in AppLanguage.entries.flatMap(RemoteControlPairingGuide::steps)) {
            assertTrue(step.name in step.text)
            assertFalse("→" in step.spoken)
        }
    }

    @Test
    fun ourCodeWithANetworkConnects() {
        for (code in listOf(ours, lan)) {
            val scan = PairingScan().reading("  $code\n", isNetworkReachable = true)
            assertEquals(code, scan.codeToPair)
            assertNull(scan.notice)
        }
    }

    @Test
    fun aCodeOfAnotherAppSaysSoAndTheScannerGoesOnLooking() {
        val scan = PairingScan().reading(foreign, isNetworkReachable = true)
        assertEquals(PairingScan(notice = PairingScan.Notice.FOREIGN_CODE), scan)
        assertNull(scan.codeToPair)
        assertEquals("This isn’t an Antigravity code", PairingScan.Notice.FOREIGN_CODE.text(en))
        assertEquals("这不是 Antigravity 的二维码", PairingScan.Notice.FOREIGN_CODE.text(zh))
        assertEquals(ours, scan.reading(ours, isNetworkReachable = true).codeToPair)
    }

    @Test
    fun withoutANetworkTheCodeIsKeptAndRetryTakesItFromThere() {
        val kept = PairingScan().reading(ours, isNetworkReachable = false)
        assertEquals(PairingScan(code = ours, notice = PairingScan.Notice.NO_NETWORK), kept)
        assertNull(kept.codeToPair)
        assertEquals("No internet connection", PairingScan.Notice.NO_NETWORK.text(en))
        assertEquals("无网络连接", PairingScan.Notice.NO_NETWORK.text(zh))
        assertEquals(kept, kept.retrying(isNetworkReachable = false))
        assertEquals(ours, kept.retrying(isNetworkReachable = true).codeToPair)
    }

    @Test
    fun aPictureGivesOursFirstOrWhyThereIsNone() {
        assertEquals(ours, PairingScan().reading(listOf(foreign, ours), isNetworkReachable = true).codeToPair)
        assertEquals(
            PairingScan.Notice.FOREIGN_CODE,
            PairingScan().reading(listOf(foreign), isNetworkReachable = true).notice,
        )
        assertEquals(
            PairingScan.Notice.PICTURE_WITHOUT_CODE,
            PairingScan().reading(listOf(" "), isNetworkReachable = true).notice,
        )
        assertEquals("Couldn’t read the picture", PairingScan.Notice.PICTURE_UNREADABLE.text(en))
        assertEquals("无法读取图片", PairingScan.Notice.PICTURE_UNREADABLE.text(zh))
    }

    @Test
    fun nothingTypedChangesNothing() {
        val scan = PairingScan(code = ours, notice = PairingScan.Notice.NO_NETWORK)
        assertEquals(scan, scan.reading(" \n", isNetworkReachable = true))
        assertFalse(PairingScan.isAntigravityCode("  "))
        assertEquals(PairingScan(), PairingScan().retrying(isNetworkReachable = true))
    }

    @Test
    fun thePictureGivesWayToLargeTextDownTo200() {
        assertEquals(300f, RemoteControlPairingGuide.pictureHeight(0.8f))
        assertEquals(300f, RemoteControlPairingGuide.pictureHeight(1f))
        assertEquals(250f, RemoteControlPairingGuide.pictureHeight(1.5f))
        assertEquals(200f, RemoteControlPairingGuide.pictureHeight(2f))
        assertEquals(200f, RemoteControlPairingGuide.pictureHeight(3.1f))
    }
}
