package app.androidflow.engine;

/** Host-test stand-in with the same package, class name and native signatures as LlamaModel.kt. */
public final class LlamaModel {
    private LlamaModel() {}
    public static native long nativeLoad(String path, int contextSize, int threads);
    public static native String nativeComplete(long handle, String prompt, int maxTokens, String[] stop);
    public static native String nativeChat(long handle, String[] roles, String[] contents, int maxTokens, String[] stop);
    public static native void nativeFree(long handle);
}
