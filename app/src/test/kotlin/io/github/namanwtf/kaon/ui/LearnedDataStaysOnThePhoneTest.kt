package io.github.namanwtf.kaon.ui

import io.github.namanwtf.kaon.keyboard.emoji.EmojiStore
import io.github.namanwtf.kaon.vault.Vault
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What Kaon learned does not move to another phone: no cloud backup (allowBackup is false) and, from Android 12, where a
 * device-to-device transfer ignores allowBackup, data extraction rules that leave out the learned files and the emoji history.
 */
class LearnedDataStaysOnThePhoneTest {
    private fun xml(path: String): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(repoFile(path)).documentElement

    private val android = "http://schemas.android.com/apk/res/android"

    @Test
    fun theManifestHasNoBackupAndPointsAtTheRules() {
        val app = xml("app/src/main/AndroidManifest.xml").getElementsByTagName("application").item(0) as Element
        assertEquals("false", app.getAttributeNS(android, "allowBackup"))
        assertEquals("@xml/data_extraction_rules", app.getAttributeNS(android, "dataExtractionRules"))
    }

    @Test
    fun learnedFilesAndEmojiHistoryAreLeftOutOfCloudBackupAndDeviceTransfer() {
        val rules = xml("app/src/main/res/xml/data_extraction_rules.xml")
        for (section in listOf("cloud-backup", "device-transfer")) {
            val parts = rules.getElementsByTagName(section)
            assertEquals(1, parts.length, section)
            val excludes = (parts.item(0) as Element).getElementsByTagName("exclude").let { list ->
                (0 until list.length).map { (list.item(it) as Element).let { e -> e.getAttribute("domain") to e.getAttribute("path") } }
            }
            assertTrue("file" to "${Vault.FOLDER}/" in excludes, "$section: $excludes")
            assertTrue("sharedpref" to "${EmojiStore.FILE_NAME}.xml" in excludes, "$section: $excludes")
            // the copy of the look and layout settings for before the first unlock, in device-protected storage
            assertTrue("device_sharedpref" to "${io.github.namanwtf.kaon.directboot.BeforeUnlock.FILE_NAME}.xml" in excludes, "$section: $excludes")
            val includes = (parts.item(0) as Element).getElementsByTagName("include")
            assertEquals(0, includes.length, "$section: nothing is added back")
        }
    }
}
