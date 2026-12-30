package data.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import static data.scripts.SCVE_ModPlugin.modToHull;
import static data.scripts.SCVE_Utils.getString;

/** Where the mission's ships are from: the game, one of the mods, the player's filter, all modular ships or saved ships. */
public class SCVE_ShipSource {

    public enum Kind {VANILLA, MOD, CUSTOM, MODULAR, SAVED}

    private static final int MAX_MODS_WITH_NAMES = 12; // more get their ids in the briefing, which are shorter

    private static SCVE_ShipSource selected = new SCVE_ShipSource(Kind.VANILLA, null);

    public final Kind kind;
    public final String modId; // null if it's not a mod

    private SCVE_ShipSource(Kind kind, String modId) {
        this.kind = kind;
        this.modId = modId;
    }

    public static List<SCVE_ShipSource> getAll() {
        List<SCVE_ShipSource> sources = new ArrayList<>();
        for (String modId : modToHull.keySet()) {
            sources.add(new SCVE_ShipSource(Kind.MOD, modId));
        }
        sources.sort(Comparator.comparing(SCVE_ShipSource::getName, String.CASE_INSENSITIVE_ORDER));
        sources.add(0, new SCVE_ShipSource(Kind.VANILLA, null));
        if (SCVE_ButtonPlugin.isAvailable()) { // without MagicLib there's no window to make filters in
            sources.add(new SCVE_ShipSource(Kind.CUSTOM, null));
        }
        sources.add(new SCVE_ShipSource(Kind.MODULAR, null));
        sources.add(new SCVE_ShipSource(Kind.SAVED, null));
        return sources;
    }

    static SCVE_ShipSource of(Kind kind) {
        return new SCVE_ShipSource(kind, null);
    }

    public String getName() {
        return kind == Kind.MOD ? Global.getSettings().getModManager().getModSpec(modId).getName() : getString("source" + kind.name());
    }

    static SCVE_ShipSource getSelected() {
        return selected;
    }

    static void select(SCVE_ShipSource source) {
        selected = source;
    }

    /** The selected one, after switching to another one if an arrow key is held. */
    public static SCVE_ShipSource updateSelected() {
        List<SCVE_ShipSource> sources = getAll();
        int index = Math.max(0, sources.indexOf(selected));
        if (SCVE_FilterUtils.isKeyDown(Keyboard.KEY_RIGHT)) {
            index++;
        } else if (SCVE_FilterUtils.isKeyDown(Keyboard.KEY_LEFT)) {
            index--;
        }
        selected = sources.get(Math.floorMod(index, sources.size()));
        return selected;
    }

    public static void addBriefing(MissionDefinitionAPI api) {
        List<SCVE_ShipSource> sources = getAll();
        if (!SCVE_ButtonPlugin.isAvailable()) { // the arrow keys are the only way to pick one, so show all of them
            List<String> texts = new ArrayList<>();
            for (SCVE_ShipSource source : sources) {
                String text = source.kind == Kind.MOD && modToHull.size() > MAX_MODS_WITH_NAMES ? source.modId : source.getName();
                texts.add(source.equals(selected) ? "**" + text + "**" : text);
            }
            // a long list gets more lines, which go up over the items above it
            api.addBriefingItem("");
            api.addBriefingItem("");
            api.addBriefingItem(getString("sourceBriefingAll") + String.join(", ", texts));
            return;
        }
        api.addBriefingItem(String.format(getString("sourceBriefing"), selected.getName(), sources.indexOf(selected) + 1, sources.size()));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof SCVE_ShipSource && kind == ((SCVE_ShipSource) other).kind && Objects.equals(modId, ((SCVE_ShipSource) other).modId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, modId);
    }
}
