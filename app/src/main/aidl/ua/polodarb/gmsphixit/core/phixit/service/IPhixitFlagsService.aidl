package ua.polodarb.gmsphixit.core.phixit.service;

import ua.polodarb.gmsphixit.core.phixit.model.ParcelableFlagModel;

interface IPhixitFlagsService {
    List<ParcelableFlagModel> getAllFlags(String packageName);

    List<ParcelableFlagModel> getBoolFlags(String packageName);

    void updateFlag(String packageName, String flagName, boolean newValue);
    void addBoolFlag(String packageName, String flagName, boolean value);

    List<String> getAllConfigPackages();

    int getDbVersion();
    
    // New method to rescan database schema for features
    boolean rescanDatabaseSchema();
    
    // Method to get enhanced package discovery with feature counts
    List<String> getEnhancedConfigPackages();
    
    // Schema compatibility and validation methods
    boolean isPhixitSchemaSupported();
    String getSchemaInfo();
}