import app.androidflow.engine.LlamaModel;

public class HostTest {
    static final String SYSTEM = "You are a text normalizer for speech-to-text transcripts. The input begins with a control line specifying the styling, structure, and context settings; clean the transcript to match those settings and output only the cleaned text.";
    static final String TRANSCRIPT = "hey sarah um just wanted to follow up on the budget meeting can we move it to thursday at 3 instead also please bring the q3 numbers thanks nachiketh";

    static String strip(String s, String[] stops) {
        s = s.replaceAll("(?s)<think>.*?</think>", "");
        for (String st : stops) { int i = s.indexOf(st); if (i >= 0) s = s.substring(0, i); }
        return s.trim();
    }

    static void run(String label, java.util.function.Supplier<String> f) {
        long t = System.nanoTime();
        String out = f.get();
        System.out.printf("--- %s (%.2fs)%n%s%n", label, (System.nanoTime() - t) / 1e9, out);
    }

    public static void main(String[] a) {
        System.load(a[0]);
        String dir = a[1];
        int threads = 3;
        String[] s1stop = {"<|im_end|>", "<|im_start|>"};

        long t0 = System.nanoTime();
        long h = LlamaModel.nativeLoad(dir + "/s1.gguf", 2048, threads);
        System.out.printf("s1 load %.2fs%n", (System.nanoTime() - t0) / 1e9);
        String prompt = "<|im_start|>system\n" + SYSTEM + "<|im_end|>\n<|im_start|>user\n[Styling: semi-formal] [Structure: prose] [Context: email]\n" + TRANSCRIPT + "<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n";
        for (int i = 0; i < 2; i++)
            run("s1 complete #" + (i + 1), () -> strip(LlamaModel.nativeComplete(h, prompt, 128, s1stop), s1stop));
        run("s1 chat (own template)", () -> strip(LlamaModel.nativeChat(h, new String[]{"system", "user"},
            new String[]{SYSTEM, "[Styling: semi-formal] [Structure: prose] [Context: email]\n" + TRANSCRIPT}, 128, new String[0]), new String[0]));
        try { LlamaModel.nativeComplete(h, prompt, 5000, new String[0]); System.out.println("ERROR: no exception"); }
        catch (RuntimeException e) { System.out.println("too-long check OK: " + e.getMessage()); }
        run("s1 emoji roundtrip", () -> LlamaModel.nativeComplete(h, "<|im_start|>user\nRepeat exactly: café 😀 你好<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n", 24, s1stop));
        LlamaModel.nativeFree(h);

        String[] roles = {"system", "user"};
        String[] msgs = {"Clean up this dictated text: fix punctuation and capitalization, remove filler words, keep the meaning. Output only the text.", TRANSCRIPT};
        for (String m : new String[]{"qwen06.gguf", "gemma270.gguf"}) {
            long t1 = System.nanoTime();
            long hm = LlamaModel.nativeLoad(dir + "/" + m, 2048, threads);
            System.out.printf("%s load %.2fs%n", m, (System.nanoTime() - t1) / 1e9);
            run(m + " chat", () -> strip(LlamaModel.nativeChat(hm, roles, msgs, 128, new String[0]), new String[0]));
            LlamaModel.nativeFree(hm);
        }
    }
}
