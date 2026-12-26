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
        val quick = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.ADVANCED,
            routingPolicy = DiagnosticRoutingPolicy.ANCHORED)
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
        assertEquals("VP-19", firstVocab.id) // dual vocabulary evidence also moved to C1
    }

    @Test
    fun mixedDomainEvidenceDoesNotMoveTheOtherTargetOrCountBlankAsConfirmation() {
        val bank = diagnosticFile().inputStream().use(DiagnosticLoader::parse)
        fun mixed(item: DiagnosticDualClozeItem, grammarCorrect: Boolean, vocabAnswer: String? = null): DiagnosticRecordedResponse {
            val blanks = item.blanks.map {
                if (it.role == "grammar") {
                    if (grammarCorrect) it.accepted.first() else "zzzzwrong"
                } else vocabAnswer ?: it.accepted.first()
            }
            return DiagnosticRecordedResponse(item.id, blanks.first(), blanks)
        }
        // Grammar moves B2 -> C1, but vocabulary wrong then correct is not
        // confirmation. A later grammar-selected C1 probe must not rebase it.
        val mixedSession = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.ADVANCED,
            routingPolicy = DiagnosticRoutingPolicy.ANCHORED)
        val first = mixedSession.nextItem() as DiagnosticDualClozeItem
        mixedSession.submitResponse(first, mixed(first, true, "zzzzwrong"))
        val second = mixedSession.nextItem() as DiagnosticDualClozeItem
        mixedSession.submitResponse(second, mixed(second, true))
        val third = mixedSession.nextItem()!!
        mixedSession.submitResponse(third, correctResponse(third))
        val fourth = mixedSession.nextItem() as DiagnosticDualClozeItem
        assertEquals(5, fourth.band)
        mixedSession.submitResponse(fourth, correctResponse(fourth))
        assertEquals("VP-14", mixedSession.nextItem()!!.id)

        // Incorrect grammar causes a descent/cap; a vocab blank interrupts
        // its correct streak rather than moving its independent target.
        for (blank in listOf(true, false)) {
            val session = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.ADVANCED,
            routingPolicy = DiagnosticRoutingPolicy.ANCHORED)
            val a = session.nextItem() as DiagnosticDualClozeItem
            session.submitResponse(a, mixed(a, false))
            val b = session.nextItem() as DiagnosticDualClozeItem
            session.submitResponse(b, mixed(b, false, if (blank) "" else null))
            val lower = session.nextItem()!!
            assertEquals(3, lower.band)
            session.submitResponse(lower, DiagnosticRecordedResponse(lower.id, "zzzzwrong"))
            assertEquals(if (blank) "VP-14" else "VP-19", session.nextItem()!!.id)
        }
    }

    @Test
    fun advancedGrammarOneSlipStaysAndTwoWrongDescendBeforeCap() {
        val bank = diagnosticFile().inputStream().use(DiagnosticLoader::parse)
        fun incorrectGrammar(item: DiagnosticDualClozeItem): DiagnosticRecordedResponse {
            val blanks = item.blanks.map { if (it.role == "grammar") "zzzzwrong" else it.accepted.first() }
            return DiagnosticRecordedResponse(item.id, blanks.first(), blanks)
        }
        val quick = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.ADVANCED,
            routingPolicy = DiagnosticRoutingPolicy.ANCHORED)
        val first = quick.nextItem() as DiagnosticDualClozeItem
        quick.submitResponse(first, incorrectGrammar(first))
        val second = quick.nextItem() as DiagnosticDualClozeItem
        assertEquals(4, second.band)
        quick.submitResponse(second, incorrectGrammar(second))
        val third = quick.nextItem()!!
        assertEquals("MR-09", third.id)
        val recovery = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.ADVANCED,
            routingPolicy = DiagnosticRoutingPolicy.ANCHORED)
        recovery.submitResponse(first, incorrectGrammar(first))
        recovery.submitResponse(second, correctResponse(second))
        assertEquals(4, recovery.nextItem()!!.band)
    }

    @Test
    fun starterConfirmsAtA0EvenWhenPreferredMorphologyHasNoA0() {
        val bank = diagnosticFile().inputStream().use(DiagnosticLoader::parse)
        val quick = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.STARTER,
            routingPolicy = DiagnosticRoutingPolicy.ANCHORED)
        val first = quick.nextItem() as DiagnosticDualClozeItem
        quick.submitResponse(first, correctResponse(first))
        val second = quick.nextItem() as DiagnosticDualClozeItem
        // A single miss cancels ascent without changing band.
        val misses = second.blanks.map { if (it.role == "grammar") "zzzzwrong" else it.accepted.first() }
        quick.submitResponse(second, DiagnosticRecordedResponse(second.id, misses.first(), misses))
        assertEquals(0, quick.nextItem()!!.band)
        assertTrue(quick.nextItem() is DiagnosticDualClozeItem)
    }

    @Test
    fun sectionedPolicyOffersCompleteMinimumsWithBlankWrongOrCorrectResponses() {
        val bank = diagnosticFile().inputStream().use(DiagnosticLoader::parse)
        for (anchor in DiagnosticAnchor.entries) {
            for (mode in DiagnosticMode.entries) {
                for (answerKind in listOf("blank", "wrong", "right")) {
                    val session = DiagnosticPlacementEngine.AdaptiveStepper(bank, mode, anchor)
                    assertEquals(DiagnosticRoutingPolicy.SECTIONED, session.routingPolicy)
                    val items = mutableListOf<DiagnosticItem>()
                    repeat(session.totalTargetItems) {
                        val item = session.nextItem()!!
                        items.add(item)
                        val response = when (answerKind) {
                            "right" -> correctResponse(item)
                            else -> {
                                val text = if (answerKind == "blank") "" else "zzzzwrong"
                                if (item is DiagnosticDualClozeItem) DiagnosticRecordedResponse(item.id, text,
                                    item.blanks.map { text })
                                else DiagnosticRecordedResponse(item.id, text)
                            }
                        }
                        session.submitResponse(item, response)
                    }
                    assertEquals(items.size, items.map { it.id }.distinct().size)
                    val grammar = if (mode == DiagnosticMode.QUICK) 4 else 12
                    val vocab = if (mode == DiagnosticMode.QUICK) 5 else 10
                    assertTrue(items.take(grammar).all { it is DiagnosticDualClozeItem || it is DiagnosticMorphologyItem })
                    assertTrue(items.drop(grammar).take(vocab).all { it is DiagnosticVocabProbe })
                    assertEquals(if (mode == DiagnosticMode.QUICK) 0 else 6, items.count { it is DiagnosticListeningItem })
                    if (mode == DiagnosticMode.FULL && answerKind == "blank") {
                        // Both estimators retain their prior when no answer was provided.
                        assertEquals("LS-05", items[22].id)
                    }
                    assertEquals(null, session.nextItem())
                    assertTrue(session.canFinish())
                }
            }
        }
    }

    @Test
    fun sectionedBlankResetsStreakWithoutChangingAnchorAndListeningCanBeSkipped() {
        val bank = diagnosticFile().inputStream().use(DiagnosticLoader::parse)
        val session = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.FULL, DiagnosticAnchor.ADVANCED)
        assertFalse(session.skipListening())
        assertFalse(session.canFinish())
        val first = session.nextItem() as DiagnosticDualClozeItem
        session.submitResponse(first, correctResponse(first))
        val second = session.nextItem() as DiagnosticDualClozeItem
        session.submitResponse(second, DiagnosticRecordedResponse(second.id, "", second.blanks.map { "" }))
        val third = session.nextItem()!!
        assertEquals(4, third.band)
        session.submitResponse(third, correctResponse(third))
        val fourth = session.nextItem()!!
        assertEquals(4, fourth.band)
        session.submitResponse(fourth, correctResponse(fourth))
        assertEquals(5, session.nextItem()!!.band)
        repeat(18) {
            val item = session.nextItem()!!
            assertFalse(item is DiagnosticListeningItem)
            session.submitResponse(item, correctResponse(item))
        }
        assertTrue(session.nextItem() is DiagnosticListeningItem)
        assertFalse(session.canFinish())
        assertTrue(session.skipListening())
        assertTrue(session.canFinish())
        assertEquals(null, session.nextItem())
        assertEquals(22, session.recordedResponses().size)
    }

    @Test
    fun oldAnchoredBlankCapRemainsReplayCompatibleButNewRoundsDoNotCap() {
        val bank = diagnosticFile().inputStream().use(DiagnosticLoader::parse)
        val old = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.ADVANCED,
            routingPolicy = DiagnosticRoutingPolicy.ANCHORED)
        repeat(4) {
            val item = old.nextItem()!!
            old.submitResponse(item, DiagnosticRecordedResponse(item.id))
        }
        assertEquals(null, old.nextItem())
        val fresh = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK, DiagnosticAnchor.ADVANCED)
        repeat(4) {
            val item = fresh.nextItem()!!
            fresh.submitResponse(item, DiagnosticRecordedResponse(item.id))
        }
        assertTrue(fresh.nextItem() is DiagnosticVocabProbe)
    }

    @Test
    fun sectionedNullNextNeverConfirmsSparseOrWrongSectionCompletion() {
        val bank = diagnosticFile().inputStream().use(DiagnosticLoader::parse)
        val sparse = DiagnosticPlacementEngine.AdaptiveStepper(bank.copy(examVocabProbes = bank.examVocabProbes.take(4)),
            DiagnosticMode.QUICK)
        assertEquals(null, sparse.nextItem())
        assertFalse(sparse.skipListening())
        assertFalse(sparse.canFinish())
        val malformed = DiagnosticPlacementEngine.AdaptiveStepper(bank, DiagnosticMode.QUICK)
        bank.examVocabProbes.take(9).forEach { malformed.submitResponse(it, correctResponse(it)) }
        assertEquals(null, malformed.nextItem())
        assertFalse(malformed.canFinish())
        assertFalse(malformed.skipListening())
    }
}
