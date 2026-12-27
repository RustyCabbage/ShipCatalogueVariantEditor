package data.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BaseCustomUIPanelPlugin;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI.SkillLevelAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.characters.SkillSpecAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.*;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.SCVE_AddOfficer;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import java.awt.*;
import java.util.*;
import java.util.List;

import static data.scripts.SCVE_Utils.getString;

/** The window to pick an officer's personality and skills in the mission refit screen. */
class SCVE_OfficerWindow extends BaseCustomUIPanelPlugin {

    interface Listener {
        /** @param officer the new officer, or null to remove the current one */
        void officerChanged(PersonAPI officer);
    }

    private static final String[] PERSONALITIES = {"timid", "cautious", "steady", "aggressive", "reckless"};
    private static final int MAX_SKILL_LEVEL = 2;
    private static final int VISIBLE_SKILL_ROWS = 7;
    private static final float
            WIDTH = 850f,
            PAD = 10f,
            INNER_WIDTH = WIDTH - 2f * PAD,
            ROW_HEIGHT = 34f,
            ROW_PAD = 4f,
            ICON_SIZE = 32f,
            SKILL_BUTTON_WIDTH = 60f,
            BUTTON_HEIGHT = 25f,
            LIST_HEIGHT = VISIBLE_SKILL_ROWS * (ROW_HEIGHT + ROW_PAD),
            HEIGHT = LIST_HEIGHT + 205f;

    private static SCVE_OfficerWindow open = null;
    // what was last applied, so it's quick to give several ships the same officer
    private static String lastPersonality = null;
    private static Map<String, Integer> lastSkills = null;

    private final FleetMemberAPI member;
    private final Listener listener;
    private final UIPanelAPI parent;
    private final List<SkillSpecAPI> skills = getOfficerSkills();
    private final Map<String, Integer> skillLevels = new HashMap<>();
    private String personality;

    private final Map<ButtonAPI, Choice> choices = new LinkedHashMap<>();
    private CustomPanelAPI panel;
    private PositionAPI position;
    private LabelAPI levelLabel;
    private boolean closing = false;

    /** One button of a set where only one can be picked. skillId is null for the personality buttons. */
    private static class Choice {
        final String skillId;
        final String personality;
        final int level;

        Choice(String skillId, String personality, int level) {
            this.skillId = skillId;
            this.personality = personality;
            this.level = level;
        }
    }

    private enum Action {APPLY, REMOVE, CLEAR, CANCEL}

    static boolean hasOfficer(FleetMemberAPI member) {
        PersonAPI captain = member.getCaptain();
        return captain != null && !captain.isDefault() && !captain.getNameString().isEmpty();
    }

    static void show(FleetMemberAPI member, Listener listener) {
        UIPanelAPI screen = Global.getSettings().getScreenPanel();
        if (screen == null) {
            return;
        }
        if (open != null && screen.getChildrenCopy2().contains(open.panel)) {
            return;
        }
        open = new SCVE_OfficerWindow(member, listener, screen);
        open.create();
    }

    private SCVE_OfficerWindow(FleetMemberAPI member, Listener listener, UIPanelAPI parent) {
        this.member = member;
        this.listener = listener;
        this.parent = parent;

        // start from the ship's officer, then the last one made, then custom_officer.json
        if (hasOfficer(member)) {
            readOfficer(member.getCaptain());
        } else if (lastPersonality != null) {
            personality = lastPersonality;
            skillLevels.putAll(lastSkills);
        } else {
            readOfficer(SCVE_AddOfficer.createCustomOfficer());
        }
    }

    private void readOfficer(PersonAPI officer) {
        personality = officer.getPersonalityAPI().getId();
        for (SkillLevelAPI skill : officer.getStats().getSkillsCopy()) {
            if (skill.getLevel() > 0f && skills.contains(skill.getSkill())) {
                skillLevels.put(skill.getSkill().getId(), Math.min(MAX_SKILL_LEVEL, Math.round(skill.getLevel())));
            }
        }
    }

    private static List<SkillSpecAPI> getOfficerSkills() {
        List<SkillSpecAPI> officerSkills = new ArrayList<>();
        for (String skillId : Global.getSettings().getSkillIds()) {
            SkillSpecAPI skill = Global.getSettings().getSkillSpec(skillId);
            if (skill.isCombatOfficerSkill()
                    && !skill.isAptitudeEffect()
                    && !skill.hasTag("deprecated")
                    && !skill.hasTag("npc_only")) {
                officerSkills.add(skill);
            }
        }
        Collections.sort(officerSkills, new Comparator<SkillSpecAPI>() {
            @Override
            public int compare(SkillSpecAPI a, SkillSpecAPI b) {
                return Float.compare(a.getOrder(), b.getOrder());
            }
        });
        return officerSkills;
    }

