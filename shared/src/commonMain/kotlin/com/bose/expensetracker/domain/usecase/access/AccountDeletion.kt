package com.bose.expensetracker.domain.usecase.access

import com.bose.expensetracker.domain.model.Household

/**
 * What deleting an account has to do to each household the account belongs to.
 *
 * Shared so every client reaches the same decisions. Android is the only one that deletes
 * accounts today; iOS and web are a known parity gap.
 */
object AccountDeletion {

    /**
     * How fresh the sign-in must be. Firebase refuses to delete an account whose sign-in is
     * old, and it only says so at the very end — after the household data has already gone.
     * Checking first means an account is never left half-deleted for that reason.
     */
    const val RECENT_SIGN_IN_MILLIS = 5 * 60 * 1000L

    const val SIGN_IN_AGAIN_MESSAGE =
        "For your security, sign out, sign in again, then delete your account. " +
            "Nothing has been deleted."

    /** A household the account leaves on the way out. */
    data class Departure(
        val household: Household,
        /**
         * False for guests: the rules give them no delete on expenses at all, so any personal
         * rows from before a demotion stay behind, visible only to the owner and admins.
         */
        val deletePersonalExpenses: Boolean
    )

    data class Plan(
        /** Households this account created. Non-empty means deletion is blocked. */
        val owned: List<Household>,
        val departures: List<Departure>
    ) {
        val isBlocked: Boolean get() = owned.isNotEmpty()
    }

    /**
     * [households] must be every household [uid] is a member of, read from the server — a
     * partial list would leave the account's uid in the ones that were missed.
     *
     * The global support claim is deliberately ignored: it makes an account owner-equivalent
     * everywhere, but it does not make it the creator of anything.
     */
    fun plan(households: List<Household>, uid: String): Plan {
        val owned = mutableListOf<Household>()
        val departures = mutableListOf<Departure>()
        for (household in households) {
            when (val role = Permissions.roleOf(household, uid)) {
                HouseholdRole.NONE -> Unit
                // No ownership transfer exists, so leaving would orphan it and deleting it
                // silently would destroy other people's data. The owner deletes it knowingly.
                HouseholdRole.OWNER -> owned += household
                else -> departures += Departure(household, Permissions.canAddExpense(role))
            }
        }
        return Plan(owned, departures)
    }

    fun isSignInRecent(lastSignInMillis: Long?, nowMillis: Long): Boolean =
        lastSignInMillis != null && nowMillis - lastSignInMillis <= RECENT_SIGN_IN_MILLIS

    /** Why deletion is blocked, naming each household and how many other people are in it. */
    fun blockedMessage(plan: Plan): String {
        val names = plan.owned.joinToString(", ") { household ->
            val others = household.memberUids.size - 1
            val label = household.name.ifBlank { "Unnamed household" }
            when {
                others <= 0 -> label
                others == 1 -> "$label (1 other member)"
                else -> "$label ($others other members)"
            }
        }
        return "You created: $names. Delete each one from the Household screen first — that " +
            "removes its data for every member. Nothing has been deleted."
    }
}
