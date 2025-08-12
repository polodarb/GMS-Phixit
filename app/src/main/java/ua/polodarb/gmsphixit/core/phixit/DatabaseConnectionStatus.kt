package ua.polodarb.gmsphixit.core.phixit

/**
 * Represents the current status of database connection
 */
sealed class DatabaseConnectionStatus {
    object Connecting : DatabaseConnectionStatus()
    object Connected : DatabaseConnectionStatus()
    data class Failed(val error: String) : DatabaseConnectionStatus()
    object Retrying : DatabaseConnectionStatus()
    object Disconnected : DatabaseConnectionStatus()
    object Checking : DatabaseConnectionStatus()
}
