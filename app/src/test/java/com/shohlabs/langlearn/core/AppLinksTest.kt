package com.shohlabs.langlearn.core

import com.shohlabs.langlearn.domain.model.ChallengeCodeData
import com.shohlabs.langlearn.domain.model.ChallengeCodeMode
import com.shohlabs.langlearn.domain.model.ChallengeCodePlatform
import com.shohlabs.langlearn.domain.model.WeeklyChallengeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLinksTest {
    private val base = "https://jahon.web.app"
    private val invite = "$base/duel/K7M4PX?lang=en&fmt=classic"

    @Test fun canonicalDuelBuildersAndParserAreStrictAndAdultOnly() {
        val expected = AppLinkTarget.Duel("K7M4PX", "classic", null, legacy = false)
        assertEquals(expected, AppLinks.parse(invite))
        assertEquals(expected, AppLinks.parse("$base/duel/k7m-4px?fmt=classic&lang=en"))
        assertEquals(invite, AppLinks.canonicalDuelInviteUrl("k7m 4px", "classic", true))
        assertEquals(invite, AppLinks.canonicalDuelInviteUrl("K7M-4PX", "classic", true, "zb-abc123"))
        assertEquals(expected.copy(referral = "ZB-ABC123"), AppLinks.parse("$invite&ref=ZB-ABC123"))
        assertNull(AppLinks.canonicalDuelInviteUrl("K7M4PX", "classic", false))
        assertNull(AppLinks.canonicalDuelInviteUrl("K7M4PX", "unknown", true))
        assertNull(AppLinks.canonicalDuelInviteUrl("K7M4PX", "classic", true, "ZAB-123456"))
        for (format in listOf("escalating", "three_lives", "classic", "async_24h")) {
            assertEquals(AppLinkTarget.Duel("K7M4PX", format, null, false), AppLinks.parse("$base/duel/K7M4PX?lang=en&fmt=$format"))
        }
        for (invalid in listOf("K0M4PX", "K1M4PX", "KOM4PX", "KIM4PX", "KLM4PX", "KUM4PX", "K7M4P", "K7M4PXX", "\u041A7M4PX")) {
            assertNull(AppLinks.canonicalDuelInviteUrl(invalid, "classic", true))
            assertNull(AppLinks.parse("$base/duel/$invalid?lang=en&fmt=classic"))
        }
    }

    @Test fun rejectsSpoofedHostsMalformedPathsAndQueries() {
        for (invalid in listOf(
            "http://jahon.web.app/duel/K7M4PX?lang=en&fmt=classic",
            "https://jahon.web.app.evil/duel/K7M4PX?lang=en&fmt=classic",
            "https://evil@jahon.web.app/duel/K7M4PX?lang=en&fmt=classic",
            "https://jahon.web.app@evil/duel/K7M4PX?lang=en&fmt=classic",
            "https://jahon.web.app:8443/duel/K7M4PX?lang=en&fmt=classic",
            "https://jahon.web.app:443/duel/K7M4PX?lang=en&fmt=classic",
            "https://duel/K7M4PX?lang=en&fmt=classic",
            "$base/duel//K7M4PX?lang=en&fmt=classic",
            "$base/duel/K7M4PX/extra?lang=en&fmt=classic",
            "$base/duel/K7M4PX/?lang=en&fmt=classic",
            "$base/duel/../K7M4PX?lang=en&fmt=classic",
            "$base/duel/K7M%2F4PX?lang=en&fmt=classic",
            "$base/duel/K7M%255C4PX?lang=en&fmt=classic",
            "$base/duel/K7M%204PX?lang=en&fmt=classic",
            "$base/duel/K7M--4PX?lang=en&fmt=classic",
            "$base/duel/K7M4PX?lang=ru&fmt=classic",
            "$base/duel/K7M4PX?lang=en&fmt=unknown",
            "$base/duel/K7M4PX?lang=en",
            "$base/duel/K7M4PX?fmt=classic",
            "$invite&lang=en", "$invite&fmt=classic", "$invite&ref=ZB-ABC123&ref=ZB-ABC123",
            "$invite&unknown=1", "$invite&ref=bad", "$invite#fragment",
            "$base/duel/K7M4PX?lang=%65n&fmt=classic", "$invite&",
        )) assertNull(invalid, AppLinks.parse(invalid))
    }

    @Test fun deferredRoutesStayDistinctAndWeeklyCodeIsActuallyValidated() {
        val challenge = WeeklyChallengeEngine.encodeCode(ChallengeCodeData(
            weekIndex = 12, mode = ChallengeCodeMode.TJ_EN, platform = ChallengeCodePlatform.ANDROID,
            score = 7, accuracy = 85, streakDays = 3, avatarIndex = 1, weeklyXp = 20, senderTag = 123,
        ))
        assertEquals("$base/c/$challenge", AppLinks.canonicalChallengeUrl(challenge))
        assertEquals(AppLinkTarget.WeeklyChallenge(challenge), AppLinks.parse("$base/c/$challenge"))
        assertEquals(AppLinkTarget.WeeklyChallenge(challenge), AppLinks.parse("https://shohrukh-akhmatov.github.io/tajikdictionary/download/?c=$challenge"))
        assertNull(AppLinks.parse("$base/c/TJ1-XXXX"))
        assertNull(AppLinks.parse("$base/c/$challenge?ref=ZB-ABC123"))
        assertNull(AppLinks.parse("$base/r/$challenge"))
        assertNull(AppLinks.canonicalReferralUrl("zb-abc123", true))
        assertEquals(AppLinks.downloadUrl(), AppLinks.referralUrl("ZB-ABC123"))
        assertNull(AppLinks.canonicalReferralUrl("ZB-ABC123", false))
        assertEquals(AppLinkTarget.Referral("ZB-ABC123"), AppLinks.parse("$base/r/ZB-ABC123"))
        assertNull(AppLinks.parse("$base/r/ZAB-ABC123"))
        assertEquals("$base/w/42", AppLinks.canonicalWordUrl(42))
        assertNull(AppLinks.canonicalWordUrl(0))
        assertEquals(AppLinkTarget.WordLink(42), AppLinks.parse("$base/w/42?ref=ZB-ABC123"))
        assertEquals(AppLinkTarget.WordLink(Long.MAX_VALUE), AppLinks.parse("$base/w/${Long.MAX_VALUE}"))
        for (bad in listOf("0", "-1", "01", "9223372036854775808", "1/2", "1%2F2")) assertNull(AppLinks.parse("$base/w/$bad"))
        for (url in listOf(invite, "$base/c/$challenge", "$base/r/ZB-ABC123", "$base/w/42")) {
            assertTrue(AppLinks.parse(url) is AppLinkTarget.Deferred)
        }
    }

    @Test fun privateFragmentIsCanonicalDistinctRedactedAndDormant() {
        val token = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })
        val capability = requireNotNull(PrivateChallengeCapability.parse(token))
        val prefix = "$base/duel/private?lang=en&fmt=classic"
        val url = "$prefix#p-$token"
        val target = AppLinks.parse(url)
        assertTrue(target is AppLinkTarget.PrivateCall)
        assertTrue(target is AppLinkTarget.Deferred)
        assertEquals(AppLinkTarget.PrivateCall(capability), target)
        assertEquals(AppLinkTarget.PrivateCall(capability), AppLinks.parse("$base/duel/private?fmt=classic&lang=en#p-$token"))
        assertEquals(url, AppLinks.canonicalPrivateChallengeUrl(capability, true))
        assertNull(AppLinks.canonicalPrivateChallengeUrl(capability, false))
        assertTrue(!target.toString().contains(token))
        assertTrue(!capability.toString().contains(token))
        assertTrue(AppLinks.parse(invite) is AppLinkTarget.Duel)
        val caseDistinct = token.replaceFirst('A', 'a')
        assertTrue(caseDistinct != token)
        val different = AppLinks.parse("$prefix#p-$caseDistinct")
        assertTrue(different is AppLinkTarget.PrivateCall && different != target)
    }

    @Test fun rejectsMalformedPrivateFragmentsAndAllOldPathOrCrossRouteForms() {
        val token = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })
        val prefix = "$base/duel/private?lang=en&fmt=classic"
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val lastIndex = alphabet.indexOf(token.last())
        val nonCanonical = token.dropLast(1) + alphabet[lastIndex + 1] // nonzero pad bits
        for (invalid in listOf(
            prefix, "$prefix#", "$prefix#p-", "$prefix#P-$token", "$prefix#p-${token.dropLast(1)}",
            "$prefix#p-$token=", "$prefix#p-$nonCanonical", "$prefix#p-%41${token.drop(1)}",
            "$prefix#p-$token&ref=ZB-ABC123", "$prefix#p-$token%00",
            "$base/duel/private?lang=ru&fmt=classic#p-$token",
            "$base/duel/private?lang=en&fmt=async_24h#p-$token",
            "$base/duel/private?lang=%65n&fmt=classic#p-$token",
            "$base/duel/private?lang=en&fmt=classic&ref=ZB-ABC123#p-$token",
            "$base/duel/private?lang=en&fmt=classic&lang=en#p-$token",
            "$base/duel/private?lang=en#p-$token",
            "$base/duel/private?fmt=classic#p-$token",
            "$base/duel/private/?lang=en&fmt=classic#p-$token",
            "$base/duel/%70rivate?lang=en&fmt=classic#p-$token",
            "$base/duel/p-$token?lang=en&fmt=classic",
            "$base/duel/private/v1/$token?lang=en&fmt=classic",
            "http://jahon.web.app/duel/private?lang=en&fmt=classic#p-$token",
            "https://jahon.web.app:443/duel/private?lang=en&fmt=classic#p-$token",
            "https://evil@jahon.web.app/duel/private?lang=en&fmt=classic#p-$token",
            "https://jahon.web.app.evil/duel/private?lang=en&fmt=classic#p-$token",
            "https://zabonomuz.app/duel/private?lang=en&fmt=classic#p-$token",
            "zabonomuz://duel/private?lang=en&fmt=classic#p-$token",
            "tajikdictionary://duel/private?lang=en&fmt=classic#p-$token",
            "$invite#p-$token", "$base/r/ZB-ABC123#p-$token", "$base/w/42#p-$token",
            "zabonomuz://entry/42#p-$token", "$invite#",
        )) assertNull(AppLinks.parse(invalid)) // never print bearer URLs in assertion failures
        assertNull(PrivateChallengeCapability.parse(nonCanonical))
    }

    @Test fun legacyRoutesPreserveOnlyStrictRecognizedSemantics() {
        assertEquals(AppLinkTarget.Duel("AB01CD", null, null, true), AppLinks.parse("zabonomuz://duel/ab01cd"))
        assertEquals(AppLinkTarget.Duel("AB01CD", "classic", null, true), AppLinks.parse("tajikdictionary://duel/AB01CD?lang=en&fmt=classic"))
        assertNull(AppLinks.parse("zabonomuz://duel/AB01CD?lang=ru"))
        assertNull(AppLinks.parse("zabonomuz://duel/K7M4PX"))
        assertEquals(AppLinkTarget.Practice, AppLinks.parse("zabonomuz://practice"))
        assertEquals(AppLinkTarget.Entry(42), AppLinks.parse("tajikdictionary://entry/42"))
        assertEquals(AppLinkTarget.Search("hello world"), AppLinks.parse("zabonomuz://lookup?q=hello%20world"))
        assertEquals(AppLinkTarget.Search("салом"), AppLinks.parse("https://zabonomuz.app/lookup?q=%D1%81%D0%B0%D0%BB%D0%BE%D0%BC"))
        assertEquals(AppLinkTarget.Grammar("A1-U01-T01"), AppLinks.parse("https://www.zabonomuz.app/grammar/A1-U01-T01"))
        assertEquals(AppLinkTarget.Watch("story-1"), AppLinks.parse("https://zabonomuz.app/watch/story-1"))
        assertNull(AppLinks.parse("https://lookup?q=hello"))
        assertNull(AppLinks.parse("https://evil.example/grammar/A1-U01"))
        assertNull(AppLinks.parse("zabonomuz://lookup?q=a&q=b"))
        assertNull(AppLinks.parse("zabonomuz://entry/42/extra"))
        assertNull(AppLinks.parse("zabonomuz://practice?ref=ZB-ABC123"))
        assertNull(AppLinks.parse("https://shohrukh-akhmatov.github.io/tajikdictionary/download-evil/?c=TJ1-XXXX"))
    }
}
