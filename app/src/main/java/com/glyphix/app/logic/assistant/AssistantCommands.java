package com.glyphix.app.logic.assistant;

import java.util.Locale;

/** A bounded command vocabulary, not a language model. Only typed input is accepted. */
public final class AssistantCommands {
    private AssistantCommands() {}

    public enum Action {
        HELP, BATTERY, TIME, DATE, DEVICE, VISUALIZER, GLYPHIX_SETTINGS,
        SYSTEM_SETTINGS, WIFI_SETTINGS, BLUETOOTH_SETTINGS, DISPLAY_SETTINGS, SOUND_SETTINGS,
        STORAGE_SETTINGS, BATTERY_SETTINGS, UNSUPPORTED
    }

    /** Exact aliases only. Never interpret text as an intent, URI, shell or settings value. */
    public static Action parse(String input) {
        if (input == null || input.length() > 128) return Action.UNSUPPORTED;
        String command = input.trim().toLowerCase(Locale.ROOT).replaceAll(" +", " ");
        switch (command) {
            case "help": case "what can you do": return Action.HELP;
            case "battery": case "battery level": case "how much battery":
            case "what is my battery level": return Action.BATTERY;
            case "time": case "what time is it": return Action.TIME;
            case "date": case "what is today's date": case "today": return Action.DATE;
            case "glyphix": case "device": case "open device hub": return Action.DEVICE;
            case "visualizer": case "open visualizer": return Action.VISUALIZER;
            case "glyphix settings": case "open glyphix settings": return Action.GLYPHIX_SETTINGS;
            case "settings": case "system settings": case "open settings": return Action.SYSTEM_SETTINGS;
            case "wifi": case "wi-fi": case "wifi settings": case "wi-fi settings": return Action.WIFI_SETTINGS;
            case "bluetooth": case "bluetooth settings": return Action.BLUETOOTH_SETTINGS;
            case "display": case "display settings": return Action.DISPLAY_SETTINGS;
            case "sound": case "sound settings": return Action.SOUND_SETTINGS;
            case "storage": case "storage settings": return Action.STORAGE_SETTINGS;
            case "battery settings": return Action.BATTERY_SETTINGS;
            default: return Action.UNSUPPORTED;
        }
    }
}
