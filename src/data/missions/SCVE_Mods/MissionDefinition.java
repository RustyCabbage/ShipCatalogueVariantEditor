package data.missions.SCVE_Mods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.mission.FleetSide;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import com.fs.starfarer.api.mission.MissionDefinitionPlugin;
import data.scripts.SCVE_ModList;
import org.apache.log4j.Logger;

import java.util.*;

import static data.scripts.SCVE_ComparatorUtils.memberComparator;
import static data.scripts.SCVE_FilterUtils.blacklistedShips;
import static data.scripts.SCVE_ModPlugin.MOD_PREFIX;
import static data.scripts.SCVE_ModPlugin.modToHull;
import static data.scripts.SCVE_Utils.*;

public class MissionDefinition implements MissionDefinitionPlugin {

    private final Logger log = Global.getLogger(MissionDefinition.class);

    @Override
    public void defineMission(MissionDefinitionAPI api) {
        // initialize
        if (modToHull.size() == 0) {
            initializeMission(api, getString("modNoMods"), null);
            api.addToFleet(FleetSide.PLAYER, Global.getSettings().getString("errorShipVariant"), FleetMemberType.SHIP,
                    getString("modNoMods"), false);
            return;
        } else {
            String currentModId = SCVE_ModList.updateSelected();
            String currentModName = SCVE_ModList.getName(currentModId);
            SCVE_ModList.addBriefing(api);
            initializeMission(api, String.format(getString("modTagline"), currentModName), currentModId);

            List<String> shipList = new ArrayList<>(modToHull.getList(currentModId)); // make new ship list so removing doesn't affect the original list
            shipList.removeAll(blacklistedShips);

            // don't use api.addFleetMember() because then the ships start at 0 CR
            if (shipList.isEmpty()) {
                api.addToFleet(FleetSide.PLAYER, Global.getSettings().getString("errorShipVariant"), FleetMemberType.SHIP,
                        getString("modNoShips"), true);
            } else {
                boolean flagship = true;
                for (FleetMemberAPI member : getModFleetMembers(shipList)) {
                    String variantId = member.getVariant().getHullVariantId();
                    FleetMemberAPI ship = api.addToFleet(FleetSide.PLAYER, variantId, FleetMemberType.SHIP, MOD_PREFIX + " " + member.getHullId(), flagship);
                    if (flagship) {
                        flagship = false;
                    }
                }
            }
        }
    }

    public static Set<FleetMemberAPI> getModFleetMembers(List<String> modShipIds) {
        Set<FleetMemberAPI> fleetMemberSet = new TreeSet<>(memberComparator);
        for (String hullId : modShipIds) {
            String hullVariantId = hullId + HULL_SUFFIX;
            FleetMemberAPI member = Global.getFactory().createFleetMember(FleetMemberType.SHIP, hullVariantId);
            fleetMemberSet.add(member);
        }
        return fleetMemberSet;
    }
}