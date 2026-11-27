package com.cdp.narrate.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class BroadcastControlScreen extends Screen {
    private final List<CycleButton<Boolean>> hudButtons = new ArrayList<>();
    private CycleButton<BroadcastOption.MapMode> mapModeButton;
    private int left, top, panelWidth, panelHeight, buttonHeight;

    BroadcastControlScreen() {
        super(Component.translatable("screen.cdp_narrate.panel"));
    }

    @Override
    protected void init() {
        hudButtons.clear();
        panelWidth = Math.min(312, width - 8);
        buttonHeight = Mth.clamp((height - 72) / 7, 12, 20);
        int step = buttonHeight + 3;
        panelHeight = 7 * step + 44;
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        int x = left + 10, y = top + 26;
        int full = panelWidth - 20, half = (full - 4) / 2;
        addToggle(BroadcastOption.HUD, x, y, full);
        int right = x + half + 4;
        hudButtons.add(addToggle(BroadcastOption.SCOREBOARD, x, y + step, half));
        hudButtons.add(addToggle(BroadcastOption.ROSTER, right, y + step, half));
        hudButtons.add(addToggle(BroadcastOption.MINIMAP, x, y + 2 * step, half));
        mapModeButton = addRenderableWidget(CycleButton.<BroadcastOption.MapMode>builder(mode ->
                        Component.translatable("hud.cdp_narrate.map_" + mode.name().toLowerCase(Locale.ROOT)))
                .withValues(BroadcastOption.MapMode.values()).withInitialValue(BroadcastOption.mapMode())
                .create(right, y + 2 * step, half, buttonHeight, Component.translatable("option.cdp_narrate.map_mode"),
                        (button, mode) -> BroadcastOption.setMapMode(mode)));
        hudButtons.add(addToggle(BroadcastOption.KILL_FEED, x, y + 3 * step, half));
        hudButtons.add(addToggle(BroadcastOption.STREAK_FEED, right, y + 3 * step, half));
        hudButtons.add(addToggle(BroadcastOption.PLAYER_CARD, x, y + 4 * step, half));
        hudButtons.add(addToggle(BroadcastOption.CONTROLS, right, y + 4 * step, half));
        setHudButtonsActive(BroadcastOption.HUD.enabled());
        addToggle(BroadcastOption.HIGHLIGHT, x, y + 5 * step + 5, full);
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(x, y + 6 * step + 10, full, buttonHeight).build());
    }

    private CycleButton<Boolean> addToggle(BroadcastOption option, int x, int y, int w) {
        var builder = CycleButton.onOffBuilder(option.enabled());
        if (option == BroadcastOption.HUD || option == BroadcastOption.HIGHLIGHT) {
            var tooltip = Tooltip.create(Component.translatable("option.cdp_narrate." + option.key + ".tooltip"));
            builder.withTooltip(value -> tooltip);
        }
        return addRenderableWidget(builder.create(x, y, w, buttonHeight,
                Component.translatable("option.cdp_narrate." + option.key), (button, enabled) -> {
                    option.setEnabled(enabled);
                    if (option == BroadcastOption.HUD || option == BroadcastOption.MINIMAP) {
                        setHudButtonsActive(BroadcastOption.HUD.enabled());
                    }
                }));
    }

    private void setHudButtonsActive(boolean active) {
        hudButtons.forEach(button -> button.active = active);
        mapModeButton.active = active && BroadcastOption.MINIMAP.enabled();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        graphics.fill(0, 0, width, height, 0x55000000);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xF019242D);
        graphics.renderOutline(left, top, panelWidth, panelHeight, 0xFF586B78);
        graphics.drawString(font, title, left + 10, top + 10, 0xFFF4F6F6, false);
        int divider = top + 26 + 5 * (buttonHeight + 3);
        graphics.hLine(left + 10, left + panelWidth - 11, divider, 0xFF435360);
        super.render(graphics, mouseX, mouseY, partial);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (NarrateClient.panelKey().matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (!NarrateClient.panelKey().matchesMouse(button)) return false;
        onClose();
        return true;
    }

    @Override public boolean isPauseScreen() { return false; }
}
