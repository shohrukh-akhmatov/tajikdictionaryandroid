package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.domain.model.LookupToUseRouteGuard.RouteBinding

/** In-memory presentation choice for one exact vetted offer; never changes learning state. */
internal data class LookupToUseTodayChoices(
    private val identity: RouteBinding? = null,
    private val display: Display = Display.Ready,
) {
    enum class Display { Ready, Later, Skipped }
    enum class Choice { Later, Skip, ShowAgain }

    // Temporary lack of an offer renders nothing but does not resurrect the same skipped offer.
    fun observe(offer: RouteBinding?): LookupToUseTodayChoices =
        if (offer == null || offer == identity) this else LookupToUseTodayChoices(offer)

    fun presentation(offer: RouteBinding?): Display? =
        offer?.let { observe(it).display }

    fun canStart(offer: RouteBinding): Boolean = offer == identity && display == Display.Ready

    fun choose(offer: RouteBinding, choice: Choice): LookupToUseTodayChoices {
        if (offer != identity) return this
        val next = when {
            display == Display.Ready && choice == Choice.Later -> Display.Later
            display == Display.Ready && choice == Choice.Skip -> Display.Skipped
            display == Display.Later && choice == Choice.ShowAgain -> Display.Ready
            else -> return this
        }
        return copy(display = next)
    }
}
