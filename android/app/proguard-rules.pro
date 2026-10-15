# room/ktor 规则走默认优化

# D6 perf(R8 release 形态)实测缺失的可选注解类，按 app/build/outputs/mapping/perf/missing_rules.txt
# 逐条最小化 -dontwarn；仅抑制编译期注解的缺失告警，不放宽 App/依赖的 keep 规则。
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi
-dontwarn javax.annotation.Nullable
-dontwarn javax.annotation.concurrent.GuardedBy
