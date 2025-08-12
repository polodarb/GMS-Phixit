package ua.polodarb.gmsphixit.presentation.feature.flagsChanger

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableFlagModel
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableBoolFlag
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableIntFlag
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableFloatFlag
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableStringFlag
import ua.polodarb.gmsphixit.core.phixit.model.ParcelableExtensionFlag

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FlagsChangerScreen(
    viewModel: FlagsChangerViewModel,
    packageName: String,
    appName: String,
    onBack: () -> Unit
) {
    val state by viewModel::state
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(packageName) {
        viewModel.loadFlags(packageName)
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = appName,
                        maxLines = 1,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onBack()
                        },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { viewModel.showAddDialog() },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Flag")
            }
        }
    ) { paddingValues ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
                .clip(RoundedCornerShape(32.dp, 32.dp, 0.dp, 0.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .padding(top = 20.dp)
            ) {
                TextField(
                    value = state.searchQuery,
                    onValueChange = { viewModel.onSearch(it) },
                    maxLines = 1,
                    placeholder = { Text("Search flags") },
                    shape = MaterialTheme.shapes.extraLarge,
                    trailingIcon = {
                        Icon(Icons.Outlined.Search, contentDescription = "Search")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 20.dp)
                        .height(56.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent
                    )
                )

                state.error?.let { error ->
                    Card(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = error,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                onClick = { viewModel.clearError() }
                            ) {
                                Text("Dismiss")
                            }
                        }
                    }
                }

                Box(Modifier.weight(1f)) {
                    when {
                        state.isLoading -> {
                            LoadingIndicator(
                                Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.Center)
                                    .size(96.dp)
                            )
                        }

                        state.filteredFlags.isEmpty() && !state.isLoading -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (state.searchQuery.isBlank()) "No flags found" else "No flags match your search",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        else -> {
                            FlagTypeTabsContent(
                                flags = state.filteredFlags,
                                packageName = packageName,
                                onFlagUpdate = { flagName, newValue ->
                                    viewModel.updateFlag(flagName, newValue)
                                }
                            )
                        }
                    }
                }
            }
        }

        if (state.showAddDialog) {
            AddFlagDialog(
                flagName = state.newFlagName,
                flagValue = state.newFlagValue,
                onFlagNameChange = { viewModel.updateNewFlagName(it) },
                onFlagValueChange = { viewModel.updateNewFlagValue(it) },
                onConfirm = {
                    viewModel.addFlag(state.newFlagName, state.newFlagValue)
                },
                onDismiss = { viewModel.hideAddDialog() }
            )
        }
    }
}