    private void create() {
        panel = Global.getSettings().createCustom(WIDTH, HEIGHT, this);

        TooltipMakerAPI top = panel.createUIElement(INNER_WIDTH, 100f, false);
        top.setTitleOrbitronLarge();
        top.addTitle(String.format(getString("officerWindowTitle"), member.getShipName()));
        top.addSectionHeading(getString("officerWindowPersonality"), Alignment.MID, PAD);
        panel.addUIElement(top).inTL(PAD, PAD);

        float personalityWidth = (INNER_WIDTH - (PERSONALITIES.length - 1) * 5f) / PERSONALITIES.length;
        for (int i = 0; i < PERSONALITIES.length; i++) {
            String id = PERSONALITIES[i];
            addChoice(panel, Misc.ucFirst(id), new Choice(null, id, 0), personalityWidth,
                      PAD + i * (personalityWidth + 5f), 70f);
        }

        TooltipMakerAPI skillHeading = panel.createUIElement(INNER_WIDTH, 25f, false);
        skillHeading.addSectionHeading(getString("officerWindowSkills"), Alignment.MID, 0f);
        panel.addUIElement(skillHeading).inTL(PAD, 107f);

        // fills the left column first, then the right one
        int rows = (skills.size() + 1) / 2;
        float columnWidth = (INNER_WIDTH - 20f) / 2f;
        TooltipMakerAPI list = panel.createUIElement(INNER_WIDTH, LIST_HEIGHT, rows > VISIBLE_SKILL_ROWS);
        for (int i = 0; i < rows; i++) {
            CustomPanelAPI row = panel.createCustomPanel(INNER_WIDTH - 10f, ROW_HEIGHT, new RowPlugin());
            addSkill(row, skills.get(i), 0f, columnWidth);
            if (i + rows < skills.size()) {
                addSkill(row, skills.get(i + rows), columnWidth + 10f, columnWidth);
            }
            list.addCustom(row, i == 0 ? 0f : ROW_PAD);
        }
        panel.addUIElement(list).inTL(PAD, 132f);

        TooltipMakerAPI level = panel.createUIElement(200f, BUTTON_HEIGHT, false);
        levelLabel = level.addPara("", 5f);
        panel.addUIElement(level).inBL(PAD, PAD);

        float buttonWidth = 130f;
        addAction(getString("officerWindowCancel"), Action.CANCEL, buttonWidth, PAD, true);
        addAction(getString("officerWindowApply"), Action.APPLY, buttonWidth, PAD + buttonWidth + PAD, true);
        addAction(getString("officerWindowRemove"), Action.REMOVE, buttonWidth, PAD + 2f * (buttonWidth + PAD), hasOfficer(member));
        addAction(getString("officerWindowClear"), Action.CLEAR, buttonWidth, PAD + 3f * (buttonWidth + PAD), true);

        refresh();
        parent.addComponent(panel).inMid();
        parent.bringComponentToTop(panel);
    }

    private void addSkill(CustomPanelAPI row, SkillSpecAPI skill, float x, float width) {
        TooltipMakerAPI icon = row.createUIElement(ICON_SIZE, ICON_SIZE, false);
        icon.addImage(skill.getSpriteName(), ICON_SIZE, ICON_SIZE, 0f);
        row.addUIElement(icon).inTL(x, 1f);

        float buttonsWidth = 3f * (SKILL_BUTTON_WIDTH + 3f);
        float nameWidth = width - ICON_SIZE - 5f - buttonsWidth;
        TooltipMakerAPI name = row.createUIElement(nameWidth, ROW_HEIGHT, false);
        name.addPara(name.shortenString(skill.getName(), nameWidth - 10f), 9f);
        row.addUIElement(name).inTL(x + ICON_SIZE + 5f, 0f);

        String[] labels = {getString("officerSkillNone"), getString("officerSkillNormal"), getString("officerSkillElite")};
        for (int level = 0; level <= (skill.isElite() ? MAX_SKILL_LEVEL : 1); level++) {
            addChoice(row, labels[level], new Choice(skill.getId(), null, level), SKILL_BUTTON_WIDTH,
                      x + width - buttonsWidth + level * (SKILL_BUTTON_WIDTH + 3f), (ROW_HEIGHT - BUTTON_HEIGHT) / 2f);
        }
    }

    private void addChoice(CustomPanelAPI target, String text, Choice choice, float width, float x, float y) {
        TooltipMakerAPI element = target.createUIElement(width, BUTTON_HEIGHT, false);
        ButtonAPI button = element.addAreaCheckbox(text, choice,
                                                   Misc.getBasePlayerColor(), Misc.getDarkPlayerColor(), Misc.getBrightPlayerColor(),
                                                   width, BUTTON_HEIGHT, 0f);
        target.addUIElement(element).inTL(x, y);
        choices.put(button, choice);
    }

