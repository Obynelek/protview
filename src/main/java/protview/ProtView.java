package protview;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;

public class ProtView implements ClientModInitializer {
    private static final EquipmentSlot[] SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    @Override
    public void onInitializeClient() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("protview", "hud"), this::render);
    }

    private void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        renderDurability(mc, g, delta);
        Player target = findTarget(mc);
        if (target == null) return;

        int x = g.guiWidth() / 2 + 20;
        int y = g.guiHeight() / 2 - 40;
        g.drawString(mc.font, target.getName().getString(), x, y, 0xFFFFFFFF, true);
        y += 12;

        for (EquipmentSlot slot : SLOTS) {
            ItemStack stack = target.getItemBySlot(slot);
            if (stack.isEmpty()) continue;
            int level = protection(stack);
            g.renderItem(stack, x, y);
            g.drawString(mc.font, "Prot " + level, x + 20, y + 4, color(level), true);
            y += 18;
        }
    }

    // Ikony zbroi i pozostała wytrzymałość nad głowami widocznych graczy
    private void renderDurability(Minecraft mc, GuiGraphics g, DeltaTracker delta) {
        float partial = delta.getGameTimeDeltaPartialTick(true);
        var camera = mc.gameRenderer.getMainCamera();
        Vec3 camPos = camera.position();
        Vec3 forward = new Vec3(camera.forwardVector().x(), camera.forwardVector().y(), camera.forwardVector().z());

        for (Player p : mc.level.players()) {
            if (p == mc.player || p.isSpectator() || p.isInvisibleTo(mc.player)) continue;
            Vec3 pos = p.getPosition(partial).add(0, p.getBbHeight() + 0.8, 0);
            Vec3 to = pos.subtract(camPos);
            if (to.length() > 48 || to.dot(forward) <= 0 || !mc.player.hasLineOfSight(p)) continue;

            Vec3 ndc = mc.gameRenderer.projectPointToScreen(pos);
            int cx = (int) ((ndc.x + 1) / 2 * g.guiWidth());
            int cy = (int) ((1 - ndc.y) / 2 * g.guiHeight());

            int count = 0;
            for (EquipmentSlot slot : SLOTS) {
                if (p.getItemBySlot(slot).isDamageableItem()) count++;
            }
            int x = cx - count * 12;
            for (EquipmentSlot slot : SLOTS) {
                ItemStack stack = p.getItemBySlot(slot);
                if (!stack.isDamageableItem()) continue;
                int left = stack.getMaxDamage() - stack.getDamageValue();
                String text = String.valueOf(left);
                g.renderItem(stack, x + 4, cy - 26);
                g.drawString(mc.font, text, x + 12 - mc.font.width(text) / 2, cy - 9,
                        durabilityColor((float) left / stack.getMaxDamage()), true);
                x += 24;
            }
        }
    }

    private int durabilityColor(float part) {
        if (part > 0.5f) return 0xFF00FF00;
        if (part > 0.2f) return 0xFFFFFF00;
        return 0xFFFF5555;
    }

    // Gracz najbliżej celownika (do 48 bloków), tylko widoczny, bez patrzenia przez ściany
    private Player findTarget(Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getViewVector(1.0f);
        Player best = null;
        double bestDot = 0.99;
        for (Player p : mc.level.players()) {
            if (p == mc.player || p.isSpectator() || p.isInvisibleTo(mc.player)) continue;
            Vec3 to = p.getBoundingBox().getCenter().subtract(eye);
            if (to.length() > 48 || !mc.player.hasLineOfSight(p)) continue;
            double dot = to.normalize().dot(look);
            if (dot > bestDot) {
                bestDot = dot;
                best = p;
            }
        }
        return best;
    }

    private int protection(ItemStack stack) {
        for (var entry : stack.getEnchantments().entrySet()) {
            if (entry.getKey().is(Enchantments.PROTECTION)) return entry.getIntValue();
        }
        return 0;
    }

    private int color(int level) {
        if (level >= 4) return 0xFF00FF00;
        if (level == 3) return 0xFFFF9600;
        if (level >= 1) return 0xFFFFFF00;
        return 0xFFFF5555;
    }
}
