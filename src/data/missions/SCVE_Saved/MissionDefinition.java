package data.missions.SCVE_Saved;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.mission.FleetSide;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import com.fs.starfarer.api.mission.MissionDefinitionPlugin;
import data.scripts.SCVE_SavedVariants;
import org.apache.log4j.Logger;
import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static data.scripts.SCVE_ComparatorUtils.memberComparator;
import static data.scripts.SCVE_Utils.HULL_SUFFIX;
import static data.scripts.SCVE_Utils.getString;
import static data.scripts.SCVE_Utils.initializeMission;

/** Every ship that was saved with {Save Variant} or the save button. */
public class MissionDefinition implements MissionDefinitionPlugin {

    private static final Logger log = Global.getLogger(MissionDefinition.class);
    private static final int MAX_NAMES_IN_BRIEFING = 1; // a second line would cover the one above it
    private static final float MISSION_CR = 0.7f; // what ships have in other missions

    @Override
    public void defineMission(MissionDefinitionAPI api) {
        initializeMission(api, getString("savedTagline"), null);

        List<FleetMemberAPI> savedShips = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (String name : SCVE_SavedVariants.getSavedNames()) {
            try {
                ShipVariantAPI variant = SCVE_SavedVariants.load(name);
                FleetMemberAPI member = Global.getFactory().createFleetMember(FleetMemberType.SHIP, variant.getHullSpec().getHullId() + HULL_SUFFIX);
                member.setVariant(variant, false, true);
                member.setShipName(name);
                savedShips.add(member);
            } catch (IOException | JSONException | RuntimeException e) {
                log.warn("Could not load saved variant " + name, e);
                failed.add(name);
            }
        }
        Collections.sort(savedShips, memberComparator);

        if (!failed.isEmpty()) {
            String names = String.join(", ", failed.subList(0, Math.min(MAX_NAMES_IN_BRIEFING, failed.size())));
            if (failed.size() > MAX_NAMES_IN_BRIEFING) {
                names += String.format(getString("savedMore"), failed.size() - MAX_NAMES_IN_BRIEFING);
            }
            api.addBriefingItem(getString("savedFailed") + names);
        }
        if (savedShips.isEmpty()) {
            api.addToFleet(FleetSide.PLAYER, Global.getSettings().getString("errorShipVariant"), FleetMemberType.SHIP,
                    getString("savedNoShips"), true);
            return;
        }
        boolean flagship = true;
        for (FleetMemberAPI saved : savedShips) {
            // don't use api.addFleetMember() because then the ships start at 0 CR
            FleetMemberAPI ship = api.addToFleet(FleetSide.PLAYER, saved.getHullId() + HULL_SUFFIX, FleetMemberType.SHIP,
                    saved.getShipName(), flagship);
            // the game remembers edits by the ship's place in the fleet, which changes when more ships are saved.
            // So this always starts from the saved file
            ship.setVariant(saved.getVariant(), false, true);
            // the crew was picked for the empty hull. Some hullmods need more, and too few would lower the CR
            ship.getCrewComposition().setCrew(ship.getMinCrew());
            ship.updateStats();
            ship.getRepairTracker().setCR(MISSION_CR);
            flagship = false;
        }
    }
}