    private void addAction(String text, Action action, float width, float xFromRight, boolean enabled) {
        TooltipMakerAPI element = panel.createUIElement(width, BUTTON_HEIGHT, false);
        element.addButton(text, action, width, BUTTON_HEIGHT, 0f).setEnabled(enabled);
        panel.addUIElement(element).inBR(xFromRight, PAD);
    }

    private int getSkillLevel(String skillId) {
        Integer level = skillLevels.get(skillId);
        return level == null ? 0 : level;
    }

    private int getOfficerLevel() {
        int officerLevel = 0;
        for (SkillSpecAPI skill : skills) {
            if (getSkillLevel(skill.getId()) > 0) {
                officerLevel++;
            }
        }
        return officerLevel;
    }

    private void refresh() {
        for (Map.Entry<ButtonAPI, Choice> entry : choices.entrySet()) {
            Choice choice = entry.getValue();
            boolean picked = (choice.skillId == null)
                    ? choice.personality.equals(personality)
                    : choice.level == getSkillLevel(choice.skillId);
            if (entry.getKey().isChecked() != picked) {
                entry.getKey().setChecked(picked);
            }
        }
        levelLabel.setText(String.format(getString("officerWindowLevel"), getOfficerLevel()));
    }

    private PersonAPI createOfficer() {
        PersonAPI officer = Global.getSector().getPlayerFaction().createRandomPerson();
        if (hasOfficer(member)) { // keep the same person when editing
            PersonAPI old = member.getCaptain();
            officer.setName(old.getName());
            officer.setGender(old.getGender());
            officer.setPortraitSprite(old.getPortraitSprite());
        }
        officer.setPersonality(personality);
        officer.getStats().setSkipRefresh(true);
        for (SkillSpecAPI skill : skills) {
            int level = getSkillLevel(skill.getId());
            if (level > 0) {
                officer.getStats().setSkillLevel(skill.getId(), level);
            }
        }
        officer.getStats().setLevel(getOfficerLevel());
        officer.getStats().setSkipRefresh(false);
        officer.getStats().refreshCharacterStatsEffects();
        return officer;
    }

    private void apply() {
        lastPersonality = personality;
        lastSkills = new HashMap<>(skillLevels);
        listener.officerChanged(createOfficer());
        closing = true;
    }

    @Override
    public void buttonPressed(Object buttonId) {
        if (closing) {
            return;
        }
        if (buttonId instanceof Choice) {
            Choice choice = (Choice) buttonId;
            if (choice.skillId == null) {
                personality = choice.personality;
            } else {
                skillLevels.put(choice.skillId, choice.level);
            }
        } else if (buttonId == Action.APPLY) {
            apply();
        } else if (buttonId == Action.REMOVE) {
            listener.officerChanged(null);
            closing = true;
        } else if (buttonId == Action.CLEAR) {
            skillLevels.clear();
        } else if (buttonId == Action.CANCEL) {
            closing = true;
        }
        refresh();
    }

    @Override
    public void advance(float amount) {
        if (closing) {
            parent.removeComponent(panel);
            open = null;
            return;
        }
        refresh(); // a clicked checkbox also toggles itself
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
        float screenWidth = Global.getSettings().getScreenWidth(), screenHeight = Global.getSettings().getScreenHeight();
        float x = position.getX(), y = position.getY(), w = position.getWidth(), h = position.getHeight();

        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        drawRect(0f, 0f, screenWidth, screenHeight, Color.BLACK, 0.6f * alphaMult);
        drawRect(x - 1f, y - 1f, w + 2f, h + 2f, Misc.getDarkPlayerColor(), alphaMult);
        drawRect(x, y, w, h, Color.BLACK, alphaMult);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }

    private static void drawRect(float x, float y, float w, float h, Color color, float alpha) {
        GL11.glColor4f(color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, alpha);
        GL11.glRectf(x, y, x + w, y + h);
    }

    // the window's own buttons get the events first. Nothing goes through to the refit screen behind it
    @Override
    public void processInput(List<InputEventAPI> events) {
        for (InputEventAPI event : events) {
            if (event.isConsumed()) {
                continue;
            }
            if (event.isKeyDownEvent() && !closing) {
                if (event.getEventValue() == Keyboard.KEY_ESCAPE) {
                    closing = true;
                } else if (event.getEventValue() == Keyboard.KEY_RETURN) {
                    apply();
                }
            }
            event.consume();
        }
    }

    /** Buttons report to the panel they're on, so the skill rows pass theirs on to the window. */
    private class RowPlugin extends BaseCustomUIPanelPlugin {
        @Override
        public void buttonPressed(Object buttonId) {
            SCVE_OfficerWindow.this.buttonPressed(buttonId);
        }
    }
}
