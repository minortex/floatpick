# JNI 按类名/方法名查找（Java_io_github_minortex_floatpick_ocr_QnnOcrNative_*），
# 这些类和 native 方法名必须保留。
-keep class io.github.minortex.floatpick.ocr.QnnOcrNative { *; }

# 无障碍服务、Activity 等由系统按清单反射实例化。
-keep class * extends android.accessibilityservice.AccessibilityService { *; }
-keep class * extends android.app.Activity { *; }
-keep class * extends android.app.Service { *; }
-keep class * extends android.content.BroadcastReceiver { *; }
