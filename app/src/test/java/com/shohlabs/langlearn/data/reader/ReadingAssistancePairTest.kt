package com.shohlabs.langlearn.data.reader

import com.shohlabs.langlearn.domain.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ReadingAssistancePairTest {
    @Test fun eachPairBothDirectionsNeverUseSuggestedOrWrongLanguageResult() = runBlocking {
        val words = mapOf(Language.TAJIK to "китоб", Language.ENGLISH to "book",
            Language.RUSSIAN to "книга", Language.UZBEK to "kitob")
        for (mode in DictionaryMode.entries) for (source in mode.languages) {
            val target = mode.translationTarget(source)
            val wrong = Language.entries.first { it !in mode.languages }
            val hit = SearchResult(2L, source, words.getValue(source), null, "")
            val other = SearchResult(1L, wrong, hit.headword, null, "")
            val result = ReadingAssistance.translateInPair(hit.headword, mode, source,
                search = { _, received ->
                    assertEquals(mode, received)
                    SearchOutcome(hit.headword, listOf(other,hit), mode.languages, DictionaryMode.UZ_EN)
                },
                detail = { id, received ->
                    assertEquals(mode, received);assertEquals(2L,id)
                    EntryDetail(Entry(id, source, hit.headword, null, 1, null),
                        mapOf(target to listOf(Translation(3L, wrong, "WRONG", null, null),
                            Translation(4L,target,words.getValue(target),null,null))),
                        emptyList())
                })
            assertEquals(words.getValue(target), result?.summary)
            assertEquals(source, result?.detail?.entry?.language)
        }
    }
    @Test fun stemUsesExactAdmittedEntryIdentityAndNotFuzzyOrModeFallback() = runBlocking {
        val mode=DictionaryMode.TJ_EN
        val hit=SearchResult(2L,Language.ENGLISH,"book",null,"")
        val detail=EntryDetail(Entry(2L,Language.ENGLISH,"book",null,1,null),
            mapOf(Language.TAJIK to listOf(Translation(3L,Language.TAJIK,"китоб",null,null))),emptyList())
        for (kind in listOf(SearchMatchType.STEM,SearchMatchType.FUZZY)) {
            val result=ReadingAssistance.translateInPair("books",mode,Language.ENGLISH,
                search={_,_->SearchOutcome("books",listOf(hit),mode.languages,DictionaryMode.UZ_EN,kind)},
                detail={_,_->detail})
            assertEquals(if(kind==SearchMatchType.STEM) "китоб" else null,result?.summary)
        }
    }
    @Test fun unavailableOrMismatchedResultCannotCrossPairOrIdentity() = runBlocking {
        val mode=DictionaryMode.TJ_EN
        val hit=SearchResult(2L,Language.ENGLISH,"book",null,"")
        var calls=0
        val notFound=ReadingAssistance.translateInPair("book",mode,Language.ENGLISH,
            search={_,q ->calls++;assertEquals(mode,q);SearchOutcome("book",emptyList(),emptySet(),DictionaryMode.UZ_EN)},
            detail={_,_->error("must not fetch suggested mode")})
        assertNull(notFound);assertEquals(1,calls)
        val invalidLanguage=ReadingAssistance.translateInPair("book",mode,Language.UZBEK,
            search={_,_->error("outside source")},detail={_,_->error("outside detail")})
        assertNull(invalidLanguage)
        for (wrongEntry in listOf(Entry(8L,Language.ENGLISH,"book",null,1,null),
            Entry(2L,Language.UZBEK,"book",null,1,null), Entry(2L,Language.ENGLISH,"other",null,1,null))) {
            assertNull(ReadingAssistance.translateInPair("book",mode,
                search={_,_->SearchOutcome("book",listOf(hit),mode.languages,null)},
                detail={_,_->EntryDetail(wrongEntry,mapOf(Language.TAJIK to listOf(
                    Translation(3L,Language.TAJIK,"китоб",null,null))),emptyList())}))
        }
        assertNull(ReadingAssistance.translateInPair("book",mode,
            search={_,_->SearchOutcome("book",listOf(hit),mode.languages,DictionaryMode.UZ_EN)},
            detail={_,_->EntryDetail(Entry(2L,Language.ENGLISH,"book",null,1,null),
                mapOf(Language.UZBEK to listOf(Translation(3L,Language.UZBEK,"kitob",null,null))),emptyList())}))
    }
}
