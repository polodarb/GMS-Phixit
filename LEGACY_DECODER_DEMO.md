# Legacy Feature Decoder Demonstration

This document demonstrates the enhanced legacy decoding logic implemented in the GMS Flag Decoder for handling "Legacy_" features.

## Overview

The legacy decoder automatically detects flags that start with "Legacy_" and applies enhanced decoding logic to provide more descriptive and meaningful names for these legacy features.

## How It Works

1. **Detection**: The decoder automatically detects any flag name starting with "Legacy_"
2. **Extraction**: Removes the "Legacy_" prefix to get the original flag
3. **Analysis**: Applies pattern-based decoding based on the original flag structure
4. **Enhancement**: Generates descriptive names using legacy schema knowledge

## Legacy Decoding Examples

### Legacy GMS Flags (4-digit patterns)
- `Legacy_1234` → `Legacy_GMS_Core_234`
- `Legacy_2345` → `Legacy_GMS_Sync_345`
- `Legacy_3456` → `Legacy_GMS_Update_456`
- `Legacy_4567` → `Legacy_GMS_Security_567`
- `Legacy_5678` → `Legacy_GMS_Network_678`

### Legacy Play Store Flags (5-digit patterns)
- `Legacy_12345` → `Legacy_Store_Update_2345`
- `Legacy_23456` → `Legacy_Store_Download_3456`
- `Legacy_34567` → `Legacy_Store_Install_4567`
- `Legacy_45678` → `Legacy_Store_Security_5678`

### Legacy Photos Flags (6-digit patterns)
- `Legacy_123456` → `Legacy_Photo_Capture_23456`
- `Legacy_234567` → `Legacy_Photo_Edit_34567`
- `Legacy_345678` → `Legacy_Photo_Share_45678`
- `Legacy_456789` → `Legacy_Photo_Storage_56789`

### Legacy Maps Flags (7-digit patterns)
- `Legacy_1234567` → `Legacy_Map_Navigation_234567`
- `Legacy_2345678` → `Legacy_Map_Search_345678`
- `Legacy_3456789` → `Legacy_Map_Location_456789`

### Legacy Chrome Flags (8-digit patterns)
- `Legacy_12345678` → `Legacy_Chrome_Web_2345678`
- `Legacy_23456789` → `Legacy_Chrome_UI_3456789`

### Legacy Pattern-Based Decoding
- `Legacy_1000` → `Legacy_Update_000`
- `Legacy_2000` → `Legacy_Download_000`
- `Legacy_3000` → `Legacy_Network_000`
- `Legacy_4000` → `Legacy_Security_000`
- `Legacy_5000` → `Legacy_Performance_000`

### Legacy Ending Pattern Decoding
- `Legacy_12300` → `Legacy_Core_123`
- `Legacy_45601` → `Legacy_Enable_456`
- `Legacy_78902` → `Legacy_Disable_789`
- `Legacy_12310` → `Legacy_Feature_123`
- `Legacy_45620` → `Legacy_Advanced_456`
- `Legacy_78950` → `Legacy_Beta_789`
- `Legacy_12399` → `Legacy_Debug_123`

### Legacy Size-Based Decoding
- `Legacy_12` → `Legacy_Simple_12`
- `Legacy_123` → `Legacy_Standard_123`
- `Legacy_1234` → `Legacy_Standard_1234`
- `Legacy_12345` → `Legacy_Extended_12345`
- `Legacy_123456` → `Legacy_Extended_123456`
- `Legacy_1234567` → `Legacy_Advanced_1234567`
- `Legacy_12345678` → `Legacy_Advanced_12345678`

## Usage in Code

```kotlin
// The decoder automatically detects and handles legacy features
val decoder = GMSFlagDecoder

// Legacy features are automatically decoded
val decoded1 = decoder.decodeFlag("Legacy_1234") 
// Returns: "Legacy_GMS_Core_234"

val decoded2 = decoder.decodeFlag("Legacy_12345", "com.android.vending")
// Returns: "Legacy_Store_Update_2345"

val decoded3 = decoder.decodeFlag("Legacy_123456", "com.google.android.apps.photos")
// Returns: "Legacy_Photo_Capture_23456"

// Check if a flag is legacy
val isLegacy = decoder.isLegacyFlag("Legacy_1234") // Returns: true

// Get decoder statistics including legacy flags
val stats = decoder.getDecoderStats()
println("Total legacy flags: ${stats.legacyFlags}")
```

## Benefits

1. **Automatic Detection**: No manual intervention needed
2. **Enhanced Readability**: Legacy flags get meaningful descriptions
3. **Pattern Recognition**: Intelligent decoding based on flag structure
4. **Package Context**: Uses package information for better decoding
5. **Fallback Handling**: Graceful degradation for unknown patterns
6. **Performance**: Cached results for repeated lookups

## Implementation Details

The legacy decoder is integrated into the main `decodeFlag` method and automatically triggers when:
- A flag name starts with "Legacy_"
- The flag is processed through the standard decoding pipeline

The decoder maintains backward compatibility while providing enhanced functionality for legacy features.
