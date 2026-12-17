package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.domain.model.LookupToUseNextStep.Action

/** Does not resolve, invent, or navigate to a route. Default is no offer. */
internal object LookupToUseRouteGuard {
    // Use a generation that changes on every activation, including A -> B -> A.
    data class ProfileScope(val profileId: String, val activationGeneration: Long)

    /** Produced only by a trusted resolver that can open exactly this target and action. */
    data class RouteBinding(
        val scope: ProfileScope,
        val action: Action,
        val targetId: String,
        val routeKey: String,
    )

    /** Assemble atomically for one activation; do not join independent profile-scoped flows. */
    data class Snapshot(
        val activeScope: ProfileScope,
        val contentScope: ProfileScope,
        val selector: LookupToUseNextStep.Snapshot,
        val route: RouteBinding? = null,
    )

    data class Offer(val binding: RouteBinding, val reasonTg: String)

    fun offer(snapshot: Snapshot): Offer? {
        val scope = snapshot.activeScope
        if (scope.profileId.isBlank() || scope.activationGeneration <= 0 ||
            scope != snapshot.contentScope
        ) return null
        val route = snapshot.route ?: return null
        if (route.scope != scope || route.routeKey.isBlank()) return null
        val decision = LookupToUseNextStep.select(snapshot.selector)
        if (decision.action == Action.NONE || route.action != decision.action ||
            route.targetId != decision.targetId
        ) return null
        return Offer(route, decision.reasonTg)
    }

    /** Caller must obtain a fresh snapshot and check and dispatch in one non-suspending UI turn. */
    fun authorize(displayed: Offer, current: Snapshot): RouteBinding? =
        offer(current)?.takeIf { it == displayed }?.binding
}
