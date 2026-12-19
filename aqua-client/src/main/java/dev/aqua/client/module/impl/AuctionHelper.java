package dev.aqua.client.module.impl;

import dev.aqua.client.mixin.HandledScreenMixin;
import dev.aqua.client.module.Category;
import dev.aqua.client.module.Module;
import dev.aqua.client.setting.BoolSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auction Helper — на аукционе (сундучный GUI) считает цену за 1 штуку в каждом объявлении
 * (цена из описания ÷ количество в стопке), и самое дешёвое за штуку в каждой категории
 * подсвечивает зелёным. Рядом с окном — поиск по названию и кнопка «Купить самое дешёвое»
 * с ценой. Покупка = левый клик по товару (как на большинстве серверов).
 */
public class AuctionHelper extends Module {
    private static AuctionHelper instance;
    private final BoolSetting perUnit = add(new BoolSetting("Цена за штуку", true));

    private static TextFieldWidget search;
    private static ButtonWidget buyBtn;
    private static HandledScreen<?> active;
    private static int cheapestSlot = -1;     // самый дешёвый по поиску
    private static long cheapestTotal = -1;

    private static final Pattern NUM = Pattern.compile("(\\d[\\d .,]*\\d|\\d)\\s*(кк|kk|млн|m|тыс|к|k)?", Pattern.CASE_INSENSITIVE);
    private static final String PRICE_WORDS = "цена|стоим|купить|прода|buy|price|sell|cost|коин|coin|монет|руб|\\$|₽|емерал|эмерал|emerald";

    public AuctionHelper() {
        super("Auction Helper", "На аукционе подсвечивает самое дешёвое за штуку + поиск и покупка", Category.MISC);
        instance = this;
    }

    public static boolean on() { return instance != null && instance.isEnabled(); }

