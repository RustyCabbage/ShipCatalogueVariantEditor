package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.ShipAPI;

/**
 * Does nothing and is never listed. Variants saved before 1.8.5 can still contain it, and the game can't load a variant
 * with a hullmod that doesn't exist, so it only takes itself off those ships.
 */
public class SCVE_OfficerDetails extends BaseHullMod {

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        ship.getVariant().removeMod(spec.getId());
        ship.getVariant().removePermaMod(spec.getId());
    }

    @Override
    public boolean showInRefitScreenModPickerFor(ShipAPI ship) {
        return false; // the hullmod filters unhide it
    }
}
