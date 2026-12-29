package data.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BaseCustomUIPanelPlugin;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;
import com.fs.starfarer.api.util.Misc;
import org.apache.log4j.Logger;
import org.lwjgl.opengl.GL11;

import java.awt.*;

/** A short message near the bottom of the screen that goes away by itself. Works on top of the refit screen. */
public class SCVE_Message extends BaseCustomUIPanelPlugin {

    private static final Logger log = Global.getLogger(SCVE_Message.class);
    private static final float WIDTH = 600f, PAD = 10f, Y = 100f, DURATION = 5f, FADE = 0.5f;

    private static SCVE_Message current = null;

    private final UIPanelAPI parent;
    private CustomPanelAPI panel;
    private PositionAPI position;
    private float timeLeft = DURATION;

    private SCVE_Message(UIPanelAPI parent) {
        this.parent = parent;
    }

    public static void show(String text, Color color) {
        try {
            UIPanelAPI screen = Global.getSettings().getScreenPanel();
            if (screen == null) {
                return;
            }
            if (current != null) {
                current.remove();
            }
            SCVE_Message message = new SCVE_Message(screen);
            message.create(text, color);
            current = message;
        } catch (Throwable t) { // only a message
            log.warn("Could not show: " + text, t);
        }
    }

    private void create(String text, Color color) {
        CustomPanelAPI measure = Global.getSettings().createCustom(WIDTH, 100f, null);
        TooltipMakerAPI measureText = measure.createUIElement(WIDTH - 2f * PAD, 100f, false);
        measureText.addPara(text, color, 0f);
        float height = measureText.getHeightSoFar();

        panel = Global.getSettings().createCustom(WIDTH, height + 2f * PAD, this);
        TooltipMakerAPI element = panel.createUIElement(WIDTH - 2f * PAD, height, false);
        element.addPara(text, color, 0f).setAlignment(Alignment.MID);
        panel.addUIElement(element).inTL(PAD - 5f, PAD);
        parent.addComponent(panel).inBMid(Y);
        parent.bringComponentToTop(panel);
    }

    private void remove() {
        parent.removeComponent(panel);
        if (current == this) {
            current = null;
        }
    }

    @Override
    public void advance(float amount) {
        timeLeft -= amount;
        if (timeLeft <= 0f) {
            remove();
        } else if (timeLeft < FADE) {
            panel.setOpacity(timeLeft / FADE);
        }
    }

    @Override
    public void positionChanged(PositionAPI position) {
        this.position = position;
    }

    @Override
    public void renderBelow(float alphaMult) {
        if (position == null) {
            return;
        }
        float x = position.getX(), y = position.getY(), w = position.getWidth(), h = position.getHeight();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        drawRect(x - 1f, y - 1f, w + 2f, h + 2f, Misc.getDarkPlayerColor(), alphaMult);
        drawRect(x, y, w, h, Color.BLACK, alphaMult);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }

    static void drawRect(float x, float y, float w, float h, Color color, float alpha) {
        GL11.glColor4f(color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, alpha);
        GL11.glRectf(x, y, x + w, y + h);
    }
}
