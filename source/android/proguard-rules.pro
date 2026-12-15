# Core Android / Kotlin / Compose R8 safety attributes
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep AccessibilityService, DeviceAdminReceiver, BootReceiver, and core tamper/security services
-keep public class com.blocker.MainActivity { *; }
-keep public class com.blocker.MainApplication { *; }
-keep public class com.blocker.BlockerAccessibilityService { *; }
-keep public class com.blocker.BlockerAccessibilityService$* { *; }
-keep public class com.blocker.BlockerDeviceAdminReceiver { *; }
-keep public class com.blocker.BootReceiver { *; }
-keep public class com.blocker.TimeTamperReceiver { *; }
-keep public class com.blocker.AdbRelockReceiver { *; }
-keep public class com.blocker.BlockerForegroundService { *; }
-keep public class com.blocker.BlockerNotificationListenerService { *; }
-keep public class com.blocker.BlockerVpnService { *; }
-keep class com.blocker.BlockerVpnService$* { *; }
-keep public class com.blocker.ProtectionWatchdogService { *; }
-keep class com.blocker.ProtectionWatchdogWorker { *; }
-keep class com.blocker.engine.tamper.** { *; }

# Keep ProtectionStateCache, ScopedTamperGuard, TypingChallengeEngine, and Tamper/Penalty engines
-keep class com.blocker.ProtectionStateCache { *; }
-keep class com.blocker.RuleSnapshotHolder { *; }
-keep class com.blocker.ScopedTamperGuard { *; }
-keep class com.blocker.ScopedTamperGuard$* { *; }
-keep class com.blocker.TypingChallengeEngine { *; }
-keep class com.blocker.TypingChallengeEngine$* { *; }
-keep class com.blocker.AccessibilityToggleMuteOverlay { *; }
-keep class com.blocker.AccessibilityMuteOverlayPolicy { *; }
-keep class com.blocker.AccessibilityKickCurtain { *; }
-keep class com.blocker.AccessibilityPenaltyController { *; }
-keep class com.blocker.AccessibilityPenaltyController$* { *; }
-keep class com.blocker.PermissionAutoReturnMonitor { *; }
-keep class com.blocker.PermissionAutoReturnMonitor$* { *; }
-keep enum com.blocker.PermissionType { *; }
-keep class com.blocker.PendingPermissionReturn { *; }
-keep class com.blocker.GrantedPermissionFeedback { *; }
-keep class com.blocker.ProtectionRoutes { *; }
-keep class com.blocker.ProtectionActivationController { *; }
-keep interface com.blocker.ProtectionActivationBackend { *; }
-keep class com.blocker.ProtectionActivationFlow { *; }
-keep class com.blocker.TamperShieldManager { *; }
-keep class com.blocker.TamperGuardPolicy { *; }
-keep class com.blocker.TamperCurtainOverlay { *; }
-keep class com.blocker.TamperKickDispatcher { *; }
-keep class com.blocker.TamperKickDispatcher$* { *; }
-keep class com.blocker.StandardModePanicLock { *; }
-keep class com.blocker.DeviceOwnerController { *; }
-keep class com.blocker.MonotonicClockGuard { *; }
-keep class com.blocker.MonotonicClockGuard$* { *; }
-keep class com.blocker.OemPackageResolver { *; }
-keep class com.blocker.BuildPolicyConfig { *; }
-keep class com.blocker.FocusScheduleLockController { *; }
-keep class com.blocker.FocusScheduleLockController$* { *; }
-keep class com.blocker.FocusStopController { *; }
-keep class com.blocker.FocusStopController$* { *; }
-keep class com.blocker.StudyModeEmergencyState { *; }
-keep enum com.blocker.StudyModeEmergencyState$StudyForegroundDecision { *; }
-keep class com.blocker.DebuggingUnlockGate { *; }
-keep enum com.blocker.DebuggingUnlockMode { *; }
-keep class com.blocker.DebuggingEnforcementController { *; }
-keep enum com.blocker.StandardEnforcementAction { *; }
-keep class com.blocker.DebuggingGateDecision { *; }
-keep class com.blocker.SafeSearchGuard { *; }
-keep class com.blocker.SafeSearchGuard$* { *; }
-keep class com.blocker.BrowserRegistry { *; }
-keep class com.blocker.FocusEnforcer { *; }
-keep class com.blocker.FocusNotificationManager { *; }
-keep class com.blocker.SystemExemptions { *; }
-keep class com.blocker.BackupRestoreFlowGuard { *; }
-keep class com.blocker.MessagingAppExclusions { *; }
-keep class com.blocker.SystemSettingsTamperObserver { *; }
-keep class com.blocker.ShortFormDetector { *; }
-keep class com.blocker.FacebookReelsDetector { *; }
-keep class com.blocker.IncognitoDetector { *; }
-keep class com.blocker.HomeLauncherDetector { *; }
-keep class com.blocker.OverlayHudManager { *; }
-keep class com.blocker.OverlayBackdropBlur { *; }
-keep class com.blocker.BackgroundSurvivalHelper { *; }
-keep enum com.blocker.AllowedGrantType { *; }
-keep class com.blocker.StrictSearchRewrite { *; }
-keep class com.blocker.ProtectionActivationController$* { *; }
-keep class com.blocker.BlockReason { *; }
-keep enum com.blocker.BlockCategory { *; }
-keep class com.blocker.FocusSchedule { *; }
-keep class com.blocker.FocusSchedule$* { *; }
-keep class com.blocker.PrayerSlot { *; }
-keep class com.blocker.PrayerSlot$* { *; }
-keep class com.blocker.BlockerStore { *; }
-keep class com.blocker.BlockerStore$* { *; }

# Keep encrypted blocklist loaders, data models & native JNI bridges
-keep class com.blocker.data.** { *; }
-keep class com.blocker.NativeBlockerBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
