package com.bose.expensetracker.data.repository

import android.app.Activity
import com.bose.expensetracker.data.preferences.SandboxConstants
import com.bose.expensetracker.data.preferences.SandboxPreferences
import com.bose.expensetracker.data.remote.AuthDataSource
import com.bose.expensetracker.data.remote.FirestoreDataSource
import com.bose.expensetracker.domain.model.User
import com.bose.expensetracker.domain.repository.AuthRepository
import com.bose.expensetracker.domain.repository.PhoneAuthRepository
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import kotlinx.coroutines.CancellationException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val authDataSource: AuthDataSource,
    private val firestoreDataSource: FirestoreDataSource,
    private val sandboxPreferences: SandboxPreferences
) : AuthRepository, PhoneAuthRepository {

    private val sandboxUser = User(
        uid = SandboxConstants.SANDBOX_USER_ID,
        email = "demo@sandbox.local",
        displayName = SandboxConstants.SANDBOX_DISPLAY_NAME,
        householdIds = listOf(SandboxConstants.SANDBOX_HOUSEHOLD_ID),
        activeHouseholdId = SandboxConstants.SANDBOX_HOUSEHOLD_ID
    )

    override val currentUser: Flow<User?> = authDataSource.currentUser.map { firebaseUser ->
        if (sandboxPreferences.isSandboxCached) return@map sandboxUser
        if (firebaseUser == null) return@map null
        val existing = firestoreDataSource.getUser(firebaseUser.uid)
        if (existing != null) {
            existing
        } else {
            val user = User(
                uid = firebaseUser.uid,
                email = firebaseUser.email ?: "",
                displayName = firebaseUser.displayName ?: "",
                householdIds = emptyList(),
                activeHouseholdId = null
            )
            try { firestoreDataSource.createUser(user) } catch (_: Exception) { }
            user
        }
    }

    override suspend fun sendPasswordReset(email: String): Result<Unit> = runCatching {
        try {
            authDataSource.sendPasswordReset(email)
        } catch (e: FirebaseAuthInvalidUserException) {
            // "No account for that address." Reporting it would let anyone test whether a
            // given person is registered, so it is treated as a send. See AuthRepository.
        }
    }

    override suspend fun signInWithEmail(email: String, password: String): Result<User> =
        runCatching {
            val firebaseUser = authDataSource.signInWithEmail(email, password)
            val existingUser = firestoreDataSource.getUser(firebaseUser.uid)
            if (existingUser != null) {
                existingUser
            } else {
                // User doc missing in Firestore — create it now
                val user = User(
                    uid = firebaseUser.uid,
                    email = firebaseUser.email ?: "",
                    displayName = firebaseUser.displayName ?: "",
                    householdIds = emptyList(),
                activeHouseholdId = null
                )
                firestoreDataSource.createUser(user)
                user
            }
        }

    override suspend fun signUpWithEmail(email: String, password: String, displayName: String): Result<User> =
        runCatching {
            val firebaseUser = authDataSource.signUpWithEmail(email, password, displayName)
            val user = User(
                uid = firebaseUser.uid,
                email = firebaseUser.email ?: "",
                displayName = displayName,
                householdIds = emptyList(),
                activeHouseholdId = null
            )
            firestoreDataSource.createUser(user)
            user
        }

    override suspend fun signInWithGoogle(idToken: String): Result<User> =
        runCatching {
            val firebaseUser = authDataSource.signInWithGoogle(idToken)
            val existingUser = firestoreDataSource.getUser(firebaseUser.uid)
            if (existingUser != null) {
                existingUser
            } else {
                val user = User(
                    uid = firebaseUser.uid,
                    email = firebaseUser.email ?: "",
                    displayName = firebaseUser.displayName ?: "",
                    householdIds = emptyList(),
                activeHouseholdId = null
                )
                firestoreDataSource.createUser(user)
                user
            }
        }

    override fun sendPhoneVerificationCode(
        phoneNumber: String,
        activity: Activity,
        callbacks: PhoneAuthProvider.OnVerificationStateChangedCallbacks
    ) {
        authDataSource.sendPhoneVerificationCode(phoneNumber, activity, callbacks)
    }

    override fun resendPhoneVerificationCode(
        phoneNumber: String,
        activity: Activity,
        token: PhoneAuthProvider.ForceResendingToken,
        callbacks: PhoneAuthProvider.OnVerificationStateChangedCallbacks
    ) {
        authDataSource.resendPhoneVerificationCode(phoneNumber, activity, token, callbacks)
    }

    override suspend fun signInWithPhoneCredential(credential: PhoneAuthCredential): Result<User> =
        runCatching {
            val firebaseUser = authDataSource.signInWithPhoneCredential(credential)
            val existingUser = firestoreDataSource.getUser(firebaseUser.uid)
            if (existingUser != null) {
                existingUser
            } else {
                val user = User(
                    uid = firebaseUser.uid,
                    email = firebaseUser.email ?: "",
                    displayName = firebaseUser.displayName ?: firebaseUser.phoneNumber ?: "",
                    householdIds = emptyList(),
                activeHouseholdId = null
                )
                firestoreDataSource.createUser(user)
                user
            }
        }

    override suspend fun signOut() {
        sandboxPreferences.setSandboxActive(false)
        authDataSource.signOut()
    }

    override fun lastSignInMillis(): Long? = authDataSource.lastSignInMillis()

    override suspend fun deleteAccount(): Result<Unit> =
        try {
            val uid = authDataSource.getCurrentUser()?.uid
                ?: throw Exception("You're signed out. Sign in and try again.")
            // Profile first: once the sign-in account is gone, nothing can delete the
            // document. If the second step fails the profile is recreated on the next
            // sign-in, so a retry starts from a consistent state.
            firestoreDataSource.deleteUser(uid)
            authDataSource.deleteCurrentUser()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseAuthRecentLoginRequiredException) {
            // The up-front recency check should make this unreachable; if it happens anyway
            // the households are already left, so say how to finish rather than "try again".
            Result.failure(
                Exception("For your security, sign out, sign in again, then delete your account once more to finish.")
            )
        } catch (e: Exception) {
            Result.failure(e)
        }

    override fun getCurrentUserId(): String? {
        if (sandboxPreferences.isSandboxCached) return SandboxConstants.SANDBOX_USER_ID
        return authDataSource.getCurrentUser()?.uid
    }

    override suspend fun isAdmin(): Boolean {
        if (sandboxPreferences.isSandboxCached) return false
        val user = authDataSource.getCurrentUser() ?: return false
        return runCatching {
            // false = use the cached token. Forcing a refresh here would add a network round
            // trip to every household load; a freshly granted claim lands within the hour, or
            // immediately after the user signs out and back in.
            user.getIdToken(false).await().claims["admin"] == true
        }.getOrDefault(false)
    }

    override fun getCurrentUserDisplayName(): String? {
        if (sandboxPreferences.isSandboxCached) return SandboxConstants.SANDBOX_DISPLAY_NAME
        val user = authDataSource.getCurrentUser() ?: return null
        return user.displayName ?: user.phoneNumber ?: user.email
    }
}
