package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.core.json.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DiagnosticPlacementEngineTest {

    private fun diagnosticFile(): File = listOf(
        "../shared/dist/placement_diagnostic.json",
        "shared/dist/placement_diagnostic.json",
    ).map(::File).first { it.exists() }

    private fun vectorsFile(): File = listOf(
        "../shared/spec/placement_vectors.json",
        "shared/spec/placement_vectors.json",
    ).map(::File).first { it.exists() }

    @Test
    fun loadsFastAndMatchesAllSharedGoldenVectors() {
        val t0 = System.nanoTime()
        val payload = DiagnosticLoader.parse(diagnosticFile().inputStream())
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000
        assertTrue("Expected fast lazy load, took ${elapsedMs}ms", elapsedMs < 500)
        assertEquals(12, payload.grammarFields.size)
        assertEquals(58, payload.grammarFields.flatMap { it.units }.distinct().size)

        // Ensure zero blacklisted synthetic clips en_sentence_89..200
        val blacklistRe = Regex("en_sentence_(\\d+)\\b")
        for (l in payload.listeningItems) {
            val match = blacklistRe.find(l.audioFile)
            if (match != null) {
                val n = match.groupValues[1].toInt()
                assertFalse("Blacklisted clip ${l.audioFile}", n in 89..200)
            }
        }

        val vecRoot = MiniJson.asObj(MiniJson.parse(vectorsFile().readText(Charsets.UTF_8)))
        val vectors = MiniJson.asArr(vecRoot["vectors"])
        assertEquals(5, vectors.size)

        for (rawVec in vectors) {
            val v = MiniJson.asObj(rawVec)
            val id = MiniJson.asStr(v["id"]).orEmpty()
            val mode = if (MiniJson.asStr(v["mode"]) == "QUICK") DiagnosticMode.QUICK else DiagnosticMode.FULL
            val skipListening = MiniJson.asBool(v["skip_listening"]) ?: false
            val responses = MiniJson.asArr(v["responses"]).map { rawResp ->
                val r = MiniJson.asObj(rawResp)
                DiagnosticRecordedResponse(
                    itemId = MiniJson.asStr(r["item_id"]).orEmpty(),
                    singleInput = MiniJson.asStr(r["input"]).orEmpty(),
                    blankInputs = MiniJson.asStrList(r["blanks"]),
                )
            }

            val report = DiagnosticPlacementEngine.evaluate(payload, mode, responses, skipListening)
            val exp = MiniJson.asObj(v["expected"])

            MiniJson.asStr(exp["grammarLevel"])?.let {
                assertEquals("$id grammarLevel", it, report.grammarLevel.code)
            }
            val gIn = MiniJson.asStrList(exp["grammarLevelIn"])
            if (gIn.isNotEmpty()) {
                assertTrue("$id grammarLevel ${report.grammarLevel.code} not in $gIn", report.grammarLevel.code in gIn)
            }
            MiniJson.asStr(exp["vocabLevel"])?.let {
                assertEquals("$id vocabLevel", it, report.vocabLevel.code)
            }
            val vIn = MiniJson.asStrList(exp["vocabLevelIn"])
            if (vIn.isNotEmpty()) {
                assertTrue("$id vocabLevel ${report.vocabLevel.code} not in $vIn", report.vocabLevel.code in vIn)
            }
            if (exp.containsKey("listeningLevel")) {
                assertEquals("$id listeningLevel", MiniJson.asStr(exp["listeningLevel"]), report.listeningLevel?.code)
            }
            MiniJson.asBool(exp["listeningSkipped"])?.let {
                assertEquals("$id listeningSkipped", it, report.listeningSkipped)
            }
            MiniJson.asBool(exp["ieltsHigh"])?.let {
                assertEquals("$id ieltsHigh", it, report.ieltsHigh)
            }
            MiniJson.asBool(exp["highCeilingReached"])?.let {
                assertEquals("$id highCeilingReached", it, report.highCeilingReached)
            }
            for (wf in MiniJson.asStrList(exp["mustIncludeWeakFields"])) {
                assertTrue("$id expected weak field $wf, got ${report.weakFields}", wf in report.weakFields)
            }
        }
    }

    @Test
    fun quickToFullUpgradeProducesZeroDuplicateIdsAndSlipConfirmationHoldsBand() {
        val payload = DiagnosticLoader.parse(diagnosticFile().inputStream())
        val quick = DiagnosticPlacementEngine.AdaptiveStepper(
            payload = payload,
            mode = DiagnosticMode.QUICK,
            anchor = DiagnosticAnchor.ADVANCED,
        )
        val seenIds = ArrayList<String>()
        while (true) {
            val item = quick.nextItem() ?: break
            seenIds.add(item.id)
            val resp = when (item) {
                is DiagnosticDualClozeItem -> DiagnosticRecordedResponse(
                    item.id,
                    blankInputs = item.blanks.map { it.accepted.first() },
                )
                is DiagnosticVocabProbe -> DiagnosticRecordedResponse(item.id, singleInput = item.accepted.first())
                is DiagnosticMorphologyItem -> DiagnosticRecordedResponse(item.id, singleInput = item.accepted.first())
                is DiagnosticListeningItem -> DiagnosticRecordedResponse(item.id, singleInput = item.accepted.first())
            }
            quick.submitResponse(item, resp)
        }
        assertEquals(seenIds.size, seenIds.distinct().size)

        val full = DiagnosticPlacementEngine.AdaptiveStepper(
            payload = payload,
            mode = DiagnosticMode.FULL,
            anchor = DiagnosticAnchor.ADVANCED,
            initialResponses = quick.recordedResponses(),
        )
        while (true) {
            val item = full.nextItem() ?: break
            assertFalse("Duplicate item ID ${item.id} when upgrading Quick->Full", item.id in seenIds)
            seenIds.add(item.id)
            full.submitResponse(item, DiagnosticRecordedResponse(item.id))
        }
    }

    @Test
    fun fullPracticeOffersAtLeastThreeDifferentListeningItemsEvenWithNoAnswers() {
        val bank = diagnosticFile().inputStream().use(DiagnosticLoader::parse)
        DiagnosticAnchor.entries.forEach { anchor ->
            val session = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.FULL, anchor)
            val listening = mutableSetOf<String>()
            while (true) {
                val item = session.nextItem() ?: break
                if (item is DiagnosticListeningItem) listening.add(item.id)
                session.submitResponse(item, DiagnosticRecordedResponse(item.id))
            }
            assertTrue("$anchor produced only ${listening.size} listening items", listening.size >= 3)
        }
        assertFalse(DiagnosticAnswerGrader.gradeBlank("later", bank.vocabById.getValue("VP-01").accepted, false))
        assertFalse(DiagnosticAnswerGrader.gradeBlank("departs", bank.vocabById.getValue("VP-05").accepted, false))
    }

    private fun correctResponse(item: DiagnosticItem): DiagnosticRecordedResponse = when (item) {
        is DiagnosticDualClozeItem -> DiagnosticRecordedResponse(item.id,
            singleInput = item.blanks.first().accepted.first(),
            blankInputs = item.blanks.map { it.accepted.first() })
        is DiagnosticMorphologyItem -> DiagnosticRecordedResponse(item.id, item.accepted.first())
        is DiagnosticVocabProbe -> DiagnosticRecordedResponse(item.id, item.accepted.first())
        is DiagnosticListeningItem -> DiagnosticRecordedResponse(item.id, item.accepted.first())
    }

    @Test
    fun advancedAnchorsBothDomainsAndMovesOnlyOnConfirmedEvidence() {
        val bank = diagnosticFile().inputStream().use(DiagnosticLoader::parse)
        val quick = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.ADVANCED)
        val first = quick.nextItem()!!
        assertEquals("DC-24", first.id)
        quick.submitResponse(first, correctResponse(first))
        val second = quick.nextItem()!!
        assertEquals("DC-25", second.id)
        quick.submitResponse(second, correctResponse(second))
        val third = quick.nextItem()!!
        assertEquals("MR-17", third.id)
        quick.submitResponse(third, correctResponse(third))
        val fourth = quick.nextItem()!!
        assertEquals(5, fourth.band)
        quick.submitResponse(fourth, correctResponse(fourth))
        val firstVocab = quick.nextItem()!!
        assertEquals("VP-14", firstVocab.id)
        // Full diagnostic does not converge before its listening minimum.
        val full = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.FULL, DiagnosticAnchor.ADVANCED)
        repeat(12) {
            val item = full.nextItem()!!
            assertTrue(item is DiagnosticDualClozeItem || item is DiagnosticMorphologyItem)
            full.submitResponse(item, correctResponse(item))
        }
        val fullFirstVocab = full.nextItem()!!
        assertEquals("VP-14", fullFirstVocab.id)
        full.submitResponse(fullFirstVocab, correctResponse(fullFirstVocab))
        val secondVocab = full.nextItem()!!
        assertEquals(4, secondVocab.band)
        full.submitResponse(secondVocab, correctResponse(secondVocab))
        assertEquals(5, full.nextItem()!!.band)
    }

    @Test
    fun advancedGrammarOneSlipStaysAndTwoWrongDescendBeforeCap() {
        val bank = diagnosticFile().inputStream().use(DiagnosticLoader::parse)
        fun incorrectGrammar(item: DiagnosticDualClozeItem): DiagnosticRecordedResponse {
            val blanks = item.blanks.map { if (it.role == "grammar") "zzzzwrong" else it.accepted.first() }
            return DiagnosticRecordedResponse(item.id, blanks.first(), blanks)
        }
        val quick = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.ADVANCED)
        val first = quick.nextItem() as DiagnosticDualClozeItem
        quick.submitResponse(first, incorrectGrammar(first))
        val second = quick.nextItem() as DiagnosticDualClozeItem
        assertEquals(4, second.band)
        quick.submitResponse(second, incorrectGrammar(second))
        val third = quick.nextItem()!!
        assertEquals("MR-09", third.id)
        val recovery = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.ADVANCED)
        recovery.submitResponse(first, incorrectGrammar(first))
        recovery.submitResponse(second, correctResponse(second))
        assertEquals(4, recovery.nextItem()!!.band)
    }

    @Test
    fun starterConfirmsAtA0EvenWhenPreferredMorphologyHasNoA0() {
        val bank = diagnosticFile().inputStream().use(DiagnosticLoader::parse)
        val quick = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.STARTER)
        val first = quick.nextItem() as DiagnosticDualClozeItem
        quick.submitResponse(first, correctResponse(first))
        val second = quick.nextItem() as DiagnosticDualClozeItem
        // A single miss cancels ascent without changing band.
        val misses = second.blanks.map { if (it.role == "grammar") "zzzzwrong" else it.accepted.first() }
        quick.submitResponse(second, DiagnosticRecordedResponse(second.id, misses.first(), misses))
        assertEquals(0, quick.nextItem()!!.band)
        assertTrue(quick.nextItem() is DiagnosticDualClozeItem)
    }
}