@Composable
private fun FlagItem(
    flag: ParcelableFlagModel,
    packageName: String = "",
    onToggle: (Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val checked = (flag.value as? Boolean) == true
    val displayName = flag.getDisplayName(packageName)
    val isDecoded = displayName != flag.name
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = RoundedCornerShape(24.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                // Show the descriptive name as primary text
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                
                // If decoded, show the original flag ID as secondary text
                if (isDecoded) {
                    Text(
                        text = "Flag ID: ${flag.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            
            // Add a small indicator if the flag was decoded
            if (isDecoded) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Text(
                        text = "🔍",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            
            Switch(
                checked = checked,
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle(it)
                }
            )
        }
    }
}

@Composable
private fun AddFlagDialog(
    flagName: String,
    flagValue: Boolean,
    onFlagNameChange: (String) -> Unit,
    onFlagValueChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add New Flag") },
        text = {
            Column {
                OutlinedTextField(
                    value = flagName,
                    shape = MaterialTheme.shapes.extraLarge,
                    onValueChange = onFlagNameChange,
                    maxLines = 1,
                    label = { Text("Flag Name") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.extraLarge)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text("Value:", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.weight(1f))
                    Switch(
                        checked = flagValue,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onFlagValueChange(it)
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = flagName.isNotBlank()
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FlagTypeTabsContent(
    flags: List<ParcelableFlagModel>,
    packageName: String,
    onFlagUpdate: (String, Any) -> Unit
) {
    // Group flags by type
    val flagGroups = remember(flags) {
        flags.groupBy { flag ->
            when (flag) {
                is ParcelableBoolFlag -> "Boolean"
                is ParcelableIntFlag -> "Integer"
                is ParcelableFloatFlag -> "Float"
                is ParcelableStringFlag -> "String"
                is ParcelableExtensionFlag -> "Extension"
                else -> "Other"
            }
        }
    }
    
    val availableTypes = remember(flagGroups) {
        listOf("Boolean", "Integer", "Float", "String", "Extension", "Other").filter { 
            flagGroups[it]?.isNotEmpty() == true 
        }
    }
    
    if (availableTypes.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No flags available",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    
    val pagerState = rememberPagerState(pageCount = { availableTypes.size })
    val scope = rememberCoroutineScope()
    
    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        // Tab Row
        TabRow(
            selectedTabIndex = pagerState.currentPage,
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            availableTypes.forEachIndexed { index, type ->
                val flagCount = flagGroups[type]?.size ?: 0
                Tab(
                    selected = pagerState.currentPage == index,
                    onClick = {
                        scope.launch {
                            pagerState.animateScrollToPage(index)
                        }
                    },
                    text = {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = type,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (pagerState.currentPage == index) FontWeight.SemiBold else FontWeight.Normal
                            )
                            if (flagCount > 0) {
                                Text(
                                    text = "($flagCount)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                )
            }
        }
        
        // Tab Content
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f)
        ) { pageIndex ->
            val currentType = availableTypes[pageIndex]
            val currentFlags = flagGroups[currentType] ?: emptyList()
            
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    items = currentFlags
                ) { flag ->
                    when (flag) {
                        is ParcelableBoolFlag -> {
                            BoolFlagItem(
                                flag = flag,
                                packageName = packageName,
                                onToggle = { newValue ->
                                    onFlagUpdate(flag.name, newValue)
                                }
                            )
                        }
                        is ParcelableIntFlag -> {
                            IntFlagItem(
                                flag = flag,
                                packageName = packageName,
                                onValueChange = { newValue ->
                                    onFlagUpdate(flag.name, newValue)
                                }
                            )
                        }
                        is ParcelableFloatFlag -> {
                            FloatFlagItem(
                                flag = flag,
                                packageName = packageName,
                                onValueChange = { newValue ->
                                    onFlagUpdate(flag.name, newValue)
                                }
                            )
                        }
                        is ParcelableStringFlag -> {
                            StringFlagItem(
                                flag = flag,
                                packageName = packageName,
                                onValueChange = { newValue ->
                                    onFlagUpdate(flag.name, newValue)
                                }
                            )
                        }
                        else -> {
                            GenericFlagItem(
                                flag = flag,
                                packageName = packageName
                            )
                        }
                    }
                }
                item {
                    Spacer(Modifier.navigationBarsPadding())
                }
            }
        }
    }
}

@Composable
private fun BoolFlagItem(
    flag: ParcelableBoolFlag,
    packageName: String,
    onToggle: (Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val checked = flag.value
    val displayName = flag.getDisplayName(packageName)
    val isDecoded = displayName != flag.name
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = RoundedCornerShape(24.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                
                if (isDecoded) {
                    Text(
                        text = "Flag ID: ${flag.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                
                Text(
                    text = "Type: Boolean",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            
            if (isDecoded) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Text(
                        text = "🔍",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            
            Switch(
                checked = checked,
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle(it)
                }
            )
        }
    }
}

@Composable
private fun IntFlagItem(
    flag: ParcelableIntFlag,
    packageName: String,
    onValueChange: (Long) -> Unit
) {
    val displayName = flag.getDisplayName(packageName)
    val isDecoded = displayName != flag.name
    var isEditing by remember { mutableStateOf(false) }
    var editText by remember(flag.value) { mutableStateOf(flag.value.toString()) }
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    
                    if (isDecoded) {
                        Text(
                            text = "Flag ID: ${flag.name}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    
                    Text(
                        text = "Type: Integer",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                
                if (isDecoded) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "🔍",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            
            if (isEditing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        label = { Text("Value") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            try {
                                val newValue = editText.toLong()
                                onValueChange(newValue)
                                isEditing = false
                            } catch (e: NumberFormatException) {
                                // Handle invalid input
                            }
                        }
                    ) {
                        Text("Save")
                    }
                    TextButton(
                        onClick = {
                            editText = flag.value.toString()
                            isEditing = false
                        }
                    ) {
                        Text("Cancel")
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Value: ${flag.value}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { isEditing = true }
                    ) {
                        Text("Edit")
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatFlagItem(
    flag: ParcelableFloatFlag,
    packageName: String,
    onValueChange: (Double) -> Unit
) {
    val displayName = flag.getDisplayName(packageName)
    val isDecoded = displayName != flag.name
    var isEditing by remember { mutableStateOf(false) }
    val floatValue = remember(flag.value) { 
        java.lang.Double.longBitsToDouble(flag.value)
    }
    var editText by remember(floatValue) { mutableStateOf(floatValue.toString()) }
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    
                    if (isDecoded) {
                        Text(
                            text = "Flag ID: ${flag.name}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    
                    Text(
                        text = "Type: Float",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                
                if (isDecoded) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "🔍",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            
            if (isEditing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        label = { Text("Value") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            try {
                                val newValue = editText.toDouble()
                                onValueChange(newValue)
                                isEditing = false
                            } catch (e: NumberFormatException) {
                                // Handle invalid input
                            }
                        }
                    ) {
                        Text("Save")
                    }
                    TextButton(
                        onClick = {
                            editText = floatValue.toString()
                            isEditing = false
                        }
                    ) {
                        Text("Cancel")
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Value: $floatValue",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { isEditing = true }
                    ) {
                        Text("Edit")
                    }
                }
            }
        }
    }
}

@Composable
private fun StringFlagItem(
    flag: ParcelableStringFlag,
    packageName: String,
    onValueChange: (String) -> Unit
) {
    val displayName = flag.getDisplayName(packageName)
    val isDecoded = displayName != flag.name
    var isEditing by remember { mutableStateOf(false) }
    var editText by remember(flag.value) { mutableStateOf(flag.value) }
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    
                    if (isDecoded) {
                        Text(
                            text = "Flag ID: ${flag.name}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    
                    Text(
                        text = "Type: String",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                
                if (isDecoded) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "🔍",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            
            if (isEditing) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        label = { Text("Value") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = {
                                onValueChange(editText)
                                isEditing = false
                            }
                        ) {
                            Text("Save")
                        }
                        TextButton(
                            onClick = {
                                editText = flag.value
                                isEditing = false
                            }
                        ) {
                            Text("Cancel")
                        }
                    }
                }
            } else {
                Column {
                    Text(
                        text = "Value:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = flag.value.take(100) + if (flag.value.length > 100) "..." else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        OutlinedButton(
                            onClick = { isEditing = true }
                        ) {
                            Text("Edit")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GenericFlagItem(
    flag: ParcelableFlagModel,
    packageName: String
) {
    val displayName = flag.getDisplayName(packageName)
    val isDecoded = displayName != flag.name
    
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = RoundedCornerShape(24.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                
                if (isDecoded) {
                    Text(
                        text = "Flag ID: ${flag.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                
                Text(
                    text = "Type: ${flag::class.simpleName ?: "Unknown"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(top = 4.dp)
                )
                
                Text(
                    text = "Value: ${flag.value}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            
            if (isDecoded) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = "🔍",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}
