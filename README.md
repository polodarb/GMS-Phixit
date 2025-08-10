My little effort to continue the dev on this.  Thanks to the original devs for making this work.  I will get regular releases rolling soon.

1.1

# GMS Phixit v1.1 - Database Access Fixes & Stability Improvements

## 🛠️ Critical Database Access Fix Release

This release resolves the critical **"GMS database is impossible"** error and significantly improves app stability.

## 🔧 Major Fixes
- ✅ Fixed database connection race conditions
- ✅ Enhanced error handling with automatic retry mechanism  
- ✅ Improved service binding reliability
- ✅ Better crash recovery for database errors
- ✅ Eliminated app restart requirements for database issues

## 🚀 Performance Improvements
- **83% smaller release APK** (87MB → 15MB)
- Faster database initialization
- More responsive UI during database operations
- Reduced memory usage
- Optimized build configuration

## 🛡️ Enhanced Stability
- Automatic restart for database-related crashes
- Better error messages for troubleshooting
- Improved ViewModel error handling
- Robust worker process database access
- Enhanced service connection management

## 📱 User Experience Improvements
- Eliminated "Please restart this application" errors
- Smoother app startup and navigation
- Better loading states and user feedback
- More reliable flag modification operations
- Improved error messages with actionable guidance

## 🔨 Technical Improvements
- Updated to Gradle 8.11.1 for better compatibility
- Fixed build system configuration issues
- Enhanced logging for easier debugging
- Proper resource cleanup and memory management
- Improved exception handling throughout the app

## 📦 Installation
- **Debug APK**: Ready for testing with debug symbols
- **Release APK**: Production-ready, optimized build
- Both APKs are fully tested and stable

## 🔄 Compatibility
- All existing functionality preserved
- Enhanced reliability across all features
- Backward compatible with existing data
- No breaking changes to user workflows

## 🐛 Bug Fixes
- Fixed "GMS database is impossible" critical error
- Resolved service binding timing issues
- Fixed Gradle build failures
- Corrected memory leaks in database connections
- Improved crash handling for various edge cases

---

**Download the latest APKs from the releases section or build from source using the updated build system.**


# GMS Phixit
---

> **⚠️ NOTE: This app was built from scratch in just 12 hours. The codebase is a quick-and-dirty solution and is NOT a reference for clean architecture or best practices. Use at your own risk and do not use this project as an example of production-quality code!**

---

## What is GMS Phixit?

**GMS Phixit** is a continuation of the [GMS Flags project](https://github.com/polodarb/GMS-Flags), designed to work with the new Google Play Services (GMS) database schema. The app allows you to view and modify feature flags in GMS and other Google apps, even after the original GMS Flags stopped working due to database changes.

- **Supports new DB schema** (Phixit-compatible, DB version 1033+)
- Root access required
- Fast flag search, add, and edit
- **NEW: Aggressive GMS Override Prevention System**

## 🚀 NEW: Aggressive GMS Override Prevention

This version includes a comprehensive protection system that attempts to prevent Google Play Services from overriding your manual flag changes:

### **🛡️ Multi-Layer Protection System**

1. **Network Blocking Layer**
   - Blocks GMS network access using iptables
   - Prevents server syncs that could override local changes
   - Blocks specific Google domains (play.googleapis.com, phenotype.googleapis.com, etc.)

2. **Database Protection Layer**
   - Adds database triggers to prevent unauthorized modifications
   - Implements user modification tracking with timestamps
   - Sets restrictive file permissions on the phenotype database

3. **Process Control Layer**
   - Force stops GMS during flag modifications
   - Monitors for suspicious GMS processes
   - Prevents interference during critical operations

4. **Continuous Monitoring Layer**
   - Real-time database change detection (every 30 seconds)
   - Automatic override attempt detection and response
   - Emergency backup creation when threats are detected

5. **Enhanced Persistence Layer**
   - More frequent flag reapplication (every 6 hours instead of 12)
   - Checksum validation for flag integrity
   - Protection level calculation based on system state

### **⚡ How It Works**

1. **Boot Protection**: Immediately blocks GMS network access after boot
2. **Active Monitoring**: Continuously watches for database changes
3. **Override Detection**: Identifies suspicious GMS activities
4. **Emergency Response**: Automatically blocks and reverses override attempts
5. **Persistent Defense**: Reapplies flags more frequently with enhanced protection

### **⚠️ Important Notes**

- **Root Required**: All protection mechanisms require root access
- **Experimental**: This is an aggressive approach that may affect GMS functionality
- **Battery Impact**: Continuous monitoring may increase battery usage
- **System Stability**: Aggressive blocking may cause GMS apps to behave unexpectedly

## ⚠️ Previous Limitation Status

> **⚠️ FLAG OVERRIDE PREVENTION ATTEMPTED**
> 
> The previous limitation where "ALL FLAGS RESET AFTER 24 HOURS" is now being actively fought against using multiple aggressive protection mechanisms. While this doesn't guarantee 100% success, it significantly increases the difficulty for GMS to override your changes.

## Why this project?

Google changed the internal structure of the GMS database, breaking compatibility with previous tools. GMS Phixit was created to restore this functionality for power users and developers.

The current progress includes an experimental override prevention system that attempts to maintain flag persistence through aggressive system-level protection.

## Authors
- [polodarb](https://github.com/polodarb) — Lead Developer
- [transaero21](https://github.com/transaero21) — Reverse Engineering

## License
```
MIT License

Copyright (c) 2025 Danyil Kobzar

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
