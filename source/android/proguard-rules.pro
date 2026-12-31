# Core Android / Kotlin / Compose R8 safety attributes
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep AccessibilityService, DeviceAdminReceiver, BootReceiver, and core tamper/security services
-keep public class com.prachir.MainActivity { *; }
-keep public class com.prachir.MainApplication { *; }
-keep public class com.prachir.BlockerAccessibilityService { *; }
-keep public class com.prachir.BlockerAccessibilityService$* { *; }
-keep public class com.prachir.BlockerDeviceAdminReceiver { *; }
-keep public class com.prachir.BootReceiver { *; }
-keep public class com.prachir.TimeTamperReceiver { *; }
-keep public class com.prachir.AdbRelockReceiver { *; }
-keep public class com.prachir.BlockerForegroundService { *; }
-keep public class com.prachir.BlockerNotificationListenerService { *; }
-keep public class com.prachir.BlockerVpnService { *; }
-keep class com.prachir.BlockerVpnService$* { *; }
-keep public class com.prachir.ProtectionWatchdogService { *; }
-keep class com.prachir.ProtectionWatchdogWorker { *; }
-keep class com.prachir.engine.tamper.** { *; }

# Keep ProtectionStateCache, ScopedTamperGuard, TypingChallengeEngine, and Tamper/Penalty engines
-keep class com.prachir.ProtectionStateCache { *; }
-keep class com.prachir.RuleSnapshotHolder { *; }
-keep class com.prachir.ScopedTamperGuard { *; }
-keep class com.prachir.ScopedTamperGuard$* { *; }
-keep class com.prachir.TypingChallengeEngine { *; }
-keep class com.prachir.TypingChallengeEngine$* { *; }
-keep class com.prachir.AccessibilityToggleMuteOverlay { *; }
-keep class com.prachir.AccessibilityMuteOverlayPolicy { *; }
-keep class com.prachir.AccessibilityKickCurtain { *; }
-keep class com.prachir.AccessibilityPenaltyController { *; }
-keep class com.prachir.AccessibilityPenaltyController$* { *; }
-keep class com.prachir.PermissionAutoReturnMonitor { *; }
-keep class com.prachir.PermissionAutoReturnMonitor$* { *; }
-keep enum com.prachir.PermissionType { *; }
-keep class com.prachir.PendingPermissionReturn { *; }
-keep class com.prachir.GrantedPermissionFeedback { *; }
-keep class com.prachir.ProtectionRoutes { *; }
-keep class com.prachir.ProtectionActivationController { *; }
-keep interface com.prachir.ProtectionActivationBackend { *; }
-keep class com.prachir.ProtectionActivationFlow { *; }
-keep class com.prachir.TamperShieldManager { *; }
-keep class com.prachir.TamperGuardPolicy { *; }
-keep class com.prachir.TamperCurtainOverlay { *; }
-keep class com.prachir.TamperKickDispatcher { *; }
-keep class com.prachir.TamperKickDispatcher$* { *; }
-keep class com.prachir.StandardModePanicLock { *; }
-keep class com.prachir.DeviceOwnerController { *; }
-keep class com.prachir.MonotonicClockGuard { *; }
-keep class com.prachir.MonotonicClockGuard$* { *; }
-keep class com.prachir.OemPackageResolver { *; }
-keep class com.prachir.BuildPolicyConfig { *; }
-keep class com.prachir.FocusScheduleLockController { *; }
-keep class com.prachir.FocusScheduleLockController$* { *; }
-keep class com.prachir.FocusStopController { *; }
-keep class com.prachir.FocusStopController$* { *; }
-keep class com.prachir.StudyModeEmergencyState { *; }
-keep enum com.prachir.StudyModeEmergencyState$StudyForegroundDecision { *; }
-keep class com.prachir.DebuggingUnlockGate { *; }
-keep enum com.prachir.DebuggingUnlockMode { *; }
-keep class com.prachir.DebuggingEnforcementController { *; }
-keep enum com.prachir.StandardEnforcementAction { *; }
-keep class com.prachir.DebuggingGateDecision { *; }
-keep class com.prachir.SafeSearchGuard { *; }
-keep class com.prachir.SafeSearchGuard$* { *; }
-keep class com.prachir.BrowserRegistry { *; }
-keep class com.prachir.FocusEnforcer { *; }
-keep class com.prachir.FocusNotificationManager { *; }
-keep class com.prachir.SystemExemptions { *; }
-keep class com.prachir.BackupRestoreFlowGuard { *; }
-keep class com.prachir.MessagingAppExclusions { *; }
-keep class com.prachir.SystemSettingsTamperObserver { *; }
-keep class com.prachir.ShortFormDetector { *; }
-keep class com.prachir.FacebookReelsDetector { *; }
-keep class com.prachir.IncognitoDetector { *; }
-keep class com.prachir.HomeLauncherDetector { *; }
-keep class com.prachir.OverlayHudManager { *; }
-keep class com.prachir.OverlayBackdropBlur { *; }
-keep class com.prachir.BackgroundSurvivalHelper { *; }
-keep enum com.prachir.AllowedGrantType { *; }
-keep class com.prachir.StrictSearchRewrite { *; }
-keep class com.prachir.ProtectionActivationController$* { *; }
-keep class com.prachir.BlockReason { *; }
-keep enum com.prachir.BlockCategory { *; }
-keep class com.prachir.FocusSchedule { *; }
-keep class com.prachir.FocusSchedule$* { *; }
-keep class com.prachir.PrayerSlot { *; }
-keep class com.prachir.PrayerSlot$* { *; }
-keep class com.prachir.BlockerStore { *; }
-keep class com.prachir.BlockerStore$* { *; }

# Keep encrypted blocklist loaders, data models & native JNI bridges
-keep class com.prachir.data.** { *; }
-keep class com.prachir.NativeBlockerBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
