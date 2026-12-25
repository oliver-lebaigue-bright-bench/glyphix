package com.glyphix.app.logic.localai;

/** A single allowlisted, byte-verified model. No downloading or execution of model-generated actions. */
public final class LocalAiPolicy {
    private LocalAiPolicy() {}
    public static final long MODEL_BYTES = 647377840L;
    public static final String MODEL_SHA256 = "0f01cc004b8eb62b92ba6be85ed05a248ba0d2f78af94c4949b313eccfb4c157";
    public static final String MODEL_NAME = "Qwen2_0.5B_Instruct.litertlm";
    public static final int MAX_INPUT = 320;
    public static final int MAX_OUTPUT = 2500;
    public static final long FREE_RESERVE = 256L * 1024 * 1024;
    public static boolean validModel(long size, String hash) { return size == MODEL_BYTES && MODEL_SHA256.equals(hash); }
    public static boolean enoughSpace(long bytes) { return bytes >= MODEL_BYTES + FREE_RESERVE; }
    public static boolean enoughRam(long bytes) { return bytes >= 1536L * 1024 * 1024; }
    public static boolean validInput(String input) { return input != null && !input.trim().isEmpty() && input.length() <= MAX_INPUT; }
}
