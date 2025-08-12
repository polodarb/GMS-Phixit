package ua.polodarb.gmsphixit.core.phixit.model

data class DatabaseInitializationState(
    val isInitialized: Boolean = false,
    val error: String? = null
)
