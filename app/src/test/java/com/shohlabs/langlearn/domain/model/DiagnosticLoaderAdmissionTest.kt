package com.shohlabs.langlearn.domain.model

import org.junit.Assert.*
import org.junit.Test

class DiagnosticLoaderAdmissionTest {
    private fun dualItem(id: String = "d", accepted: String = """["go","went"]""") =
        """{"id":"$id","level":"A1","prompt":"___","blanks":[{"role":"grammar","accepted":$accepted}]}"""

    private fun item(id: String, accepted: String = """["yes"]""") =
        """{"id":"$id","level":"A1","accepted":$accepted}"""

    private fun bank(
        dual: String = dualItem(), morph: String = item("m"),
        vocab: String = item("v"), listen: String = item("l"),
    ) = """{"schema_version":1,"grammar_fields":[],"dual_cloze_items":[$dual],
        "morphology_items":[$morph],"exam_vocab_probes":[$vocab],"listening_items":[$listen]}"""

    private fun assertRejected(json: String) {
        val error = runCatching { DiagnosticLoader.parse(json) }.exceptionOrNull()
        assertTrue("Expected loader rejection", error is IllegalArgumentException)
    }

    @Test fun validAnswersAndOptionalCueDefaultsRemainUnchanged() {
        val payload = DiagnosticLoader.parse(bank(
            vocab = item("v", """[" Yes! ","colour"]""")))
        assertEquals(listOf("go", "went"), payload.dualClozeItems.single().blanks.single().accepted)
        assertEquals(listOf(" Yes! ", "colour"), payload.examVocabProbes.single().accepted)
        assertEquals("", payload.examVocabProbes.single().cueTg)
        assertEquals("", payload.listeningItems.single().firstLetterHint)
        val all: List<DiagnosticItem> = payload.dualClozeItems +
            payload.morphologyItems + payload.examVocabProbes + payload.listeningItems
        assertEquals(setOf("d","m","v","l"), all.map { it.id }.toSet())
    }

    @Test fun duplicateOrBlankIdentityIsRejectedAcrossEveryModality() {
        assertRejected(bank(dual = dualItem(" ")))
        assertRejected(bank(morph = item("")))
        assertRejected(bank(vocab = item("d")))
        assertRejected(bank(listen = item("m")))
        assertRejected(bank(morph = item("m") + "," + item("m")))
        assertRejected(bank(listen = """{"level":"A1","accepted":["yes"]}"""))
    }

    @Test fun malformedOrUnusableAnswersAreRejectedInEveryRequiredGroup() {
        for (bad in listOf("[]", """[""]""", """["  ","yes"]""",
            """["..."]""", """["yes",null]""", """["yes",7]""", "\"yes\"")) {
            assertRejected(bank(dual = dualItem(accepted = bad)))
            assertRejected(bank(morph = item("m", bad)))
            assertRejected(bank(vocab = item("v", bad)))
            assertRejected(bank(listen = item("l", bad)))
        }
        assertRejected(bank(morph = """{"id":"m","level":"A1"}"""))
        assertRejected(bank(dual = """{"id":"d","level":"A1","blanks":[]}"""))
    }
}
