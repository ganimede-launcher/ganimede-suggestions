# Framework only, no libraries: manifest components are kept automatically.
# No v/d/i logs in any build: only the provider's Log.w (the exception's class, never the text) stays.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
