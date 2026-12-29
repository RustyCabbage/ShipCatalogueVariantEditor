package data.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static data.scripts.SCVE_ModPlugin.modToHull;
import static data.scripts.SCVE_Utils.getString;

/** The mods that add ships, and which one the missions that show one mod at a time are on. */
public class SCVE_ModList {

    private static final int MAX_MODS_WITH_NAMES = 15; // more get their ids in the briefing, which are shorter

    private static int selected = 0;

    /** Sorted by name. */
    public static List<String> getModIds() {
        List<String> modIds = new ArrayList<>(modToHull.keySet());
        modIds.sort(Comparator.comparing(SCVE_ModList::getName, String.CASE_INSENSITIVE_ORDER));
        return modIds;
    }

    public static String getName(String modId) {
        return Global.getSettings().getModManager().getModSpec(modId).getName();
    }

    static void select(String modId) {
        selected = Math.max(0, getModIds().indexOf(modId));
    }

    /** The selected mod, after switching to another one if an arrow key is held. Only call if there are any mods. */
    public static String updateSelected() {
        List<String> modIds = getModIds();
        if (SCVE_FilterUtils.isKeyDown(Keyboard.KEY_RIGHT)) {
            selected++;
        } else if (SCVE_FilterUtils.isKeyDown(Keyboard.KEY_LEFT)) {
            selected--;
        }
        selected = Math.floorMod(selected, modIds.size());
        return modIds.get(selected);
    }

    public static void addBriefing(MissionDefinitionAPI api) {
        List<String> modIds = getModIds(), texts = new ArrayList<>();
        for (String modId : modIds) {
            String text = modIds.size() <= MAX_MODS_WITH_NAMES ? getName(modId) : modId;
            texts.add(modId.equals(modIds.get(selected)) ? getString("modBriefingHL") + text + getString("modBriefingHL") : text);
        }
        api.addBriefingItem("");
        api.addBriefingItem("");
        api.addBriefingItem(getString("modBriefing") + texts);
    }
}
