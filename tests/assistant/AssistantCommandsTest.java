import com.glyphix.app.logic.assistant.AssistantCommands;
import com.glyphix.app.logic.assistant.AssistantCommands.Action;

public class AssistantCommandsTest {
    private static int checks;
    private static void expect(String text, Action expected) {
        if (AssistantCommands.parse(text) != expected) throw new AssertionError("Unexpected result for: " + text);
        checks++;
    }
    public static void main(String[] args) {
        expect("  BATTERY   LEVEL  ", Action.BATTERY);
        expect("time", Action.TIME); expect("today", Action.DATE); expect("help", Action.HELP);
        expect("open device hub", Action.DEVICE); expect("open visualizer", Action.VISUALIZER);
        expect("glyphix settings", Action.GLYPHIX_SETTINGS); expect("open settings", Action.SYSTEM_SETTINGS);
        expect("wi-fi settings", Action.WIFI_SETTINGS); expect("Bluetooth", Action.BLUETOOTH_SETTINGS);
        expect("display", Action.DISPLAY_SETTINGS); expect("sound", Action.SOUND_SETTINGS);
        expect("storage", Action.STORAGE_SETTINGS); expect("battery settings", Action.BATTERY_SETTINGS);
        for (String invalid : new String[]{null, "", "turn off wifi", "play music", "open https://example.com", "open settings; delete", "battery\nsettings", "intent:#Intent;end", "am start", "x".repeat(129)}) expect(invalid, Action.UNSUPPORTED);
        System.out.println(checks + " bounded local assistant command checks passed");
    }
}
