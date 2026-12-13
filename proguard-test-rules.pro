# The test APK is shrunk too (the app's debug build is): an annotation of Guava's, compile-time only, names a JDK class.
-dontwarn javax.lang.model.element.Modifier
# AndroidX Test's Error Prone annotations, compile-time only (Ganimede gets them through its profileinstaller dependency).
-dontwarn com.google.errorprone.annotations.**
