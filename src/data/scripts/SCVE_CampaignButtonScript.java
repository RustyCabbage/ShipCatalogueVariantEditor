package data.scripts;

import com.fs.starfarer.api.EveryFrameScript;

/** Keeps the save buttons on the campaign refit screen, like SCVE_ButtonPlugin does in missions. Not saved with the game. */
class SCVE_CampaignButtonScript implements EveryFrameScript {

    @Override
    public boolean isDone() {
        return false;
    }

    @Override
    public boolean runWhilePaused() {
        return true; // the game is paused while the refit screen is open
    }

    @Override
    public void advance(float amount) {
        SCVE_ButtonPlugin.updateCampaign();
    }
}
