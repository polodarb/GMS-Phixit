package ua.polodarb.gmsphixit.presentation.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ua.polodarb.gmsphixit.core.phixit.DatabaseConnectionStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatabaseConnectionStatusCard(
    connectionStatus: DatabaseConnectionStatus,
    connectionDetails: String,
    retryCount: Int,
    onRetryConnection: () -> Unit,
    onCheckConnection: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = when (connectionStatus) {
                is DatabaseConnectionStatus.Connecting -> MaterialTheme.colorScheme.primaryContainer
                is DatabaseConnectionStatus.Connected -> MaterialTheme.colorScheme.tertiaryContainer
                is DatabaseConnectionStatus.Failed -> MaterialTheme.colorScheme.errorContainer
                is DatabaseConnectionStatus.Retrying -> MaterialTheme.colorScheme.secondaryContainer
                is DatabaseConnectionStatus.Disconnected -> MaterialTheme.colorScheme.surfaceVariant
                is DatabaseConnectionStatus.Checking -> MaterialTheme.colorScheme.primaryContainer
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
                        imageVector = when (connectionStatus) {
                            is DatabaseConnectionStatus.Connecting -> Icons.Default.Sync
                            is DatabaseConnectionStatus.Connected -> Icons.Default.CheckCircle
                            is DatabaseConnectionStatus.Failed -> Icons.Default.Error
                            is DatabaseConnectionStatus.Retrying -> Icons.Default.Refresh
                            is DatabaseConnectionStatus.Disconnected -> Icons.Default.LinkOff
                            is DatabaseConnectionStatus.Checking -> Icons.Default.Search
                        },
                        contentDescription = "Database Connection Status",
                        tint = when (connectionStatus) {
                            is DatabaseConnectionStatus.Connecting -> MaterialTheme.colorScheme.onPrimaryContainer
                            is DatabaseConnectionStatus.Connected -> MaterialTheme.colorScheme.onTertiaryContainer
                            is DatabaseConnectionStatus.Failed -> MaterialTheme.colorScheme.onErrorContainer
                            is DatabaseConnectionStatus.Retrying -> MaterialTheme.colorScheme.onSecondaryContainer
                            is DatabaseConnectionStatus.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant
                            is DatabaseConnectionStatus.Checking -> MaterialTheme.colorScheme.onPrimaryContainer
                        }
                    )
                    
                    Spacer(modifier = Modifier.width(12.dp))
                    
                    Text(
                        text = when (connectionStatus) {
                            is DatabaseConnectionStatus.Connecting -> "Connecting to Database"
                            is DatabaseConnectionStatus.Connected -> "Database Connected"
                            is DatabaseConnectionStatus.Failed -> "Connection Failed"
                            is DatabaseConnectionStatus.Retrying -> "Retrying Connection"
                            is DatabaseConnectionStatus.Disconnected -> "Database Disconnected"
                            is DatabaseConnectionStatus.Checking -> "Checking Connection"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = when (connectionStatus) {
                            is DatabaseConnectionStatus.Connecting -> MaterialTheme.colorScheme.onPrimaryContainer
                            is DatabaseConnectionStatus.Connected -> MaterialTheme.colorScheme.onTertiaryContainer
                            is DatabaseConnectionStatus.Failed -> MaterialTheme.colorScheme.onErrorContainer
                            is DatabaseConnectionStatus.Retrying -> MaterialTheme.colorScheme.onSecondaryContainer
                            is DatabaseConnectionStatus.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant
                            is DatabaseConnectionStatus.Checking -> MaterialTheme.colorScheme.onPrimaryContainer
                        }
                    )
                }
                
                // Action buttons
                when (connectionStatus) {
                    is DatabaseConnectionStatus.Connected -> {
                        IconButton(
                            onClick = { onCheckConnection() }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Check Connection"
                            )
                        }
                    }
                    is DatabaseConnectionStatus.Failed -> {
                        IconButton(
                            onClick = { onRetryConnection() }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Retry Connection"
                            )
                        }
                    }
                    is DatabaseConnectionStatus.Disconnected -> {
                        IconButton(
                            onClick = { onRetryConnection() }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Retry Connection"
                            )
                        }
                    }
                    else -> {
                        IconButton(
                            onClick = { onCheckConnection() }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Check Status"
                            )
                        }
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            // Connection Details
            if (connectionDetails.isNotEmpty()) {
                Text(
                    text = connectionDetails,
                    style = MaterialTheme.typography.bodyMedium,
                    color = when (connectionStatus) {
                        is DatabaseConnectionStatus.Connecting -> MaterialTheme.colorScheme.onPrimaryContainer
                        is DatabaseConnectionStatus.Connected -> MaterialTheme.colorScheme.onTertiaryContainer
                        is DatabaseConnectionStatus.Failed -> MaterialTheme.colorScheme.onErrorContainer
                        is DatabaseConnectionStatus.Retrying -> MaterialTheme.colorScheme.onSecondaryContainer
                        is DatabaseConnectionStatus.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant
                        is DatabaseConnectionStatus.Checking -> MaterialTheme.colorScheme.onPrimaryContainer
                    }
                )
                
                Spacer(modifier = Modifier.height(12.dp))
            }
            
            // Retry Count Display
            if (retryCount > 0 && connectionStatus is DatabaseConnectionStatus.Failed) {
                Text(
                    text = "Retry attempts: $retryCount/3",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                
                Spacer(modifier = Modifier.height(12.dp))
            }
            
            // Action Buttons
            when (connectionStatus) {
                is DatabaseConnectionStatus.Connected -> {
                    Button(
                        onClick = { onCheckConnection() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.tertiary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Check Connection")
                    }
                }
                
                is DatabaseConnectionStatus.Failed -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onRetryConnection() },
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
                            onClick = { onCheckConnection() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Check")
                        }
                    }
                }
                
                is DatabaseConnectionStatus.Disconnected -> {
                    Button(
                        onClick = { onRetryConnection() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reconnect")
                    }
                }
                
                is DatabaseConnectionStatus.Connecting, is DatabaseConnectionStatus.Checking -> {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    Text(
                        text = "Please wait...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                
                is DatabaseConnectionStatus.Retrying -> {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.secondary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    Text(
                        text = "Retrying connection...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
    }
}
