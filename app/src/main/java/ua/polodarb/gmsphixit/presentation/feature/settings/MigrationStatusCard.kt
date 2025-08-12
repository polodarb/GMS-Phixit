package ua.polodarb.gmsphixit.presentation.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ua.polodarb.gmsphixit.core.phixit.MigrationStatus
import ua.polodarb.gmsphixit.core.phixit.MigrationType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MigrationStatusCard(
    migrationStatus: MigrationStatus,
    migrationProgress: Float,
    migrationDetails: String,
    onStartMigration: (MigrationType) -> Unit,
    onCancelMigration: () -> Unit,
    onResetStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = when (migrationStatus) {
                is MigrationStatus.Idle -> MaterialTheme.colorScheme.surfaceContainerLow
                is MigrationStatus.InProgress -> MaterialTheme.colorScheme.primaryContainer
                is MigrationStatus.Completed -> MaterialTheme.colorScheme.tertiaryContainer
                is MigrationStatus.Failed -> MaterialTheme.colorScheme.errorContainer
                is MigrationStatus.Cancelled -> MaterialTheme.colorScheme.surfaceVariant
            }
        ),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when (migrationStatus) {
                            is MigrationStatus.Idle -> Icons.Default.Build
                            is MigrationStatus.InProgress -> Icons.Default.Sync
                            is MigrationStatus.Completed -> Icons.Default.CheckCircle
                            is MigrationStatus.Failed -> Icons.Default.Error
                            is MigrationStatus.Cancelled -> Icons.Default.Cancel
                        },
                        contentDescription = "Migration Status",
                        tint = when (migrationStatus) {
                            is MigrationStatus.Idle -> MaterialTheme.colorScheme.onSurface
                            is MigrationStatus.InProgress -> MaterialTheme.colorScheme.onPrimaryContainer
                            is MigrationStatus.Completed -> MaterialTheme.colorScheme.onTertiaryContainer
                            is MigrationStatus.Failed -> MaterialTheme.colorScheme.onErrorContainer
                            is MigrationStatus.Cancelled -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    
                    Spacer(modifier = Modifier.width(12.dp))
                    
                    Text(
                        text = when (migrationStatus) {
                            is MigrationStatus.Idle -> "Database Migration"
                            is MigrationStatus.InProgress -> "Migration in Progress"
                            is MigrationStatus.Completed -> "Migration Completed"
                            is MigrationStatus.Failed -> "Migration Failed"
                            is MigrationStatus.Cancelled -> "Migration Cancelled"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = when (migrationStatus) {
                            is MigrationStatus.Idle -> MaterialTheme.colorScheme.onSurface
                            is MigrationStatus.InProgress -> MaterialTheme.colorScheme.onPrimaryContainer
                            is MigrationStatus.Completed -> MaterialTheme.colorScheme.onTertiaryContainer
                            is MigrationStatus.Failed -> MaterialTheme.colorScheme.onErrorContainer
                            is MigrationStatus.Cancelled -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                
                // Action buttons
                when (migrationStatus) {
                    is MigrationStatus.Idle -> {
                        IconButton(
                            onClick = { onResetStatus() }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reset Status"
                            )
                        }
                    }
                    is MigrationStatus.InProgress -> {
                        IconButton(
                            onClick = { onCancelMigration() }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = "Cancel Migration"
                            )
                        }
                    }
                    else -> {
                        IconButton(
                            onClick = { onResetStatus() }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reset Status"
                            )
                        }
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            // Migration Type Display
            if (migrationStatus is MigrationStatus.InProgress || migrationStatus is MigrationStatus.Completed) {
                val migrationType = when (migrationStatus) {
                    is MigrationStatus.InProgress -> migrationStatus.migrationType
                    is MigrationStatus.Completed -> migrationStatus.migrationType
                    else -> null
                }
                
                migrationType?.let { type ->
                    Text(
                        text = type.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    
                    Text(
                        text = type.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
            
            // Progress Bar
            if (migrationStatus is MigrationStatus.InProgress) {
                LinearProgressIndicator(
                    progress = { migrationProgress },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                
                Spacer(modifier = Modifier.height(8.dp))
                
                Text(
                    text = "${(migrationProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            
            // Details
            if (migrationDetails.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                
                Text(
                    text = migrationDetails,
                    style = MaterialTheme.typography.bodyMedium,
                    color = when (migrationStatus) {
                        is MigrationStatus.Idle -> MaterialTheme.colorScheme.onSurfaceVariant
                        is MigrationStatus.InProgress -> MaterialTheme.colorScheme.onPrimaryContainer
                        is MigrationStatus.Completed -> MaterialTheme.colorScheme.onTertiaryContainer
                        is MigrationStatus.Failed -> MaterialTheme.colorScheme.onErrorContainer
                        is MigrationStatus.Cancelled -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            
            // Action Buttons
            if (migrationStatus is MigrationStatus.Idle) {
                Spacer(modifier = Modifier.height(16.dp))
                
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onStartMigration(MigrationType.SCHEMA_REBUILD) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Schema Rebuild")
                    }
                    
                    Button(
                        onClick = { onStartMigration(MigrationType.SCHEMA_UPGRADE) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Upgrade,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Schema Upgrade")
                    }
                    
                    Button(
                        onClick = { onStartMigration(MigrationType.DATA_MIGRATION) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.tertiary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.DataUsage,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Data Migration")
                    }
                    
                    OutlinedButton(
                        onClick = { onStartMigration(MigrationType.FULL_REBUILD) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Full Rebuild (Advanced)")
                    }
                }
            }
            
            // Status-specific actions
            when (migrationStatus) {
                is MigrationStatus.Completed -> {
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Button(
                        onClick = { onResetStatus() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.tertiary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Continue")
                    }
                }
                
                is MigrationStatus.Failed -> {
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onResetStatus() },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Retry")
                        }
                        
                        OutlinedButton(
                            onClick = { onResetStatus() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Dismiss")
                        }
                    }
                }
                
                is MigrationStatus.Cancelled -> {
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Button(
                        onClick = { onResetStatus() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reset Status")
                    }
                }
                
                else -> { /* No additional actions */ }
            }
        }
    }
}
