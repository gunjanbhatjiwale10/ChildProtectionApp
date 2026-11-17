# FamilyGuard Child Release ProGuard Rules (Android 14+ / R8)
-repackageclasses 'com.familyguard.child.internal'
-allowaccessmodification
-optimizationpasses 5
-dontwarn javax.annotation.**
-keepattributes *Annotation*,Signature,InnerClasses

-keep class com.familyguard.core.** { *; }
-keep class com.familyguard.child.filtering.** { *; }
-keep class com.familyguard.child.policy.** { *; }
-keep class com.familyguard.child.receiver.** { *; }
