package com.bose.expensetracker.domain.usecase.access

import com.bose.expensetracker.domain.model.Household
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountDeletionTest {

    private fun household(
        id: String,
        owner: String,
        roles: Map<String, String> = emptyMap(),
        name: String = id
    ) = Household(
        id = id,
        name = name,
        memberUids = listOf(owner) + roles.keys,
        ownerUid = owner,
        roles = roles,
        inviteCode = "",
        createdAt = 0L
    )

    @Test
    fun owningAnyHouseholdBlocksDeletion() {
        val plan = AccountDeletion.plan(
            listOf(
                household("mine", owner = "me", roles = mapOf("a" to "member")),
                household("theirs", owner = "a", roles = mapOf("me" to "member"))
            ),
            uid = "me"
        )

        assertTrue(plan.isBlocked)
        assertEquals(listOf("mine"), plan.owned.map { it.id })
        assertEquals(listOf("theirs"), plan.departures.map { it.household.id })
    }

    @Test
    fun legacyHouseholdWithoutOwnerUidFallsBackToFirstMember() {
        val legacy = Household(
            id = "old", name = "Old", memberUids = listOf("me", "a"),
            inviteCode = "", createdAt = 0L
        )

        assertTrue(AccountDeletion.plan(listOf(legacy), "me").isBlocked)
        assertFalse(AccountDeletion.plan(listOf(legacy), "a").isBlocked)
    }

    @Test
    fun membersAndAdminsDeletePersonalExpensesButGuestsDoNot() {
        val plan = AccountDeletion.plan(
            listOf(
                household("asMember", owner = "o", roles = mapOf("me" to "member")),
                household("asAdmin", owner = "o", roles = mapOf("me" to "admin")),
                household("asGuest", owner = "o", roles = mapOf("me" to "guest"))
            ),
            uid = "me"
        )

        assertFalse(plan.isBlocked)
        assertEquals(
            mapOf("asMember" to true, "asAdmin" to true, "asGuest" to false),
            plan.departures.associate { it.household.id to it.deletePersonalExpenses }
        )
    }

    @Test
    fun householdsTheAccountIsNotInAreIgnored() {
        val plan = AccountDeletion.plan(
            listOf(household("other", owner = "o", roles = mapOf("a" to "member"))),
            uid = "me"
        )

        assertFalse(plan.isBlocked)
        assertTrue(plan.departures.isEmpty())
    }

    @Test
    fun signInIsRecentOnlyInsideTheWindow() {
        val now = 10_000_000L
        val window = AccountDeletion.RECENT_SIGN_IN_MILLIS

        assertTrue(AccountDeletion.isSignInRecent(now - window, now))
        assertFalse(AccountDeletion.isSignInRecent(now - window - 1, now))
        assertFalse(AccountDeletion.isSignInRecent(null, now))
    }

    @Test
    fun blockedMessageNamesEachHouseholdAndItsOtherMembers() {
        val plan = AccountDeletion.plan(
            listOf(
                household("h1", owner = "me", roles = mapOf("a" to "member", "b" to "guest"), name = "Home"),
                household("h2", owner = "me", roles = mapOf("a" to "member"), name = "Flat"),
                household("h3", owner = "me", name = "Solo")
            ),
            uid = "me"
        )

        val message = AccountDeletion.blockedMessage(plan)

        assertTrue("Home (2 other members)" in message)
        assertTrue("Flat (1 other member)" in message)
        assertTrue("Solo." in message)
    }
}
