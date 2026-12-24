package com.glyphix.app.logic.studio;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;

/** Visual-only project and self-reported creator credit; no account or audio data. */
public final class StudioProject {
    public static final int MAX_TEXT_BYTES = 192;
    private final String title;
    private final String creator;
    private final LightTimeline timeline;

    public StudioProject(String title, String creator, LightTimeline timeline) {
        this.title = metadata(title, true);
        this.creator = metadata(creator, false);
        if (timeline == null) throw new IllegalArgumentException("Missing timeline");
        this.timeline = timeline;
    }

    private static String metadata(String input, boolean required) {
        if (input == null || input.length() > MAX_TEXT_BYTES)
            throw new IllegalArgumentException("Invalid title or creator credit");
        String text = Normalizer.normalize(input.trim(), Normalizer.Form.NFC);
        if ((required && text.isEmpty()) ||
            text.getBytes(StandardCharsets.UTF_8).length > MAX_TEXT_BYTES)
            throw new IllegalArgumentException("Title/creator credit is empty or too long");
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            if (Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT ||
                (cp >= 0xD800 && cp <= 0xDFFF))
                throw new IllegalArgumentException("Invalid character in title or creator credit");
            i += Character.charCount(cp);
        }
        return text;
    }

    public String title() { return title; }
    public String creator() { return creator; }
    public LightTimeline timeline() { return timeline; }

    public StudioProject withMetadata(String title, String creator) {
        return new StudioProject(title, creator, timeline);
    }

    public StudioProject withTimeline(LightTimeline timeline) {
        return new StudioProject(title, creator, timeline);
    }
}
