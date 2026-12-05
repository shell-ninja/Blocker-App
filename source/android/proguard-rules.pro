# Keep AccessibilityService, DeviceAdminReceiver, BootReceiver, and core tamper/security services
-keep public class com.blocker.BlockerAccessibilityService { *; }
-keep public class com.blocker.BlockerDeviceAdminReceiver { *; }
-keep public class com.blocker.BootReceiver { *; }
-keep public class com.blocker.AdbRelockReceiver { *; }
-keep public class com.blocker.BlockerForegroundService { *; }
-keep public class com.blocker.BlockerNotificationListenerService { *; }
-keep public class com.blocker.ProtectionWatchdogService { *; }

# Keep ProtectionStateCache, ScopedTamperGuard, TypingChallengeEngine, and Tamper engines
-keep class com.blocker.ProtectionStateCache { *; }
-keep class com.blocker.ScopedTamperGuard { *; }
-keep class com.blocker.ScopedTamperGuard$* { *; }
-keep class com.blocker.TypingChallengeEngine { *; }
-keep class com.blocker.TypingChallengeEngine$* { *; }
-keep class com.blocker.AccessibilityToggleMuteOverlay { *; }
-keep class com.blocker.AccessibilityMuteOverlayPolicy { *; }
-keep class com.blocker.PermissionAutoReturnMonitor { *; }
-keep class com.blocker.PermissionAutoReturnMonitor$* { *; }
-keep enum com.blocker.PermissionType { *; }
-keep class com.blocker.PendingPermissionReturn { *; }
-keep class com.blocker.GrantedPermissionFeedback { *; }
-keep class com.blocker.ProtectionRoutes { *; }
-keep class com.blocker.ProtectionActivationController { *; }
-keep interface com.blocker.ProtectionActivationBackend { *; }
-keep class com.blocker.TamperShieldManager { *; }
-keep class com.blocker.TamperGuardPolicy { *; }
-keep class com.blocker.TamperCurtainOverlay { *; }
-keep class com.blocker.DeviceOwnerController { *; }
-keep class com.blocker.MonotonicClockGuard { *; }
-keep class com.blocker.DebuggingUnlockGate { *; }
-keep enum com.blocker.DebuggingUnlockMode { *; }
-keep class com.blocker.DebuggingEnforcementController { *; }
-keep enum com.blocker.StandardEnforcementAction { *; }
-keep class com.blocker.DebuggingGateDecision { *; }

# Keep encrypted blocklist loaders & native JNI bridge
-keep class com.blocker.data.EncryptedBlocklistLoader { *; }
-keep class com.blocker.data.AdultAppBlockEngine { *; }
-keep class com.blocker.data.DecryptedAdultAppState { *; }
-keep class com.blocker.data.MappedBlocklistEngine { *; }
-keep class com.blocker.NativeBlockerBridge { *; }
-keepclasseswithmembernames class com.blocker.NativeBlockerBridge {
    native <methods>;
}
