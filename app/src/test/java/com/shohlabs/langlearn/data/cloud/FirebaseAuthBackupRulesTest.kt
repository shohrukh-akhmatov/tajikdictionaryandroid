package com.shohlabs.langlearn.data.cloud

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Regression guard on the actual Android rule resources, not an OS backup test. */
class FirebaseAuthBackupRulesTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private fun source(path: String): File =
        listOf(File("src/main/$path"), File("app/src/main/$path"))
            .firstOrNull(File::isFile) ?: error("Missing Android source resource: $path")

    private fun xml(path: String): Element = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(source(path)).documentElement

    private fun children(element: Element): List<Element> =
        (0 until element.childNodes.length).mapNotNull { element.childNodes.item(it) as? Element }

    private fun entries(section: Element, tag: String): Set<Pair<String, String>> =
        children(section).filter { it.tagName == tag }
            .map { it.getAttribute("domain") to it.getAttribute("path") }.toSet()

    private fun assertCredentialPolicy(section: Element) {
        assertEquals(setOf("sharedpref" to "."), entries(section, "include"))
        assertEquals(setOf(
            "sharedpref" to "dictionary_db.xml",
            // FirebaseAuthSession.PREFS_NAME + .xml, not a credential value.
            "sharedpref" to "firebase_auth_session_v1.xml",
        ), entries(section, "exclude"))
    }

    @Test
    fun manifestActuallyUsesBothRuleResources() {
        val application = children(xml("AndroidManifest.xml")).single { it.tagName == "application" }
        assertEquals("true", application.getAttributeNS(android, "allowBackup"))
        assertEquals("@xml/backup_rules", application.getAttributeNS(android, "fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", application.getAttributeNS(android, "dataExtractionRules"))
    }

    @Test
    fun legacyFullBackupExcludesAnonymousCredentialsAndRetainsOtherPolicy() {
        val root = xml("res/xml/backup_rules.xml")
        assertEquals("full-backup-content", root.tagName)
        assertCredentialPolicy(root)
    }

    @Test
    fun modernCloudAndDeviceTransferBothExcludeAnonymousCredentials() {
        val root = xml("res/xml/data_extraction_rules.xml")
        assertEquals("data-extraction-rules", root.tagName)
        assertTrue(children(root).map { it.tagName }.containsAll(listOf("cloud-backup", "device-transfer")))
        for (name in listOf("cloud-backup", "device-transfer")) {
            assertCredentialPolicy(children(root).single { it.tagName == name })
        }
    }
}
