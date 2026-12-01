package com.bose.expensetracker.domain.usecase.account

import com.bose.expensetracker.data.preferences.BiometricPreferences
import com.bose.expensetracker.data.preferences.SmsImportPreferences
import com.bose.expensetracker.domain.repository.AuthRepository
import com.bose.expensetracker.domain.repository.HouseholdRepository
import com.bose.expensetracker.domain.usecase.access.AccountDeletion
import javax.inject.Inject

/**
 * Deletes the signed-in account: personal expenses, household memberships, profile, sign-in.
 *
 * The order is what makes a failure safe. Everything that can refuse — a stale sign-in, no
 * connection, an owned household — is checked before the first write, so a refusal leaves the
 * account untouched. After that each household is left one at a time; stopping partway leaves
 * a working account in fewer households, and running it again finishes the job.
 *
 * What to do per household is decided by [AccountDeletion] in `shared/`, so iOS and web reach
 * the same answers when they gain this.
 */
class DeleteAccountUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val householdRepository: HouseholdRepository,
    private val biometricPreferences: BiometricPreferences,
    private val smsImportPreferences: SmsImportPreferences
) {
    sealed interface Outcome {
        data object Deleted : Outcome

        /** Not deleted. [message] says why and what to do next. */
        data class Stopped(val message: String) : Outcome
    }

    suspend operator fun invoke(): Outcome {
        val uid = authRepository.getCurrentUserId()
            ?: return Outcome.Stopped("You're signed out. Sign in and try again.")

        if (!AccountDeletion.isSignInRecent(authRepository.lastSignInMillis(), System.currentTimeMillis())) {
            return Outcome.Stopped(AccountDeletion.SIGN_IN_AGAIN_MESSAGE)
        }

        val households = householdRepository.getMemberHouseholds(uid).getOrElse {
            return Outcome.Stopped(
                "Couldn't check your households. Check your connection and try again. " +
                    "Nothing has been deleted."
            )
        }
        val plan = AccountDeletion.plan(households, uid)
        if (plan.isBlocked) return Outcome.Stopped(AccountDeletion.blockedMessage(plan))

        for (departure in plan.departures) {
            householdRepository
                .leaveHousehold(departure.household.id, uid, departure.deletePersonalExpenses)
                .getOrElse {
                    return Outcome.Stopped(
                        "Couldn't leave \"${departure.household.name}\", so your account was not " +
                            "deleted. Check your connection and try again."
                    )
                }
        }

        // Device-local settings keyed by this uid.
        biometricPreferences.setBiometricEnabled(uid, false)
        smsImportPreferences.setSmsImportEnabled(uid, false)

        authRepository.deleteAccount().getOrElse {
            return Outcome.Stopped(
                it.message ?: "Couldn't delete your account. Check your connection and try again."
            )
        }
        return Outcome.Deleted
    }
}
