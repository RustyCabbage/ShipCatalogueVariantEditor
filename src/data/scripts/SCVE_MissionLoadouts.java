package data.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.mission.FleetSide;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import org.apache.log4j.Logger;
import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static data.scripts.SCVE_ModPlugin.MOD_PREFIX;
import static data.scripts.SCVE_Utils.HULL_SUFFIX;

/**
 * Remembers the loadouts that the player changes in the mission, by ship. The game does this by the ship's place in the
 * fleet, which is a different ship after every change of the filters. Each ship has a file in saves/common/SCVE/loadouts.
 */
public class SCVE_MissionLoadouts {

    private static final Logger log = Global.getLogger(SCVE_MissionLoadouts.class);
    private static final String FOLDER = MOD_PREFIX + "/loadouts/";
    private static final String UNCHANGED_ID_PREFIX = MOD_PREFIX + "_unchanged_";
    private static final float MISSION_CR = 0.7f; // what ships have in other missions

    private static final List<ShownShip> shownShips = new ArrayList<>();

    private static class ShownShip {
        final FleetMemberAPI member;
        ShipVariantAPI lastVariant; // the refit screen gives the ship a new one with every change

        ShownShip(FleetMemberAPI member) {
            this.member = member;
            this.lastVariant = member.getVariant();
        }
    }

    /** Call before the mission's ships are added. */
    public static void startMission() {
        if (isReset()) {
            for (ShownShip ship : shownShips) {
                forget(ship.member.getHullId());
            }
        } else {
            saveChanges();
        }
        shownShips.clear();
    }

    /** Adds an empty ship, or with the loadout that the player gave it before. */
    public static void addShip(MissionDefinitionAPI api, String hullId, boolean flagship) {
        ShipVariantAPI variant = null;
        try {
            if (Global.getSettings().fileExistsInCommon(FOLDER + hullId)) {
                variant = SCVE_SavedVariants.fromText(Global.getSettings().readTextFileFromCommon(FOLDER + hullId));
            }
        } catch (IOException | JSONException | RuntimeException e) { // for example if the mod of a weapon is off
            log.warn("Could not load the changed loadout of " + hullId, e);
        }
        FleetMemberAPI member = addShip(api, hullId, variant, MOD_PREFIX + " " + hullId, flagship);
        shownShips.add(new ShownShip(member));
    }

    /** Adds a ship with this variant, or empty if it's null. Changes to it aren't remembered. */
    public static FleetMemberAPI addShip(MissionDefinitionAPI api, String hullId, ShipVariantAPI variant, String name, boolean flagship) {
        // don't use api.addFleetMember() because then the ships start at 0 CR
        String emptyVariantId = variant == null ? hullId + HULL_SUFFIX : SCVE_Utils.getEmptyVariantId(variant.getHullSpec());
        FleetMemberAPI ship = api.addToFleet(FleetSide.PLAYER, emptyVariantId, FleetMemberType.SHIP, name, flagship);
        if (variant == null) {
            if (!flagship && ship.getVariant().getHullVariantId().equals(hullId + HULL_SUFFIX)) {
                return ship;
            }
            // the game used what the player changed when the ship was in this place before, and would do so again for the
            // flagship, unless it has a variant id that the game doesn't know
            variant = createUnchanged(hullId);
        }
        ship.setVariant(variant, false, true);
        // the crew was picked for the other variant. Some hullmods need more, and too few would lower the CR
        ship.getCrewComposition().setCrew(ship.getMinCrew());
        ship.updateStats();
        ship.getRepairTracker().setCR(MISSION_CR);
        return ship;
    }

    private static ShipVariantAPI createUnchanged(String hullId) {
        ShipVariantAPI variant = Global.getSettings().getVariant(hullId + HULL_SUFFIX).clone();
        variant.setHullVariantId(UNCHANGED_ID_PREFIX + hullId);
        return variant;
    }

    /** Saves the ships that were changed since the last call. */
    static void saveChanges() {
        for (ShownShip ship : shownShips) {
            ShipVariantAPI variant = ship.member.getVariant();
            if (variant == ship.lastVariant || variant == null) {
                continue;
            }
            ship.lastVariant = variant;
            String hullId = ship.member.getHullId();
            try {
                if (SCVE_SavedVariants.isSameLoadout(variant, createUnchanged(hullId))) {
                    forget(hullId);
                } else {
                    Global.getSettings().writeTextFileToCommon(FOLDER + hullId, SCVE_SavedVariants.toText(variant));
                }
            } catch (IOException | JSONException | RuntimeException e) {
                log.error("Could not remember the loadout of " + hullId, e);
            }
        }
    }

    private static void forget(String hullId) {
        if (Global.getSettings().fileExistsInCommon(FOLDER + hullId)) {
            Global.getSettings().deleteTextFileFromCommon(FOLDER + hullId);
        }
    }

    // the "Reset" button on the mission screen loads the mission again after its "Are you sure?" dialog. Nothing else does
    // that from a dialog
    private static boolean isReset() {
        StackTraceElement[] trace = Thread.currentThread().getStackTrace();
        for (int i = 0; i < trace.length - 1; i++) {
            if (trace[i].getMethodName().equals("setMission")) {
                return trace[i + 1].getMethodName().equals("dialogDismissed");
            }
        }
        return false;
    }
}
