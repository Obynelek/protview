package protview;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

public class ProtView implements ClientModInitializer {
    private static final EquipmentSlot[] SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("protview.properties");
    private static final Properties CONFIG = new Properties();
    private static final float[] SIZES = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};

    private static final String[][] TOGGLES = {
        {"panel", "Panel obok celownika"},
        {"nick", "Nick w panelu"},
        {"overhead", "Nad głową"},
        {"icons", "Ikony nad głową"},
        {"durability", "Wytrzymałość"},
        {"head", "Hełm"},
        {"chest", "Napierśnik"},
        {"legs", "Spodnie"},
        {"feet", "Buty"},
        {"apples", "Rzeczy w rękach"},
        {"myapples", "Moje refy/koxy"},
        {"shield", "Czas tarczy"},
        {"potions", "Timery potek"},
        {"potionwarn", "Alarm potek"}
    };

    // Kiedy (czas w ms) komu wróci tarcza
    private final Map<UUID, Long> shields = new HashMap<>();

    // Ile ticków przed końcem efektu ostrzegać (200 = 10 s)
    private static final int WARN_TICKS = 200;
    private final Set<String> warned = new HashSet<>();

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::checkPotions);
        AttackEntityCallback.EVENT.register((attacker, world, hand, entity, hit) -> {
            if (world.isClientSide() && entity instanceof Player target && target.isBlocking()
                    && attacker.getItemInHand(hand).is(ItemTags.AXES)) {
                // tarcza blokuje tylko od przodu
                Vec3 toMe = attacker.position().subtract(target.position()).multiply(1, 0, 1).normalize();
                if (target.getViewVector(1.0f).multiply(1, 0, 1).normalize().dot(toMe) > 0) {
                    shields.put(target.getUUID(), System.currentTimeMillis() + 5000);
                }
            }
            return InteractionResult.PASS;
        });
        load();
        KeyMapping menuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "Ustawienia ObynelPvPpack", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O, KeyMapping.Category.MISC));
        KeyMapping effectsKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "Alarmy efektów ObynelPvPpack", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_9, KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (menuKey.consumeClick()) mc.setScreen(new Menu());
            while (effectsKey.consumeClick()) mc.setScreen(new EffectsMenu());
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("protview", "hud"), this::render);
    }

    private static void load() {
        if (!Files.exists(FILE)) return;
        try (Reader r = Files.newBufferedReader(FILE)) {
            CONFIG.load(r);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static void save() {
        try (Writer w = Files.newBufferedWriter(FILE)) {
            CONFIG.store(w, "ObynelPvPpack");
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static boolean on(String key) {
        return Boolean.parseBoolean(CONFIG.getProperty(key, "true"));
    }

    private static float size(String key) {
        try {
            return Float.parseFloat(CONFIG.getProperty(key, "1.0"));
        } catch (NumberFormatException e) {
            return 1.0f;
        }
    }

    private static boolean shown(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> on("head");
            case CHEST -> on("chest");
            case LEGS -> on("legs");
            case FEET -> on("feet");
            default -> false;
        };
    }

    private void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (on("overhead")) renderOverhead(mc, g, delta);
        if (on("panel")) renderPanel(mc, g);
        if (on("myapples")) renderMyApples(mc, g);
        if (on("shield")) renderShields(mc, g, delta);
        if (on("potions")) renderPotions(mc, g);
        if (on("potionwarn")) renderPotionWarning(mc, g);
    }

    private void renderPanel(Minecraft mc, GuiGraphics g) {
        Player target = findTarget(mc);
        if (target == null) return;
        float scale = size("panelSize");

        g.pose().pushMatrix();
        g.pose().translate(g.guiWidth() / 2f + 20, g.guiHeight() / 2f - 40);
        g.pose().scale(scale, scale);

        int y = 0;
        if (on("nick")) {
            g.drawString(mc.font, target.getName().getString(), 0, y, 0xFFFFFFFF, true);
            y += 12;
        }
        for (EquipmentSlot slot : SLOTS) {
            ItemStack stack = target.getItemBySlot(slot);
            if (stack.isEmpty() || !shown(slot)) continue;
            int level = protection(stack);
            g.renderItem(stack, 0, y);
            g.drawString(mc.font, "Prot " + level, 20, y + 4, color(level), true);
            y += 18;
        }
        if (on("apples")) {
            for (ItemStack held : new ItemStack[] {target.getMainHandItem(), target.getOffhandItem()}) {
                if (held.isEmpty()) continue;
                String name = held.getHoverName().getString();
                int col = 0xFFFFFFFF;
                if (held.is(Items.ENCHANTED_GOLDEN_APPLE)) {
                    name = "Koxy";
                    col = 0xFFFF55FF;
                } else if (held.is(Items.GOLDEN_APPLE)) {
                    name = "Refy";
                    col = 0xFFFFD700;
                }
                g.renderItem(held, 0, y);
                g.drawString(mc.font, name + " x" + held.getCount(), 20, y + 4, col, true);
                y += 18;
            }
        }
        g.pose().popMatrix();
    }

    // Twoje jabłka z całego ekwipunku (lewy górny róg)
    private void renderMyApples(Minecraft mc, GuiGraphics g) {
        float scale = size("panelSize");
        g.pose().pushMatrix();
        g.pose().translate(4, 4);
        g.pose().scale(scale, scale);
        drawCount(mc, g, Items.GOLDEN_APPLE, "Refy: ", 0, 0xFFFFD700);
        drawCount(mc, g, Items.ENCHANTED_GOLDEN_APPLE, "Koxy: ", 18, 0xFFFF55FF);
        g.pose().popMatrix();
    }

    private void drawCount(Minecraft mc, GuiGraphics g, Item item, String name, int y, int color) {
        var inventory = mc.player.getInventory();
        int total = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.is(item)) total += stack.getCount();
        }
        g.renderItem(new ItemStack(item), 0, y);
        g.drawString(mc.font, name + total, 20, y + 4, color, true);
    }

    private void renderOverhead(Minecraft mc, GuiGraphics g, DeltaTracker delta) {
        boolean icons = on("icons");
        boolean numbers = on("durability");
        if (!icons && !numbers) return;

        float scale = size("overheadSize");
        float partial = delta.getGameTimeDeltaPartialTick(true);
        var camera = mc.gameRenderer.getMainCamera();
        Vec3 camPos = camera.position();
        var f = camera.forwardVector();
        Vec3 forward = new Vec3(f.x(), f.y(), f.z());

        for (Player p : mc.level.players()) {
            if (p == mc.player || p.isSpectator() || p.isInvisibleTo(mc.player)) continue;
            Vec3 pos = p.getPosition(partial).add(0, p.getBbHeight() + 0.8, 0);
            Vec3 to = pos.subtract(camPos);
            if (to.length() > 48 || to.dot(forward) <= 0 || !mc.player.hasLineOfSight(p)) continue;

            // Kolejność: główna ręka, zbroja, druga ręka
            ItemStack main = p.getMainHandItem();
            ItemStack off = p.getOffhandItem();
            boolean hands = icons && on("apples");

            List<ItemStack> items = new ArrayList<>();
            if (hands && !main.isEmpty()) items.add(main);
            for (EquipmentSlot slot : SLOTS) {
                ItemStack stack = p.getItemBySlot(slot);
                if (shown(slot) && stack.isDamageableItem()) items.add(stack);
            }
            if (hands && !off.isEmpty()) items.add(off);
            if (items.isEmpty()) continue;

            Vec3 ndc = mc.gameRenderer.projectPointToScreen(pos);
            float sx = (float) ((ndc.x + 1) / 2 * g.guiWidth());
            float sy = (float) ((1 - ndc.y) / 2 * g.guiHeight());

            g.pose().pushMatrix();
            g.pose().translate(sx, sy);
            g.pose().scale(scale, scale);

            int x = -items.size() * 12;
            for (ItemStack stack : items) {
                if (icons) {
                    g.renderItem(stack, x + 4, -26);
                    // ilość (np. refy/koxy) dla rzeczy w rękach
                    if (stack == main || stack == off) g.renderItemDecorations(mc.font, stack, x + 4, -26);
                }
                if (numbers && stack.isDamageableItem()) {
                    int left = stack.getMaxDamage() - stack.getDamageValue();
                    String text = String.valueOf(left);
                    g.drawString(mc.font, text, x + 12 - mc.font.width(text) / 2, -9,
                            durabilityColor((float) left / stack.getMaxDamage()), true);
                }
                x += 24;
            }
            g.pose().popMatrix();
        }
    }

    // Czas do odnowienia tarczy pod celownikiem
    private void renderShields(Minecraft mc, GuiGraphics g, DeltaTracker delta) {
        int x = g.guiWidth() / 2;
        int y = g.guiHeight() / 2 + 16;

        float mine = mc.player.getCooldowns().getCooldownPercent(
                new ItemStack(Items.SHIELD), delta.getGameTimeDeltaPartialTick(true));
        if (mine > 0) {
            g.drawCenteredString(mc.font, "Twoja tarcza: " + String.format("%.1f s", mine * 5), x, y, 0xFFFF5555);
            y += 11;
        }

        long now = System.currentTimeMillis();
        shields.values().removeIf(end -> end <= now);
        for (Player p : mc.level.players()) {
            Long end = shields.get(p.getUUID());
            if (end == null) continue;
            String text = p.getName().getString() + ": " + String.format("%.1f s", (end - now) / 1000f);
            g.drawCenteredString(mc.font, text, x, y, 0xFF55FF55);
            y += 11;
        }
    }

    // Dźwięk raz, gdy efekt wchodzi w ostatnie 10 sekund
    private void checkPotions(Minecraft mc) {
        if (mc.player == null) {
            warned.clear();
            return;
        }
        Set<String> ending = new HashSet<>();
        for (MobEffectInstance e : mc.player.getActiveEffects()) {
            if (ending(e) && alarmOn(e)) ending.add(effectName(e));
        }
        if (on("potionwarn") && !warned.containsAll(ending)) {
            mc.player.playSound(SoundEvents.NOTE_BLOCK_PLING.value(), 1.0f, 1.0f);
        }
        warned.clear();
        warned.addAll(ending);
    }

    private static boolean ending(MobEffectInstance e) {
        return !e.isInfiniteDuration() && !e.isAmbient() && e.getDuration() <= WARN_TICKS;
    }

    // Klucz w pliku ustawień, np. effect.minecraft:speed
    private static String effectKey(MobEffect effect) {
        return "effect." + BuiltInRegistries.MOB_EFFECT.getKey(effect);
    }

    private static boolean alarmOn(MobEffectInstance e) {
        return on(effectKey(e.getEffect().value()));
    }

    private static String effectName(MobEffectInstance e) {
        String name = e.getEffect().value().getDisplayName().getString();
        return e.getAmplifier() > 0 ? name + " " + (e.getAmplifier() + 1) : name;
    }

    private static String time(MobEffectInstance e) {
        if (e.isInfiniteDuration()) return "∞";
        int sec = e.getDuration() / 20;
        return String.format("%d:%02d", sec / 60, sec % 60);
    }

    // Lista efektów z czasem w prawym górnym rogu (pod ikonami gry)
    private void renderPotions(Minecraft mc, GuiGraphics g) {
        int y = 56;
        for (MobEffectInstance e : mc.player.getActiveEffects()) {
            String text = effectName(e) + "  " + time(e);
            g.drawString(mc.font, text, g.guiWidth() - mc.font.width(text) - 4, y,
                    ending(e) ? 0xFFFF5555 : 0xFFFFFFFF, true);
            y += 11;
        }
    }

    // Napis nad celownikiem, gdy potka się kończy
    private void renderPotionWarning(Minecraft mc, GuiGraphics g) {
        int y = g.guiHeight() / 2 - 24;
        for (MobEffectInstance e : mc.player.getActiveEffects()) {
            if (!ending(e) || !alarmOn(e)) continue;
            g.drawCenteredString(mc.font, "Kończy się: " + effectName(e) + " (" + time(e) + ")",
                    g.guiWidth() / 2, y, 0xFFFF5555);
            y -= 11;
        }
    }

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

    private int durabilityColor(float part) {
        if (part > 0.5f) return 0xFF00FF00;
        if (part > 0.2f) return 0xFFFFFF00;
        return 0xFFFF5555;
    }

    private static class Menu extends Screen {
        Menu() {
            super(Component.literal("ObynelPvPpack - ustawienia"));
        }

        @Override
        protected void init() {
            int left = width / 2 - 155;
            int i = 0;
            for (String[] t : TOGGLES) {
                String key = t[0];
                String name = t[1];
                addRenderableWidget(Button.builder(label(name, on(key)), b -> {
                    CONFIG.setProperty(key, String.valueOf(!on(key)));
                    save();
                    b.setMessage(label(name, on(key)));
                }).bounds(left + (i % 2) * 160, 32 + (i / 2) * 22, 150, 20).build());
                i++;
            }
            sizeButton("panelSize", "Wielkość panelu", left + (i % 2) * 160, 32 + (i / 2) * 22);
            i++;
            sizeButton("overheadSize", "Wielkość nad głową", left + (i % 2) * 160, 32 + (i / 2) * 22);
            addRenderableWidget(Button.builder(Component.literal("Gotowe"), b -> onClose())
                    .bounds(width / 2 - 75, 32 + 8 * 22 + 2, 150, 20).build());
        }

        private void sizeButton(String key, String name, int x, int y) {
            addRenderableWidget(Button.builder(sizeLabel(name, key), b -> {
                float current = size(key);
                float next = SIZES[0];
                for (float s : SIZES) {
                    if (s > current) {
                        next = s;
                        break;
                    }
                }
                CONFIG.setProperty(key, String.valueOf(next));
                save();
                b.setMessage(sizeLabel(name, key));
            }).bounds(x, y, 150, 20).build());
        }

        private static Component label(String name, boolean value) {
            return Component.literal(name + ": " + (value ? "TAK" : "NIE"));
        }

        private static Component sizeLabel(String name, String key) {
            return Component.literal(name + ": " + Math.round(size(key) * 100) + "%");
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            super.render(g, mouseX, mouseY, partialTick);
            g.drawCenteredString(font, title, width / 2, 18, 0xFFFFFFFF);
        }
    }

    // Menu pod klawiszem 9: dla których efektów ma działać alarm
    private static class EffectsMenu extends Screen {
        private static final int PER_PAGE = 16;
        private int page = 0;

        EffectsMenu() {
            super(Component.literal("Alarmy efektów"));
        }

        private static List<MobEffect> effects() {
            List<MobEffect> list = new ArrayList<>();
            for (MobEffect effect : BuiltInRegistries.MOB_EFFECT) list.add(effect);
            list.sort(Comparator.comparing((MobEffect e) -> e.getDisplayName().getString()));
            return list;
        }

        @Override
        protected void init() {
            List<MobEffect> all = effects();
            int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
            page = Math.max(0, Math.min(page, pages - 1));
            int left = width / 2 - 155;

            for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < all.size(); i++) {
                MobEffect effect = all.get(page * PER_PAGE + i);
                String key = effectKey(effect);
                addRenderableWidget(Button.builder(label(effect), b -> {
                    CONFIG.setProperty(key, String.valueOf(!on(key)));
                    save();
                    b.setMessage(label(effect));
                }).bounds(left + (i % 2) * 160, 24 + (i / 2) * 20, 150, 18).build());
            }

            addRenderableWidget(Button.builder(Component.literal("< Poprzednia"), b -> {
                page = (page + pages - 1) % pages;
                rebuildWidgets();
            }).bounds(left, 188, 150, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Następna >"), b -> {
                page = (page + 1) % pages;
                rebuildWidgets();
            }).bounds(left + 160, 188, 150, 20).build());

            addRenderableWidget(Button.builder(Component.literal("Włącz wszystkie"), b -> setAll(true))
                    .bounds(left, 212, 100, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Wyłącz wszystkie"), b -> setAll(false))
                    .bounds(left + 105, 212, 100, 20).build());
            addRenderableWidget(Button.builder(Component.literal("Gotowe"), b -> onClose())
                    .bounds(left + 210, 212, 100, 20).build());
        }

        private void setAll(boolean value) {
            for (MobEffect effect : effects()) CONFIG.setProperty(effectKey(effect), String.valueOf(value));
            save();
            rebuildWidgets();
        }

        private static Component label(MobEffect effect) {
            return Component.literal(effect.getDisplayName().getString() + ": "
                    + (on(effectKey(effect)) ? "TAK" : "NIE"));
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            super.render(g, mouseX, mouseY, partialTick);
            g.drawCenteredString(font, title, width / 2, 10, 0xFFFFFFFF);
        }
    }
}
