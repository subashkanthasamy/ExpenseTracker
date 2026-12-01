package com.bose.expensetracker.ui.screen.household

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import com.bose.expensetracker.ui.theme.AccentPurple
import com.bose.expensetracker.ui.theme.ExpenseRed
import androidx.compose.ui.unit.dp
import com.bose.expensetracker.domain.usecase.access.HouseholdRole
import com.bose.expensetracker.domain.usecase.access.Permissions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HouseholdScreen(
    viewModel: HouseholdViewModel,
    onNavigateBack: () -> Unit,
    onHouseholdSwitched: () -> Unit,
    onNavigateToSetup: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val clipboardManager = LocalClipboardManager.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var showJoinDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showLeaveConfirmDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.householdSwitchedEvent.collect {
            onHouseholdSwitched()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.navigateToSetupEvent.collect {
            onNavigateToSetup()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        if (uiState.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = com.bose.expensetracker.ui.theme.AccentPurple)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Custom top row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        "Household",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Spacer(modifier = Modifier.size(48.dp))
                }
                // Your role. Without this, a member finds the management controls simply
                // absent and reads it as the app being broken rather than as a permission.
                if (uiState.role != HouseholdRole.NONE) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(AccentPurple.copy(alpha = 0.15f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                Permissions.label(uiState.role),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentPurple
                            )
                        }
                        Text(
                            Permissions.description(uiState.role),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Active Household Details
                uiState.household?.let { household ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                "Active household",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                household.name,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Invite code: ", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    household.inviteCode,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                IconButton(onClick = {
                                    clipboardManager.setText(AnnotatedString(household.inviteCode))
                                }) {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = "Copy invite code",
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            HorizontalDivider()
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "Members (${uiState.members.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            uiState.members.forEach { member ->
                                val isOwner = member.uid == household.ownerUid
                                MemberRow(
                                    name = member.displayName,
                                    email = member.email,
                                    // The owner has no `roles` entry — they are identified by
                                    // ownerUid — so their label comes from that, not the map.
                                    roleLabel = if (isOwner) {
                                        Permissions.label(HouseholdRole.OWNER)
                                    } else {
                                        Permissions.label(
                                            when (household.roles[member.uid]) {
                                                Permissions.ROLE_ADMIN -> HouseholdRole.ADMIN
                                                Permissions.ROLE_GUEST -> HouseholdRole.GUEST
                                                else -> HouseholdRole.MEMBER
                                            }
                                        )
                                    },
                                    memberRole = household.roles[member.uid],
                                    // Nobody may change the owner's role, including the owner:
                                    // the rules pin ownerUid, so the control would only fail.
                                    canManage = Permissions.canManageMembers(uiState.role) && !isOwner,
                                    onSetRole = { role -> viewModel.setMemberRole(member.uid, role) },
                                    onRemove = { viewModel.removeMember(member.uid) }
                                )
                            }
                        }
                    }
                }

                // Switch Household
                if (uiState.households.size > 1) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                "Switch household",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            uiState.households.forEach { h ->
                                val isActive = h.id == uiState.household?.id
                                Card(
                                    onClick = { if (!isActive) viewModel.switchHousehold(h.id) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isActive)
                                            MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerLow
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            h.name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isActive) {
                                            Icon(
                                                Icons.Default.CheckCircle,
                                                contentDescription = "Active household",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Create new")
                    }
                    OutlinedButton(
                        onClick = { showJoinDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.GroupAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Join")
                    }
                }

                // Delete Household — creator (or an admin) only. The rules deny it for
                // anyone else, so showing the button would just produce a failure.
                uiState.household?.takeIf { Permissions.canDeleteHousehold(uiState.role) }?.let {
                    Spacer(modifier = Modifier.height(8.dp))
                    if (uiState.isDeleting) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                    } else {
                        Button(
                            onClick = { showDeleteConfirmDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(Icons.Default.DeleteForever, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete household")
                        }
                    }
                }

                // Leave Household — everyone but the owner, who would orphan it.
                uiState.household?.takeIf { Permissions.canLeaveHousehold(uiState.role) }?.let {
                    Spacer(modifier = Modifier.height(8.dp))
                    if (uiState.isDeleting) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                    } else {
                        OutlinedButton(
                            onClick = { showLeaveConfirmDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Text("Leave household")
                        }
                    }
                }
            }
        }
    }

    // Create Household Dialog
    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create household") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Household name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.createNewHousehold(name.trim())
                        showCreateDialog = false
                    },
                    enabled = name.isNotBlank()
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Join Household Dialog
    if (showJoinDialog) {
        var inviteCode by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showJoinDialog = false },
            title = { Text("Join a household") },
            text = {
                OutlinedTextField(
                    value = inviteCode,
                    onValueChange = { inviteCode = it.uppercase() },
                    label = { Text("Invite code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.joinNewHousehold(inviteCode.trim())
                        showJoinDialog = false
                    },
                    enabled = inviteCode.isNotBlank()
                ) {
                    Text("Join")
                }
            },
            dismissButton = {
                TextButton(onClick = { showJoinDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Leave Confirmation Dialog
    if (showLeaveConfirmDialog) {
        val householdName = uiState.household?.name ?: ""
        AlertDialog(
            onDismissRequest = { showLeaveConfirmDialog = false },
            title = { Text("Leave \"$householdName\"?") },
            text = {
                Text("You'll lose access to this household. The expenses you added stay with it. To come back you'll need a new invite code.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.leaveHousehold()
                        showLeaveConfirmDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Leave")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Delete Confirmation Dialog
    if (showDeleteConfirmDialog) {
        val householdName = uiState.household?.name ?: ""
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text("Delete \"$householdName\"?") },
            text = {
                Text("This deletes the household and everything in it — expenses, categories, budgets, savings goals, recurring expenses, assets and liabilities — for every member. This can't be undone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        uiState.household?.let { viewModel.deleteHousehold(it.id) }
                        showDeleteConfirmDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Error Dialog
    uiState.errorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { viewModel.clearErrorMessage() },
            title = { Text("Something went wrong") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { viewModel.clearErrorMessage() }) {
                    Text("Close")
                }
            }
        )
    }
}

/**
 * One household member, with the owner's controls when the caller has them.
 *
 * Role and removal sit behind an overflow menu rather than inline buttons: ejecting someone is
 * destructive and shouldn't be one stray tap away in a list.
 */
@Composable
private fun MemberRow(
    name: String,
    email: String,
    roleLabel: String,
    /** Raw `roles` value: null for a pre-roles member, otherwise member/admin/guest. */
    memberRole: String?,
    canManage: Boolean,
    onSetRole: (String) -> Unit,
    onRemove: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.Person,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            Text(
                email,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            roleLabel,
            style = MaterialTheme.typography.labelSmall,
            color = AccentPurple,
            fontWeight = FontWeight.SemiBold
        )
        if (canManage) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "Manage $name",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    // Admin is a co-manager: everything the owner can do except delete the
                    // household. Offered as a promotion from member, and a demotion back.
                    if (memberRole != Permissions.ROLE_ADMIN) {
                        DropdownMenuItem(
                            text = { Text("Make admin") },
                            onClick = {
                                menuOpen = false
                                onSetRole(Permissions.ROLE_ADMIN)
                            }
                        )
                    }
                    if (memberRole != Permissions.ROLE_MEMBER) {
                        DropdownMenuItem(
                            text = { Text("Make member") },
                            onClick = {
                                menuOpen = false
                                onSetRole(Permissions.ROLE_MEMBER)
                            }
                        )
                    }
                    if (memberRole != Permissions.ROLE_GUEST) {
                        DropdownMenuItem(
                            text = { Text("Make guest") },
                            onClick = {
                                menuOpen = false
                                onSetRole(Permissions.ROLE_GUEST)
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Remove from household", color = ExpenseRed) },
                        onClick = {
                            menuOpen = false
                            confirmRemove = true
                        }
                    )
                }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove $name?") },
            text = {
                Text(
                    "They lose access to this household immediately. Expenses they already " +
                        "added stay, and they can rejoin with the invite code."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRemove()
                    confirmRemove = false
                }) { Text("Remove from household", color = ExpenseRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("Cancel") }
            }
        )
    }
}
