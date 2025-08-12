package ua.polodarb.gmsphixit.presentation.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.rounded.QrCodeScanner

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Settings & Management",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onBack()
                        },
                        modifier = Modifier.padding(horizontal = 8.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
                .clip(RoundedCornerShape(32.dp, 32.dp, 0.dp, 0.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 16.dp)
                    .clip(RoundedCornerShape(24.dp, 24.dp, 0.dp, 0.dp)),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // App Information Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = "GMS Phixit",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "A continuation of GMS Flags with support for the new DB schema",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "This app is an intermediate result in the process of reversing the new DB schema, which broke GMS Flags.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Database Connection Status Card
                val connectionStatus = viewModel.connectionStatus.collectAsState().value
                val connectionDetails = viewModel.connectionDetails.collectAsState().value
                val retryCount = viewModel.retryCount.collectAsState().value
                
                DatabaseConnectionStatusCard(
                    connectionStatus = connectionStatus,
                    connectionDetails = connectionDetails,
                    retryCount = retryCount,
                    onRetryConnection = { viewModel.retryConnection() },
                    onCheckConnection = { viewModel.checkConnection() }
                )

                // Database Version Status
                val dbVersion = viewModel.dbVersion.collectAsState().value
                val packageCount = viewModel.packageCount.collectAsState().value
                
                if (dbVersion > 0) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (dbVersion >= 1033) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.errorContainer
                        ),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp)
                        ) {
                            Text(
                                text = "DB Version: $dbVersion",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (dbVersion >= 1033) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onErrorContainer
                            )

                            if (dbVersion >= 1033) {
                                Text(
                                    text = "New schema is used (Phixit-compatible)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            } else {
                                Text(
                                    text = "The old schema is used. This app will NOT work. Please use GMS Flags instead.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Database Migration Status Card
                val migrationStatus = viewModel.migrationStatus.collectAsState().value
                val migrationProgress = viewModel.migrationProgress.collectAsState().value
                val migrationDetails = viewModel.migrationDetails.collectAsState().value
                
                MigrationStatusCard(
                    migrationStatus = migrationStatus,
                    migrationProgress = migrationProgress,
                    migrationDetails = migrationDetails,
                    onStartMigration = { migrationType -> viewModel.startMigration(migrationType) },
                    onCancelMigration = { viewModel.cancelMigration() },
                    onResetStatus = { viewModel.resetMigrationStatus() }
                )

                // Database Management Section
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = "🗄️ Database Management",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Database Version:")
                            Text(
                                text = dbVersion.toString(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Discovered Packages:")
                            Text(
                                text = packageCount?.toString() ?: "Unknown",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        val isRescanning = viewModel.isRescanning.collectAsState().value
                        val rescanResult = viewModel.rescanResult.collectAsState().value
                        
                        Button(
                            onClick = { viewModel.rescanDatabaseSchema() },
                            enabled = !isRescanning,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isRescanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("🔄 Rescan Database Schema")
                        }
                        
                        rescanResult?.let { result ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = result,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (result.startsWith("✅")) Color.Green else Color.Red
                            )
                            Row {
                                Spacer(modifier = Modifier.weight(1f))
                                TextButton(onClick = { viewModel.clearRescanResult() }) {
                                    Text("Dismiss")
                                }
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        OutlinedButton(
                            onClick = { viewModel.analyzeDatabaseSchema() },
                            enabled = !viewModel.isAnalyzing.collectAsState().value,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (viewModel.isAnalyzing.collectAsState().value) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("🔍 Analyze Schema Structure")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.validateDatabaseIntegrity() },
                            enabled = !viewModel.isValidating.collectAsState().value,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (viewModel.isValidating.collectAsState().value) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("✅ Validate Database Integrity")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.optimizeDatabase() },
                            enabled = !viewModel.isOptimizing.collectAsState().value,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (viewModel.isOptimizing.collectAsState().value) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("⚡ Optimize Database Performance")
                        }
                    }
                }

                // Feature Flag Management Section
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = "🚩 Feature Flag Management",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        // Flag Decoder Statistics
                        val decoderStats = ua.polodarb.gmsphixit.core.decoder.GMSFlagDecoder.getDecoderStats()
                        
                        Text(
                            text = "${decoderStats.totalMappings} known flag mappings",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        
                        Text(
                            text = "${decoderStats.categories} feature categories",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        
                        Text(
                            text = "Converts numeric flag IDs to human-readable descriptions",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        OutlinedButton(
                            onClick = { viewModel.clearFlagDecoderCache() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("🗑️ Clear Decoder Cache")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.exportFlagMappings() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("📤 Export Flag Mappings")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.importFlagMappings() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("📥 Import Flag Mappings")
                        }
                    }
                }

                // Flag Protection Section
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = "🛡️ Flag Protection",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        val protectionStatus = viewModel.protectionStatus.collectAsState().value
                        val persistedFlagsCount = viewModel.persistedFlagsCount.collectAsState().value
                        val isReapplying = viewModel.isReapplying.collectAsState().value
                        val reapplyResult = viewModel.reapplyResult.collectAsState().value
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Protection Status:")
                            Text(
                                text = protectionStatus,
                                color = when {
                                    protectionStatus.startsWith("✅") -> Color.Green
                                    protectionStatus.startsWith("⚠️") -> Color(0xFFFF8C00) // Orange
                                    protectionStatus.startsWith("❌") -> Color.Red
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Persisted Flags:")
                            Text(
                                text = persistedFlagsCount.toString(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        Button(
                            onClick = { viewModel.reapplyAllFlags() },
                            enabled = !isReapplying && persistedFlagsCount > 0,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            if (isReapplying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("🔒 Reapply All Flags")
                        }
                        
                        reapplyResult?.let { result ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = result,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (result.startsWith("✅")) Color.Green else Color.Red
                            )
                            Row {
                                Spacer(modifier = Modifier.weight(1f))
                                TextButton(onClick = { viewModel.clearReapplyResult() }) {
                                    Text("Dismiss")
                                }
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        OutlinedButton(
                            onClick = { viewModel.enableAutoProtection() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("🔄 Enable Auto Protection")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.disableAutoProtection() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("⏸️ Disable Auto Protection")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.exportProtectedFlags() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("📤 Export Protected Flags")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.importProtectedFlags() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("📥 Import Protected Flags")
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        OutlinedButton(
                            onClick = { viewModel.refreshStatus() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("🔄 Refresh Status")
                        }
                    }
                }

                // System Monitoring Section
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = "📊 System Monitoring",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        OutlinedButton(
                            onClick = { viewModel.startSystemMonitoring() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("▶️ Start Monitoring")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.stopSystemMonitoring() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("⏹️ Stop Monitoring")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.generateSystemReport() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("📋 Generate System Report")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.exportSystemLogs() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("📤 Export System Logs")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.clearSystemLogs() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("🗑️ Clear System Logs")
                        }
                    }
                }

                // Advanced Tools Section
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = "🔧 Advanced Tools",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        OutlinedButton(
                            onClick = { viewModel.repairDatabase() },
                            enabled = !viewModel.isRepairing.collectAsState().value,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (viewModel.isRepairing.collectAsState().value) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("🔧 Repair Database")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.backupDatabase() },
                            enabled = !viewModel.isBackingUp.collectAsState().value,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (viewModel.isBackingUp.collectAsState().value) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("💾 Backup Database")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.restoreDatabase() },
                            enabled = !viewModel.isRestoring.collectAsState().value,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (viewModel.isRestoring.collectAsState().value) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("📥 Restore Database")
                        }
                        
                        OutlinedButton(
                            onClick = { viewModel.resetAllSettings() },
                            enabled = !viewModel.isResetting.collectAsState().value,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            if (viewModel.isResetting.collectAsState().value) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("⚠️ Reset All Settings")
                        }
                    }
                }

                // Developers Section
                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "Developers",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    shape = RoundedCornerShape(24.dp),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        val url = "https://github.com/polodarb".toUri()
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW, url
                        )
                        context.startActivity(intent)
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = "https://github.com/polodarb.png?size=100",
                            contentDescription = null,
                            error = rememberVectorPainter(Icons.Default.Person),
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "polodarb",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Lead Developer",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    shape = RoundedCornerShape(24.dp),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        val url = "https://github.com/transaero21".toUri()
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW, url
                        )
                        context.startActivity(intent)
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = "https://github.com/transaero21.png?size=100",
                            contentDescription = null,
                            error = rememberVectorPainter(Icons.Default.Person),
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "transaero21",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Reverse Engineer",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "Thanks to",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    shape = RoundedCornerShape(24.dp),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        val url = "https://github.com/MrFaDev".toUri()
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW, url
                        )
                        context.startActivity(intent)
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = "https://github.com/MrFaDev.png?size=100",
                            contentDescription = null,
                            error = rememberVectorPainter(Icons.Default.Person),
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "MrFaDev",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Community Contributor",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    shape = RoundedCornerShape(24.dp),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        val url = "https://github.com/Reiux".toUri()
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW, url
                        )
                        context.startActivity(intent)
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = "https://github.com/Reiux.png?size=100",
                            contentDescription = null,
                            error = rememberVectorPainter(Icons.Default.Person),
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Kazumi",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Community Contributor",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Important Notice
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            text = "⚠️ Important Notice",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "This is the first alpha version. The app is untested and its impact on devices is unknown. Use at your own risk.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Issue #1: ALL FLAGS RESET AFTER 24 HOURS. This app is released in hope that the community can find a solution.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                // Telegram Group Button
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        val url = "https://t.me/gmsflags_chat".toUri()
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW, url
                        )
                        context.startActivity(intent)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Text(
                        text = "Join our Telegram group",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }

                Spacer(modifier = Modifier.navigationBarsPadding())
            }
        }
    }
}
