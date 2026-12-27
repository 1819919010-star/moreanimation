package com.github.JumDa5he.moreanimation.client.gui;

import com.github.JumDa5he.moreanimation.client.GeckoForm;
import com.github.JumDa5he.moreanimation.client.tears.LocalTears;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.network.ExpressionPacket;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.compat.network.TerminalControlPacket;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ExpressionScreen extends Screen {
    private static final int PANEL_W = 400;
    private static final int PANEL_H = 281;
    private static final int BLUE = 0xFF4EC9F5;
    private static final int GREEN = 0xFF55D68B;
    private static final int RED = 0xFFEB6A73;
    private static final List<String> EXPRESSIONS = MaidAnimationData.EXPRESSIONS;

    private final int maidId;
    private List<FormattedCharSequence> panelTooltip;
    private ClientTooltipPositioner panelTooltipPositioner;
    private final MaidRef target;

    public boolean targets(MaidRef other) {
        return target.equals(other);
    }

    private final Map<String, Integer> masks = new LinkedHashMap<>();
    private Tab tab = Tab.EXPRESSIONS;
    private int page;
    private static final List<MoodVisualState.Effect> MOOD_EFFECTS = List.of(
            MoodVisualState.Effect.SAD_RAIN_CLOUD, MoodVisualState.Effect.SUNNY_RAINBOW,
            MoodVisualState.Effect.QUESTION, MoodVisualState.Effect.EXCLAMATION,
            MoodVisualState.Effect.ANGER, MoodVisualState.Effect.SPEECHLESS);
    private boolean injuredAuto = true;
    private boolean tearsEnabled;
    private boolean autoPet = false;
    private boolean autoHug = false;
    private boolean randomSleepPose = true;
    private int formMode = MaidAnimationData.FORM_AUTO;

    public ExpressionScreen(EntityMaid maid) {
        super(Component.translatable("gui.moreanimation.terminal.title"));
        this.maidId = maid.getId();
        this.target = new MaidRef(maid);
        MaidAnimationData.ACTIONS.keySet().forEach(key -> masks.put(key, Integer.MAX_VALUE));
    }

    public int getMaidId() {
        return maidId;
    }

    @Override
    protected void init() {
        rebuild();
        sendControl("request", "", "", false);
    }

    private void rebuild() {
        clearWidgets();
        int left = width / 2 - PANEL_W / 2;
        int top = height / 2 - PANEL_H / 2;
        int tabX = left + 18;
        int tabY = top + 38;
        int tabW = 88;
        for (int i = 0; i < Tab.values().length; i++) {
            Tab value = Tab.values()[i];
            addRenderableWidget(new TerminalButton(tabX + (i % 4) * 92, tabY + (i / 4) * 26, tabW, 22,
                    Component.translatable(value.lang), () -> {
                tab = value;
                page = 0;
                rebuild();
            }, BLUE, tab == value));
        }
        int contentX = left + 18;
        int contentY = top + 98;
        if (tab == Tab.EXPRESSIONS) buildExpressions(contentX, contentY);
        else if (tab == Tab.OTHER) buildOther(contentX, contentY);
        else if (tab == Tab.INTERACTION) buildInteractions(contentX, contentY);
        else if (tab == Tab.SLEEP) buildSleep(contentX, contentY);
        else if (tab == Tab.MOOD) buildMood(contentX, contentY);
        else buildCategory(contentX, contentY, tab.category, 4);
    }

    private void buildExpressions(int x, int y) {
        int perPage = 6;
        int pages = Math.max(1, (EXPRESSIONS.size() + perPage - 1) / perPage);
        page = Math.min(page, pages - 1);
        for (int i = page * perPage; i < Math.min(EXPRESSIONS.size(), (page + 1) * perPage); i++) {
            String action = EXPRESSIONS.get(i);
            int local = i % perPage;
            addAction(x + (local % 2) * 186, y + (local / 2) * 31, 178,
                    "gui.moreanimation.action." + action, () -> sendExpression(action));
        }
        if (pages > 1) buildPages(x, y + 103, pages);
        addAction(x, y + 139, 364, "gui.moreanimation.stop", () -> sendExpression("stop"));
    }

    private void buildCategory(int x, int y, String category, int rows) {
        List<String> actions = MaidAnimationData.ACTIONS.get(category);
        int pages = Math.max(1, (actions.size() + rows - 1) / rows);
        page = Math.min(page, pages - 1);
        for (int i = page * rows; i < Math.min(actions.size(), (page + 1) * rows); i++) {
            String action = actions.get(i);
            boolean enabled = (masks.getOrDefault(category, 0) & (1 << i)) != 0;
            int by = y + (i % rows) * 32;
            addToggle(x, by, 258, Component.translatable(
                            enabled ? "gui.moreanimation.auto.on" : "gui.moreanimation.auto.off",
                            Component.translatable("gui.moreanimation.action." + safeKey(action))), enabled,
                    () -> sendControl("toggle", category, action, !enabled));
            addAction(x + 266, by, 98, "gui.moreanimation.play_now",
                    () -> sendControl("play", category, action, true));
        }
        if (pages > 1) buildPages(x, y + rows * 32, pages);
    }

    private void buildPages(int x, int y, int pages) {
        TerminalButton previous = new TerminalButton(x, y, 98, 24,
                Component.translatable("gui.moreanimation.page.previous"),
                () -> {
                    page--;
                    rebuild();
                }, BLUE, false);
        previous.active = page > 0;
        addRenderableWidget(previous);
        TerminalButton indicator = new TerminalButton(x + 104, y, 156, 24,
                Component.translatable("gui.moreanimation.page.number", page + 1, pages), () -> {
        }, BLUE, false);
        indicator.active = false;
        addRenderableWidget(indicator);
        TerminalButton next = new TerminalButton(x + 266, y, 98, 24,
                Component.translatable("gui.moreanimation.page.next"),
                () -> {
                    page++;
                    rebuild();
                }, BLUE, false);
        next.active = page + 1 < pages;
        addRenderableWidget(next);
    }

    private void buildMood(int x, int y) {
        int perPage = 6;
        int pages = Math.max(1, (MOOD_EFFECTS.size() + perPage - 1) / perPage);
        page = Math.min(page, pages - 1);
        for (int i = page * perPage; i < Math.min(MOOD_EFFECTS.size(), (page + 1) * perPage); i++) {
            MoodVisualState.Effect effect = MOOD_EFFECTS.get(i);
            int local = i % perPage;
            addAction(x + (local % 2) * 186, y + (local / 2) * 31, 178,
                    "gui.moreanimation.mood." + effect.name().toLowerCase(Locale.ROOT),
                    () -> sendControl("mood_play", "", effect.name(), true));
        }
        if (pages > 1) buildPages(x, y + 103, pages);
        addAction(x, y + 139, 364, "gui.moreanimation.mood.stop",
                () -> sendControl("mood_stop", "", "", false));
    }

    private void buildSleep(int x, int y) {
        addToggle(x, y, 364, Component.translatable(randomSleepPose
                        ? "gui.moreanimation.random_sleep_pose.on"
                        : "gui.moreanimation.random_sleep_pose.off"), randomSleepPose,
                () -> {
                    randomSleepPose = !randomSleepPose;
                    sendControl("random_sleep_pose", "", "", randomSleepPose);
                    rebuild();
                });
        buildCategory(x, y + 32, "sleep", 3);
    }

    private void buildInteractions(int x, int y) {
        addToggle(x, y, 178, Component.translatable(autoPet
                        ? "gui.moreanimation.auto_pet.on" : "gui.moreanimation.auto_pet.off"), autoPet,
                () -> {
                    autoPet = !autoPet;
                    sendControl("auto_pet", "", "", autoPet);
                    rebuild();
                });
        addToggle(x + 186, y, 178, Component.translatable(autoHug
                        ? "gui.moreanimation.auto_hug.on" : "gui.moreanimation.auto_hug.off"), autoHug,
                () -> {
                    autoHug = !autoHug;
                    sendControl("auto_hug", "", "", autoHug);
                    rebuild();
                });
        String[] interactions = {"pet_owner", "pet_maid", "hug_owner", "hug_maid", "hand_hold"};
        for (int i = 0; i < interactions.length; i++) {
            String interaction = interactions[i];
            addAction(x + (i % 2) * 186, y + 29 + (i / 2) * 29, 178,
                    "gui.moreanimation.interaction." + interaction,
                    () -> sendControl("interaction", "", interaction, true));
        }
        tearsEnabled = LocalTears.enabled(maidId);
        addToggle(x + 186, y + 87, 178, Component.translatable(tearsEnabled
                ? "gui.moreanimation.tears.on" : "gui.moreanimation.tears.off"), tearsEnabled, () -> {
            LocalTears.toggle(maidId);
            rebuild();
        });
        // 左侧优先显示当前姿态，另一侧可以直接选另一种，不必先退出终端改坐姿。
        EntityMaid maid = minecraft == null ? null : target.resolve(minecraft.level);
        boolean seated = maid != null && maid.isMaidInSittingPose();
        addFearHug(x, y + 116, seated ? "hug_sit_maid" : "hug_shiver_maid");
        addFearHug(x + 124, y + 116, seated ? "hug_shiver_maid" : "hug_sit_maid");
        addFearHug(x + 248, y + 116, "hug_look_maid");
        graphicsHintButton(x, y + 145);
    }

    private void addFearHug(int x, int y, String action) {
        addAction(x, y, 116, "gui.moreanimation.interaction." + action,
                () -> sendControl("interaction", "", action, true));
    }

    private void graphicsHintButton(int x, int y) {
        TerminalButton hint = new TerminalButton(x, y, 364, 22,
                Component.translatable("gui.moreanimation.interaction.cooldown"), () -> {
        }, 0xFF64768B, false);
        hint.active = false;
        addRenderableWidget(hint);
    }

    private void buildOther(int x, int y) {
        page = Math.min(page, 1);
        if (page == 1) {
            String[] actions = {"kneel_bow", "retch", "gunpoint_fear"};
            for (int i = 0; i < actions.length; i++) {
                String action = actions[i];
                addAction(x, y + i * 31, 364, "gui.moreanimation.action." + action,
                        () -> sendControl("play", "other", action, true));
            }
            buildPages(x, y + 103, 2);
            addAction(x, y + 139, 364, "gui.moreanimation.other.stop_body",
                    () -> sendControl("stop_body", "other", "", false));
            return;
        }
        addToggle(x, y, 258, Component.translatable(injuredAuto
                        ? "gui.moreanimation.injured.on" : "gui.moreanimation.injured.off"), injuredAuto,
                () -> {
                    injuredAuto = !injuredAuto;
                    sendControl("injured_auto", "", "", injuredAuto);
                    rebuild();
                });
        addAction(x + 266, y, 98, "gui.moreanimation.play_now",
                () -> sendControl("play", "other", "injured_kneel", true));
        addAction(x, y + 36, 364, formModeKey(), () -> {
            formMode = (formMode + 1) % (MaidAnimationData.FORM_FOX + 1);
            sendControl("form_mode", "", Integer.toString(formMode), true);
            rebuild();
        });
        buildPages(x, y + 103, 2);
    }

    private String formModeKey() {
        return switch (formMode) {
            case MaidAnimationData.FORM_HUMAN -> "gui.moreanimation.form.human";
            case MaidAnimationData.FORM_FOX -> "gui.moreanimation.form.fox";
            default -> "gui.moreanimation.form.auto";
        };
    }

    private void addAction(int x, int y, int w, String key, Runnable press) {
        addRenderableWidget(new TerminalButton(x, y, w, 24, Component.translatable(key), press, BLUE, false));
    }

    private void addToggle(int x, int y, int w, Component text, boolean enabled, Runnable press) {
        addRenderableWidget(new TerminalButton(x, y, w, 24, text, press, enabled ? GREEN : RED, enabled));
    }

    private String safeKey(String action) {
        return "!??!".equals(action) ? "question" : action;
    }

    private void sendExpression(String action) {
        // 由服务端确认准入和开始时刻，避免本地预播绕过互动保护或重复重启。
        PacketDistributor.sendToServer(new ExpressionPacket(target, action));
    }

    private void sendControl(String command, String category, String value, boolean enabled) {
        if ("hand_hold".equals(value) && (minecraft == null || minecraft.level == null || minecraft.player == null
                || !(minecraft.level.getEntity(maidId) instanceof EntityMaid maid)
                || !minecraft.player.getUUID().equals(maid.getOwnerUUID()))) return;
        PacketDistributor.sendToServer(new TerminalControlPacket(target, command, category, value, enabled));
    }

    public void receiveData(Map<String, Integer> newMasks, boolean newInjuredAuto,
                            boolean newAutoPet, boolean newAutoHug, boolean newRandomSleepPose,
                            int newFormMode) {
        masks.clear();
        masks.putAll(newMasks);
        injuredAuto = newInjuredAuto;
        autoPet = newAutoPet;
        autoHug = newAutoHug;
        randomSleepPose = newRandomSleepPose;
        formMode = newFormMode;
        rebuild();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        double scale = panelScale();
        graphics.pose().pushPose();
        graphics.pose().translate(width / 2.0, height / 2.0, 0);
        graphics.pose().scale((float) scale, (float) scale, 1);
        graphics.pose().translate(-width / 2.0, -height / 2.0, 0);
        int left = width / 2 - PANEL_W / 2;
        int top = height / 2 - PANEL_H / 2;
        graphics.fill(left - 3, top - 3, left + PANEL_W + 3, top + PANEL_H + 3, 0x99000000);
        graphics.fill(left, top, left + PANEL_W, top + PANEL_H, 0xE8121B27);
        graphics.fill(left, top, left + PANEL_W, top + 2, BLUE);
        graphics.fill(left + 12, top + 90, left + PANEL_W - 12, top + 91, 0xFF314559);
        graphics.drawCenteredString(font, title, width / 2, top + 15, 0xFFF4F7FB);
        if (tab == Tab.OTHER && page == 0 && minecraft != null
                && GeckoForm.unavailable(target.resolve(minecraft.level))) {
            graphics.drawCenteredString(font, Component.translatable("gui.moreanimation.form.unavailable"),
                    width / 2, top + 173, 0xFFCAD5DE);
        }
        // 1.21 的 Screen.render 会重画背景；只在已缩放坐标内绘制控件。
        int localMouseX = (int) Math.floor(panelX(mouseX));
        int localMouseY = (int) Math.floor(panelY(mouseY));
        for (var renderable : renderables) renderable.render(graphics, localMouseX, localMouseY, partialTick);
        if (panelTooltip != null) {
            graphics.renderTooltip(font, panelTooltip, panelTooltipPositioner, localMouseX, localMouseY);
            panelTooltip = null;
            panelTooltipPositioner = null;
        }
        graphics.pose().popPose();
    }

    @Override
    public void setTooltipForNextRenderPass(List<FormattedCharSequence> tooltip,
                                            ClientTooltipPositioner positioner, boolean override) {
        // 默认 Screen 会在面板缩放结束后绘制提示，改为与按钮共用坐标和缩放。
        if (panelTooltip == null || override) {
            panelTooltip = tooltip;
            panelTooltipPositioner = positioner;
        }
    }

    /**
     * 小窗口按整块面板缩放，所有鼠标事件同时换回同一套按钮坐标。
     */
    private double panelScale() {
        return Math.max(.1, Math.min(1, Math.min((width - 12.0) / PANEL_W, (height - 12.0) / PANEL_H)));
    }

    private double panelX(double x) {
        return (x - width / 2.0) / panelScale() + width / 2.0;
    }

    private double panelY(double y) {
        return (y - height / 2.0) / panelScale() + height / 2.0;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return super.mouseClicked(panelX(x), panelY(y), button);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return super.mouseReleased(panelX(x), panelY(y), button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return super.mouseDragged(panelX(x), panelY(y), button, dx / panelScale(), dy / panelScale());
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        return super.mouseScrolled(panelX(x), panelY(y), scrollX, scrollY);
    }

    @Override
    public void mouseMoved(double x, double y) {
        super.mouseMoved(panelX(x), panelY(y));
    }

    @Override
    public void tick() {
        super.tick();
        if (tab == Tab.INTERACTION && tearsEnabled != LocalTears.enabled(maidId)) rebuild();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private enum Tab {
        EXPRESSIONS("gui.moreanimation.tab.expressions", ""),
        STAND("gui.moreanimation.tab.stand", "stand"),
        SIT("gui.moreanimation.tab.sit", "sit"),
        SLEEP("gui.moreanimation.tab.sleep", "sleep"),
        INTERACTION("gui.moreanimation.tab.interaction", "interaction"),
        MOOD("gui.moreanimation.tab.mood", "mood"),
        OTHER("gui.moreanimation.tab.other", "other");
        private final String lang;
        private final String category;

        Tab(String lang, String category) {
            this.lang = lang;
            this.category = category;
        }
    }
}
