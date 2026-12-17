package com.shohlabs.langlearn.ui.today

/** In-memory presentation choice for one exact vetted offer; never changes learning state. */
internal data class LookupToUseTodayChoices<T : Any>(
    private val identity: T? = null,
    private val display: Display = Display.Ready,
) {
    enum class Display { Ready, Later, Skipped }
    enum class Choice { Later, Skip, ShowAgain }

    // Temporary lack of an offer renders nothing but does not resurrect the same skipped offer.
    fun observe(offer: T?): LookupToUseTodayChoices<T> =
        if (offer == null || offer == identity) this else LookupToUseTodayChoices(offer)

    fun presentation(offer: T?): Display? =
        offer?.let { observe(it).display }

    fun canStart(offer: T): Boolean = offer == identity && display == Display.Ready

    fun choose(offer: T, choice: Choice): LookupToUseTodayChoices<T> {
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
