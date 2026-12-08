# Keep protocol, kinematics, and ViewModel classes intact under R8 minification
-keep class com.mc02.balance.protocol.** { *; }
-keep class com.mc02.balance.kinematics.** { *; }
-keep class com.mc02.balance.viewmodel.BalanceViewModel { <init>(...); }

