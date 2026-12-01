package com.bose.expensetracker.ui.screen.household

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bose.expensetracker.domain.model.Household
import com.bose.expensetracker.domain.model.User
import com.bose.expensetracker.data.access.SessionRoleProvider
import com.bose.expensetracker.data.remote.FirestoreDataSource
import com.bose.expensetracker.domain.repository.AuthRepository
import com.bose.expensetracker.domain.repository.CategoryRepository
import com.bose.expensetracker.domain.repository.HouseholdRepository
import com.bose.expensetracker.domain.usecase.access.HouseholdRole
import com.bose.expensetracker.domain.usecase.access.Permissions
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HouseholdUiState(
    val household: Household? = null,
    val households: List<Household> = emptyList(),
    val members: List<User> = emptyList(),
    val currentUid: String = "",
    /**
     * The caller's role in [household]. Drives which controls the screen offers — the actual
     * enforcement is in firestore.rules, so this only keeps the UI from presenting a button
     * that would fail.
     */
    val role: HouseholdRole = HouseholdRole.NONE,
    val isLoading: Boolean = true,
    val isDeleting: Boolean = false,
    val errorMessage: String? = null
)

@HiltViewModel
class HouseholdViewModel @Inject constructor(
    private val firestoreDataSource: FirestoreDataSource,
    private val authRepository: AuthRepository,
    private val householdRepository: HouseholdRepository,
    private val categoryRepository: CategoryRepository,
    private val sessionRoleProvider: SessionRoleProvider
) : ViewModel() {

    private val _uiState = MutableStateFlow(HouseholdUiState())
    val uiState: StateFlow<HouseholdUiState> = _uiState.asStateFlow()

    private val _householdSwitchedEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val householdSwitchedEvent: SharedFlow<Unit> = _householdSwitchedEvent.asSharedFlow()

    private val _navigateToSetupEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val navigateToSetupEvent: SharedFlow<Unit> = _navigateToSetupEvent.asSharedFlow()

    init {
        loadHouseholdData()
    }

    fun loadHouseholdData() {
        viewModelScope.launch {
            val uid = authRepository.getCurrentUserId() ?: run {
                _uiState.update { it.copy(isLoading = false) }
                return@launch
            }

            val hId = householdRepository.getUserHouseholdId(uid)
            if (hId == null) {
                _uiState.update { it.copy(isLoading = false) }
                return@launch
            }

            householdRepository.getUserHouseholds(uid).onSuccess { allHouseholds ->
                _uiState.update { it.copy(households = allHouseholds) }
            }

            _uiState.update { it.copy(currentUid = uid) }

            householdRepository.getHousehold(hId).onSuccess { household ->
                _uiState.update {
                    it.copy(
                        household = household,
                        role = Permissions.roleOf(household, uid, isAdmin = authRepository.isAdmin())
                    )
                }
                // Households created before invite codes moved to their own lookup
                // collection have no entry yet; publish it so the code can be used.
                firestoreDataSource.ensureInviteCodePublished(household)
            }

            householdRepository.getHouseholdMembers(hId).onSuccess { members ->
                _uiState.update { it.copy(members = members, isLoading = false) }
            }.onFailure {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    /**
     * Promote or demote a member.
     *
     * Reloads afterwards rather than patching state locally: the write can be rejected by the
     * rules, and showing the new role before the server accepted it would be a lie.
     */
    fun setMemberRole(userId: String, role: String) {
        val householdId = _uiState.value.household?.id ?: return
        viewModelScope.launch {
            householdRepository.updateMemberRole(householdId, userId, role)
                .onSuccess {
                    sessionRoleProvider.invalidate()
                    loadHouseholdData()
                }
                .onFailure { error ->
                    _uiState.update { it.copy(errorMessage = "Couldn't change the role. ${error.message}") }
                }
        }
    }

    fun removeMember(userId: String) {
        val householdId = _uiState.value.household?.id ?: return
        viewModelScope.launch {
            householdRepository.removeMember(householdId, userId)
                .onSuccess {
                    sessionRoleProvider.invalidate()
                    loadHouseholdData()
                }
                .onFailure { error ->
                    _uiState.update { it.copy(errorMessage = "Couldn't remove this member. ${error.message}") }
                }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun switchHousehold(householdId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            val uid = authRepository.getCurrentUserId() ?: run {
                _uiState.update { it.copy(errorMessage = "You're signed out. Sign in and try again.") }
                return@launch
            }
            householdRepository.setActiveHousehold(uid, householdId).onSuccess {
                _householdSwitchedEvent.emit(Unit)
            }.onFailure { error ->
                _uiState.update { it.copy(errorMessage = "Couldn't switch households. ${error.message}") }
            }
        }
    }

    fun createNewHousehold(name: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            val uid = authRepository.getCurrentUserId() ?: run {
                _uiState.update { it.copy(errorMessage = "You're signed out. Sign in and try again.") }
                return@launch
            }
            householdRepository.createHousehold(name, uid).onSuccess { household ->
                categoryRepository.seedPresetCategories(household.id)
                _householdSwitchedEvent.emit(Unit)
            }.onFailure { error ->
                _uiState.update { it.copy(errorMessage = "Couldn't create the household. ${error.message}") }
            }
        }
    }

    fun joinNewHousehold(inviteCode: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            val uid = authRepository.getCurrentUserId() ?: run {
                _uiState.update { it.copy(errorMessage = "You're signed out. Sign in and try again.") }
                return@launch
            }
            householdRepository.joinHousehold(inviteCode, uid).onSuccess {
                _householdSwitchedEvent.emit(Unit)
            }.onFailure { error ->
                _uiState.update { it.copy(errorMessage = "Couldn't join the household. ${error.message}") }
            }
        }
    }

    fun deleteHousehold(householdId: String) {
        viewModelScope.launch {
            val uid = authRepository.getCurrentUserId() ?: run {
                _uiState.update { it.copy(errorMessage = "You're signed out. Sign in and try again.") }
                return@launch
            }

            val householdCount = _uiState.value.households.size
            android.util.Log.d("HouseholdVM", "deleteHousehold: id=$householdId, uid=$uid, householdCount=$householdCount")

            _uiState.update { it.copy(isDeleting = true, errorMessage = null) }
            householdRepository.deleteHousehold(householdId, uid).onSuccess {
                android.util.Log.d("HouseholdVM", "deleteHousehold success, householdCount=$householdCount")
                if (householdCount <= 1) {
                    // Last household deleted — navigate to setup screen
                    _navigateToSetupEvent.emit(Unit)
                } else {
                    _householdSwitchedEvent.emit(Unit)
                }
            }.onFailure { error ->
                android.util.Log.e("HouseholdVM", "deleteHousehold failed: ${error.message}", error)
                _uiState.update { it.copy(isDeleting = false, errorMessage = "Couldn't delete the household. Check your connection and try again.") }
            }
        }
    }

    /**
     * Leaves the current household. Offered to everyone but the owner, who deletes it instead.
     *
     * Personal expenses are left in place, as on the web: leaving is not deleting your data,
     * and the owner can still see those rows. Account deletion is what removes them.
     */
    fun leaveHousehold() {
        val householdId = _uiState.value.household?.id ?: return
        viewModelScope.launch {
            val uid = authRepository.getCurrentUserId() ?: run {
                _uiState.update { it.copy(errorMessage = "You're signed out. Sign in and try again.") }
                return@launch
            }
            val householdCount = _uiState.value.households.size
            _uiState.update { it.copy(isDeleting = true, errorMessage = null) }
            householdRepository.leaveHousehold(householdId, uid, deletePersonalExpenses = false)
                .onSuccess {
                    sessionRoleProvider.invalidate()
                    if (householdCount <= 1) _navigateToSetupEvent.emit(Unit)
                    else _householdSwitchedEvent.emit(Unit)
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            isDeleting = false,
                            errorMessage = "Couldn't leave the household. Check your connection and try again."
                        )
                    }
                }
        }
    }

    fun clearErrorMessage() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