    /** Вызывается из AquaClient при открытии экрана-сундука: добавляет поиск и кнопку сбоку. */
    public static void init(HandledScreen<?> screen) {
        if (!on() || !(screen instanceof GenericContainerScreen)) { active = null; return; }
        MinecraftClient mc = MinecraftClient.getInstance();
        HandledScreenMixin a = (HandledScreenMixin) screen;
        int px = a.aqua$x() + a.aqua$bgWidth() + 6;
        int py = a.aqua$y() + 8;
        search = new TextFieldWidget(mc.textRenderer, px, py + 12, 120, 16, Text.literal("Поиск"));
        search.setPlaceholder(Text.literal("§7название, напр. golden ap"));
        search.setMaxLength(48);
        buyBtn = ButtonWidget.builder(Text.literal("Купить самое дешёвое"), b -> buyCheapest())
                .dimensions(px, py + 34, 120, 18).build();
        try {
            net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen).add(search);
            net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen).add(buyBtn);
            active = screen;
        } catch (Throwable t) { active = null; }
    }

    /** Отрисовка каждый кадр (из AquaClient): подсветка самого дешёвого за штуку + цена у кнопки. */
    public static void render(HandledScreen<?> screen, DrawContext dc, double mx, double my) {
        if (!on() || screen != active || !(screen instanceof GenericContainerScreen)) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;
        HandledScreenMixin a = (HandledScreenMixin) screen;
        int ox = a.aqua$x(), oy = a.aqua$y();
        ScreenHandler h = screen.getScreenHandler();

        // цена за штуку по каждому слоту-объявлению
        Map<Slot, Double> unit = new HashMap<>();
        Map<Slot, Long> total = new HashMap<>();
        Map<String, Double> bestPerGroup = new HashMap<>();
        for (Slot s : h.slots) {
            if (s.inventory == mc.player.getInventory()) continue;   // только объявления, не свой инвентарь
            ItemStack st = s.getStack();
            if (st.isEmpty()) continue;
            long price = parsePrice(st);
            if (price <= 0) continue;
            double u = (double) price / Math.max(1, st.getCount());
            unit.put(s, u);
            total.put(s, price);
            String key = groupKey(st);
            Double b = bestPerGroup.get(key);
            if (b == null || u < b) bestPerGroup.put(key, u);
        }

        // подсветка: зелёным — самый дешёвый за штуку в своей категории
        String q = search != null ? search.getText().trim().toLowerCase(Locale.ROOT) : "";
        cheapestSlot = -1; cheapestTotal = -1;
        double bestMatchUnit = Double.MAX_VALUE;
        for (Map.Entry<Slot, Double> e : unit.entrySet()) {
            Slot s = e.getKey();
            boolean best = Math.abs(e.getValue() - bestPerGroup.getOrDefault(groupKey(s.getStack()), -1.0)) < 1e-6;
            int sx = ox + s.x, sy = oy + s.y;
            if (best) {
                dc.fill(sx, sy, sx + 16, sy + 16, 0x6033FF55);               // зелёная заливка
                border(dc, sx - 1, sy - 1, 18, 18, 0xFF33FF55);              // зелёная рамка
            }
            if (!q.isEmpty() && matches(s.getStack(), q) && e.getValue() < bestMatchUnit) {
                bestMatchUnit = e.getValue();
                cheapestSlot = s.id;
                cheapestTotal = total.get(s);
            }
        }

        // цена самого дешёвого по поиску — у кнопки
        if (buyBtn != null) {
            int bx = buyBtn.getX(), by = buyBtn.getY();
            if (cheapestSlot >= 0) {
                Slot s = slotById(h, cheapestSlot);
                String line = "§aЦена: §f" + fmt(cheapestTotal) + (s != null && perUnitOn() ? " §7(" + fmt(Math.round(bestMatchUnit)) + "/шт)" : "");
                dc.drawText(mc.textRenderer, Text.literal(line), bx, by + 20, 0xFFFFFFFF, true);
            } else if (!q.isEmpty()) {
                dc.drawText(mc.textRenderer, Text.literal("§7не найдено"), bx, by + 20, 0xFFFFFFFF, true);
            }
        }
    }

    private static void border(DrawContext dc, int x, int y, int w, int h, int c) {
        dc.fill(x, y, x + w, y + 1, c);
        dc.fill(x, y + h - 1, x + w, y + h, c);
        dc.fill(x, y, x + 1, y + h, c);
        dc.fill(x + w - 1, y, x + w, y + h, c);
    }

    private static boolean perUnitOn() { return instance != null && instance.perUnit.isOn(); }

    private static void buyCheapest() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (active == null || mc.player == null || mc.interactionManager == null || cheapestSlot < 0) return;
        ScreenHandler h = active.getScreenHandler();
        mc.interactionManager.clickSlot(h.syncId, cheapestSlot, 0, SlotActionType.PICKUP, mc.player); // левый клик = покупка
    }

    private static Slot slotById(ScreenHandler h, int id) {
        for (Slot s : h.slots) if (s.id == id) return s;
        return null;
    }

    private static String groupKey(ItemStack st) {
        return Registries.ITEM.getId(st.getItem()).toString();
    }

    private static String fmt(long v) {
        if (v >= 1_000_000) return String.format(Locale.ROOT, "%.1fкк", v / 1_000_000.0);
        if (v >= 1_000) return String.format(Locale.ROOT, "%.1fк", v / 1_000.0);
        return String.valueOf(v);
    }

    // ---- парс цены из названия + описания ----
    private static List<String> lore(ItemStack st) {
        List<String> out = new ArrayList<>();
        out.add(st.getName().getString());
        //#if MC >= 1.20.5
        net.minecraft.component.type.LoreComponent l = st.get(net.minecraft.component.DataComponentTypes.LORE);
        if (l != null) for (Text t : l.lines()) out.add(t.getString());
        //#endif
        return out;
    }

    private static long parsePrice(ItemStack st) {
        long best = -1, bestKeyword = -1;
        Pattern pw = Pattern.compile(PRICE_WORDS, Pattern.CASE_INSENSITIVE);
        for (String line : lore(st)) {
            boolean keyword = pw.matcher(line).find();
            Matcher m = NUM.matcher(line);
            while (m.find()) {
                long v = value(m.group(1), m.group(2));
                if (v <= 0) continue;
                if (v > best) best = v;
                if (keyword && v > bestKeyword) bestKeyword = v;
            }
        }
        return bestKeyword > 0 ? bestKeyword : best;   // цена обычно на строке с ключевым словом, иначе — наибольшее число
    }

    private static long value(String digits, String suffix) {
        String d = digits.replaceAll("[ .,]", "");
        long base;
        try { base = Long.parseLong(d); } catch (Exception e) { return -1; }
        if (suffix == null) return base;
        String s = suffix.toLowerCase(Locale.ROOT);
        if (s.equals("кк") || s.equals("kk") || s.equals("m") || s.equals("млн")) return base * 1_000_000L;
        if (s.equals("к") || s.equals("k") || s.equals("тыс")) return base * 1_000L;
        return base;
    }

    // ---- сопоставление названия ----
    private static boolean matches(ItemStack st, String query) {
        if (query.isEmpty()) return false;
        String path = Registries.ITEM.getId(st.getItem()).getPath().toLowerCase(Locale.ROOT);
        String name = st.getName().getString().toLowerCase(Locale.ROOT);
        String hay = path + " " + name + " " + alias(path);
        for (String tok : query.split("\\s+")) {
            if (tok.isEmpty()) continue;
            if (hay.contains(tok)) continue;
            if (wordPrefix(hay, tok)) continue;
            return false;
        }
        return true;
    }

    private static boolean wordPrefix(String hay, String tok) {
        for (String w : hay.split("[ _]")) if (w.startsWith(tok)) return true;
        return false;
    }

    /** Русские/жаргонные синонимы для частых предметов, чтобы искать на русском и сокращениями. */
    private static String alias(String path) {
        return switch (path) {
            case "golden_apple" -> "золотое яблоко голд ап гапл gapple";
            case "enchanted_golden_apple" -> "зачарованное золотое яблоко ноч нотч notch god apple гапл";
            case "ender_pearl" -> "эндер жемчуг перл перлы pearl";
            case "totem_of_undying" -> "тотем бессмертия тотем totem";
            case "diamond" -> "алмаз алмазы даймонд";
            case "netherite_ingot" -> "незерит незеритовый слиток netherite";
            case "experience_bottle" -> "опыт бутыль опыта экспа xp";
            case "elytra" -> "элитры элитра крылья";
            case "shulker_box" -> "шалкер шалкербокс";
            default -> "";
        };
    }
}
