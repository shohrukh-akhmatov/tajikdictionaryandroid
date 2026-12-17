package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.domain.model.LookupToUseRouteGuard

/** The caller supplies one observed snapshot for rendering and a fresh synchronous read at tap. */
internal class LookupToUseTodayBinding(
    private val rendered: LookupToUseRouteGuard.Snapshot,
    private val readCurrent: () -> LookupToUseRouteGuard.Snapshot?,
    private val dispatch: (LookupToUseRouteGuard.RouteBinding) -> Unit,
) {
    private fun permits(offer: LookupToUseRouteGuard.Offer, profileId: String?, isChild: Boolean): Boolean =
        !isChild && profileId != null && profileId == offer.binding.scope.profileId

    fun offer(profileId: String?, isChild: Boolean) =
        LookupToUseRouteGuard.offer(rendered)?.takeIf { permits(it, profileId, isChild) }

    fun isCurrent(displayed: LookupToUseRouteGuard.Offer, profileId: String?, isChild: Boolean): Boolean =
        currentRoute(displayed, profileId, isChild) != null

    fun open(displayed: LookupToUseRouteGuard.Offer, profileId: String?, isChild: Boolean) {
        currentRoute(displayed, profileId, isChild)?.let(dispatch)
    }

    private fun currentRoute(
        displayed: LookupToUseRouteGuard.Offer,
        profileId: String?,
        isChild: Boolean,
    ): LookupToUseRouteGuard.RouteBinding? {
        if (!permits(displayed, profileId, isChild)) return null
        return LookupToUseRouteGuard.authorize(displayed, readCurrent() ?: return null)
    }
}
