package dev.ulian.aquasession.gui;
//#if MC >= 1.21.11

import dev.ulian.aquasession.AquaSession;
import dev.ulian.aquasession.session.GuestConnection;
import dev.ulian.aquasession.session.SessionManager;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** The "Адрес твоей сессии" window (Right Shift / .session). */
public final class SessionScreen extends Screen {
    // palette
    private static final int PANEL = 0xF2141726;
    private static final int PANEL_EDGE = 0xFF262B45;
    private static final int BOX = 0xFF1C2036;
    private static final int BOX_HOVER = 0xFF242944;
    private static final int ACCENT = 0xFF6D6AF5;
    private static final int ACCENT_HOVER = 0xFF8380FF;
    private static final int ACCENT_DARK = 0xFF2E2C66;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int TEXT = 0xFFDADCEB;
    private static final int MUTED = 0xFF8D91AD;
    private static final int RED = 0xFFF0596A;
    private static final int GOLD = 0xFFFFB648;
    private static final int GREEN = 0xFF4BE08A;


    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<Hit> hits = new ArrayList<>();
    private final Screen parent;
    private String copied = "";
    private long copiedAt;
    private double scroll;
    private int contentHeight;

    public SessionScreen(Screen parent) {
        super(Text.literal("Общая сессия"));
        this.parent = parent;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent instanceof SessionScreen ? null : parent);
    }

    // ---------------------------------------------------------------- render

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        hits.clear();
        SessionManager s = SessionManager.get();

        int available = height - 8;
        int panelH = Math.min(contentHeight + 24, available);
        int maxScroll = Math.max(0, contentHeight + 24 - available);
        scroll = Math.max(0, Math.min(scroll, maxScroll));
        boolean wide = s.isRunning() && width >= 380;
        int W = wide ? Math.min(width - 12, 470) : Math.min(width - 16, 300);
        int px = (width - W) / 2;
        int py = Math.max(4, (height - panelH) / 2);

        round(ctx, px - 1, py - 1, W + 2, panelH + 2, 7, PANEL_EDGE);
        round(ctx, px, py, W, panelH, 6, PANEL);

        ctx.enableScissor(px, py + 2, px + W, py + panelH - 2);
        int y = py + (wide ? 9 : 12) - (int) scroll;
        int startY = y;
        int x = px + 16;
        int inner = W - 32;

        if (!wide) {
        String pill = "✦ Пригласить";
        int pillW = textRenderer.getWidth(pill) + 14;
        round(ctx, px + (W - pillW) / 2, y, pillW, 13, 6, ACCENT_DARK);
        ctx.drawText(textRenderer, pill, px + (W - pillW) / 2 + 7, y + 3, 0xFFB9B7FF, false);
        y += 18;
        }

        if (!s.isRunning()) {
            y = renderStart(ctx, s, x, y, inner, mouseX, mouseY);
        } else if (wide) {
            y = renderWide(ctx, s, x, y, inner, mouseX, mouseY);
        } else {
            centered(ctx, "Адрес твоей сессии", y, WHITE, 1.4f);
            y += 17;
            y = renderLeft(ctx, s, x, y, inner, mouseX, mouseY);
            y += 6;
            y = renderRight(ctx, s, x, y, inner, mouseX, mouseY, true);
        }
        contentHeight = y - startY;
        ctx.disableScissor();

        if (maxScroll > 0) {
            int barH = Math.max(20, panelH * panelH / (contentHeight + 24));
            int barY = py + (int) ((panelH - barH) * (scroll / maxScroll));
            ctx.fill(px + W - 4, barY + 3, px + W - 2, barY + barH - 3, 0x66FFFFFF);
        }
        // Hits outside the visible panel area are not clickable.
        final int top = py;
        final int bottom = py + panelH;
        hits.removeIf(h -> h.y + h.h < top || h.y > bottom);
    }

    private int renderStart(DrawContext ctx, SessionManager s, int x, int y, int inner, int mx, int my) {
        centered(ctx, "Общая сессия", y, WHITE, 1.4f);
        y += 18;
        y = paragraph(ctx, "Второй ПК или друг заходит с обычного Minecraft 1.21.11, сначала смотрит твоими глазами, а потом может взять управление.", x, y, inner, MUTED, true);
        y += 10;
        boolean inGame = client != null && client.getNetworkHandler() != null;
        if (!inGame) {
            y = paragraph(ctx, "Сначала зайди на сервер — сессия делится тем, что ты видишь в игре.", x, y, inner, GOLD, true);
            y += 8;
        }
        y = bigButton(ctx, "Создать сессию", x, y, inner, mx, my, inGame, () -> {
            if (s.start()) scroll = 0;
        });
        y += 8;
        y = linkButton(ctx, "Закрыть", y, MUTED, mx, my, this::close);
        return y + 4;
    }

    /** Layout for normal screens: address on top, two columns, buttons in one row. */
    private int renderWide(DrawContext ctx, SessionManager s, int x, int y, int inner, int mx, int my) {
        centered(ctx, "Адрес твоей сессии", y - 2, WHITE, 1.4f);
        y += 14;
        String sub = "Отправь его второму ПК или другу. Зайти можно из любого Minecraft 1.21.11.";
        ctx.drawText(textRenderer, sub, x + (inner - textRenderer.getWidth(sub)) / 2, y, MUTED, false);
        y += 12;
        y = copyBox(ctx, "⛓", s.lanAddress(), "lan", x, y, inner, mx, my, false);
        y += 3;
        y = smallCopy(ctx, "Если домен не открывается: ", s.lanRawAddress(), "lanraw", x + 2, y, mx, my);
        y += 1;
        if (s.publicAddress() != null) {
            y = smallCopy(ctx, "Для друга через интернет: ", s.publicAddress(), "pub", x + 2, y, mx, my);
        } else {
            y = paragraph(ctx, s.internetStatus(), x + 2, y, inner - 4, 0xFF6F7390, false);
        }
        y += 2;
        ctx.fill(x, y, x + inner, y + 1, 0xFF262B45);
        y += 6;

        int left = (int) (inner * 0.56f);
        int gap = 12;
        int right = inner - left - gap;
        int yl = y;
        yl = step(ctx, "1", "Открой Сетевую игру", "Второй ПК: «Добавить сервер».", x, yl, left);
        yl = step(ctx, "2", "Вставь адрес и зайди", "Любой клиент 1.21.11, хоть Lunar.", x, yl, left);
        yl = step(ctx, "3", "Возьми управление", "Напиши команду — ты подтвердишь.", x, yl, left);
        yl = copyBox(ctx, "»", s.takeCommand(), "cmd", x + 22, yl - 2, left - 22, mx, my, true);
        ctx.fill(x + left + gap / 2, y, x + left + gap / 2 + 1, yl, 0xFF262B45);
        int yr = renderRight(ctx, s, x + left + gap, y, right, mx, my, false, true);
        y = Math.max(yl, yr) + 5;

        // buttons row
        int bw = Math.max(118, textRenderer.getWidth("Скопировать адрес") + 40);
        int bx = x + (inner - bw) / 2;
        bigButton(ctx, copiedRecently("lan") ? "Скопировано ✔" : "Скопировать адрес", bx, y, bw, mx, my, true,
                () -> copy("lan", s.lanAddress()));
        linkButton(ctx, "Закрыть сессию", y + 7, RED, mx, my, x + (bx - x) / 2, () -> s.stop(Text.literal("Хост закрыл сессию.")));
        linkButton(ctx, "Закрыть", y + 7, MUTED, mx, my, bx + bw + (x + inner - bx - bw) / 2, this::close);
        return y + 24;
    }

    /** Address + how to join. */
    private int renderLeft(DrawContext ctx, SessionManager s, int x, int y, int w, int mx, int my) {
        y = paragraph(ctx, "Отправь его второму ПК или другу. Зайти можно из любого Minecraft 1.21.11.", x, y, w, MUTED, false);
        y += 5;
        y = copyBox(ctx, "⛓", s.lanAddress(), "lan", x, y, w, mx, my, false);
        y += 3;
        y = smallCopy(ctx, "Если домен не открывается: ", s.lanRawAddress(), "lanraw", x + 2, y, mx, my);
        y += 2;
        if (s.publicAddress() != null) {
            y = smallCopy(ctx, "Через интернет: ", s.publicAddress(), "pub", x + 2, y, mx, my);
        } else {
            y = paragraph(ctx, s.internetStatus(), x + 2, y, w - 4, 0xFF6F7390, false);
        }
        y += 7;
        y = step(ctx, "1", "Открой Сетевую игру", "На втором ПК нажми «Добавить сервер». Подойдёт любой клиент: обычный, Lunar, с модами.", x, y, w);
        y = step(ctx, "2", "Вставь адрес и зайди", "Название любое. Сначала он смотрит твоими глазами.", x, y, w);
        y = step(ctx, "3", "Возьми управление", "Напиши там в чат команду ниже — ты подтвердишь. Код не показывай чужим.", x, y, w);
        y = copyBox(ctx, "»", s.takeCommand(), "cmd", x + 22, y - 2, w - 22, mx, my, true);
        return y + 4;
    }

    /** Who is connected, control, settings and buttons. */
    private int renderRight(DrawContext ctx, SessionManager s, int x, int y, int w, int mx, int my, boolean single) {
        return renderRight(ctx, s, x, y, w, mx, my, single, false);
    }

    private int renderRight(DrawContext ctx, SessionManager s, int x, int y, int w, int mx, int my, boolean single, boolean compact) {
        List<GuestConnection> live = s.liveGuests();
        GuestConnection ctrl = s.controller();
        GuestConnection req = s.pendingRequest();

        ctx.drawText(textRenderer, "Подключены", x, y, WHITE, false);
        y += 12;
        if (live.isEmpty()) {
            y = paragraph(ctx, "Пока никого. Дай адрес второму ПК.", x, y, w, MUTED, false);
        } else {
            for (GuestConnection g : live) {
                boolean c = g == ctrl;
                ctx.drawText(textRenderer, "●", x + 1, y, c ? GOLD : GREEN, false);
                ctx.drawText(textRenderer, textRenderer.trimToWidth(g.name + (c ? " — управляет" : " — смотрит"), w - 12), x + 11, y, TEXT, false);
                y += 11;
            }
        }
        y += 5;

        if (req != null) {
            round(ctx, x, y, w, 42, 4, 0xFF1E2A4A);
            ctx.drawText(textRenderer, textRenderer.trimToWidth(req.name + " просит управление", w - 12), x + 6, y + 5, WHITE, false);
            int half = (w - 16) / 2;
            boolean ha = in(mx, my, x + 6, y + 18, half, 18);
            round(ctx, x + 6, y + 18, half, 18, 4, ha ? 0xFF5FF09C : GREEN);
            ctx.drawText(textRenderer, "Разрешить", x + 6 + (half - textRenderer.getWidth("Разрешить")) / 2, y + 23, 0xFF07210F, false);
            hits.add(new Hit(x + 6, y + 18, half, 18, s::approveRequest));
            int dx = x + 10 + half;
            boolean hd = in(mx, my, dx, y + 18, half, 18);
            round(ctx, dx, y + 18, half, 18, 4, hd ? 0xFFFF7383 : RED);
            ctx.drawText(textRenderer, "Отклонить", dx + (half - textRenderer.getWidth("Отклонить")) / 2, y + 23, WHITE, false);
            hits.add(new Hit(dx, y + 18, half, 18, s::denyRequest));
            y += 48;
        }
        if (ctrl != null) {
            round(ctx, x, y, w, 42, 4, 0xFF3A2A12);
            ctx.drawText(textRenderer, textRenderer.trimToWidth("Управляет " + ctrl.name, w - 12), x + 6, y + 5, GOLD, false);
            boolean hover = in(mx, my, x + 6, y + 18, w - 12, 18);
            round(ctx, x + 6, y + 18, w - 12, 18, 4, hover ? 0xFFFFC56A : GOLD);
            String take = "Забрать управление";
            ctx.drawText(textRenderer, take, x + 6 + (w - 12 - textRenderer.getWidth(take)) / 2, y + 23, 0xFF2A1A05, false);
            hits.add(new Hit(x + 6, y + 18, w - 12, 18, () -> s.releaseControl(Text.literal("Ты забрал управление."))));
            y += 48;
        }

        ctx.drawText(textRenderer, "Сообщения сессии в чате", x, y, WHITE, false);
        y += 12;
        int half = (w - 4) / 2;
        segment(ctx, "Показывать", x, y, half, s.showMessages(), mx, my, () -> s.setShowMessages(true));
        y = segment(ctx, "Скрыть", x + half + 4, y, half, !s.showMessages(), mx, my, () -> s.setShowMessages(false));
        if (compact) return y;
        y += 2;
        y = paragraph(ctx, "Окно снова: Right Shift или .session", x, y, w, 0xFF6F7390, false);
        y += 6;

        y = bigButton(ctx, copiedRecently("lan") ? "Скопировано ✔" : "Скопировать адрес", x, y, w, mx, my, true,
                () -> copy("lan", s.lanAddress()));
        y += 7;
        int cx = single ? -1 : x + w / 2;
        y = linkButton(ctx, "Закрыть сессию", y, RED, mx, my, cx, () -> s.stop(Text.literal("Хост закрыл сессию.")));
        y += 3;
        y = linkButton(ctx, "Закрыть", y, MUTED, mx, my, cx, this::close);
        return y + 2;
    }

    // --------------------------------------------------------------- widgets

    private int step(DrawContext ctx, String num, String title, String body, int x, int y, int inner) {
        icon(ctx, num, x, y);
        ctx.drawText(textRenderer, num + ". " + title, x + 22, y + 1, WHITE, false);
        y += 12;
        y = paragraph(ctx, body, x + 22, y, inner - 22, MUTED, false);
        return y + 3;
    }

    private void icon(DrawContext ctx, String label, int x, int y) {
        round(ctx, x, y - 2, 15, 15, 4, ACCENT_DARK);
        ctx.drawText(textRenderer, label, x + 8 - textRenderer.getWidth(label) / 2, y + 2, 0xFFB9B7FF, false);
    }

    private int copyBox(DrawContext ctx, String glyph, String value, String key, int x, int y, int w, int mx, int my, boolean filled) {
        int h = 20;
        boolean hover = in(mx, my, x, y, w, h);
        round(ctx, x, y, w, h, 4, hover && !filled ? BOX_HOVER : BOX);
        ctx.drawText(textRenderer, glyph, x + 6, y + 6, MUTED, false);
        String label = copiedRecently(key) ? "✔ Скопировано" : "⧉ Скопировать";
        String shownValue = value == null ? "..." : value;
        if (textRenderer.getWidth(shownValue) + textRenderer.getWidth(label) + 34 > w) {
            label = copiedRecently(key) ? "✔" : "⧉";
        }
        int lw = textRenderer.getWidth(label);
        int maxValue = w - 26 - (filled ? lw + 15 : lw + 7);
        ctx.drawText(textRenderer, textRenderer.trimToWidth(shownValue, Math.max(20, maxValue)), x + 18, y + 6, WHITE, false);
        if (filled) {
            int bw = lw + 12;
            int bx = x + w - bw - 3;
            boolean bh = in(mx, my, bx, y + 3, bw, h - 6);
            round(ctx, bx, y + 3, bw, h - 6, 4, bh ? ACCENT_HOVER : ACCENT);
            ctx.drawText(textRenderer, label, bx + 6, y + 6, WHITE, false);
        } else {
            ctx.drawText(textRenderer, label, x + w - lw - 7, y + 6, hover ? TEXT : MUTED, false);
        }
        hits.add(new Hit(x, y, w, h, () -> copy(key, value)));
        return y + h;
    }

    private int smallCopy(DrawContext ctx, String prefix, String value, String key, int x, int y, int mx, int my) {
        if (value == null) return y;
        ctx.drawText(textRenderer, prefix, x, y, MUTED, false);
        int vx = x + textRenderer.getWidth(prefix);
        String shown = copiedRecently(key) ? value + "  ✔" : value;
        int vw = textRenderer.getWidth(shown);
        boolean hover = in(mx, my, vx - 2, y - 2, vw + 4, 12);
        ctx.drawText(textRenderer, shown, vx, y, hover ? WHITE : 0xFFB9B7FF, false);
        if (hover) ctx.fill(vx, y + 9, vx + textRenderer.getWidth(value), y + 10, 0xFFB9B7FF);
        hits.add(new Hit(vx - 2, y - 2, vw + 4, 12, () -> copy(key, value)));
        return y + 11;
    }

    private int segment(DrawContext ctx, String label, int x, int y, int w, boolean active, int mx, int my, Runnable action) {
        boolean hover = in(mx, my, x, y, w, 16);
        round(ctx, x, y, w, 16, 4, active ? ACCENT_DARK : (hover ? BOX_HOVER : BOX));
        ctx.drawText(textRenderer, label, x + (w - textRenderer.getWidth(label)) / 2, y + 4, active ? WHITE : MUTED, false);
        hits.add(new Hit(x, y, w, 16, action));
        return y + 20;
    }

    private int bigButton(DrawContext ctx, String label, int x, int y, int w, int mx, int my, boolean enabled, Runnable action) {
        boolean hover = enabled && in(mx, my, x, y, w, 22);
        round(ctx, x, y, w, 22, 5, !enabled ? 0xFF3A3A55 : hover ? ACCENT_HOVER : ACCENT);
        ctx.drawText(textRenderer, label, x + (w - textRenderer.getWidth(label)) / 2, y + 7, enabled ? WHITE : MUTED, false);
        if (label.startsWith("Скоп") && textRenderer.getWidth(label) + 34 < w) ctx.drawText(textRenderer, "⧉", x + w - 16, y + 7, enabled ? WHITE : MUTED, false);
        if (enabled) hits.add(new Hit(x, y, w, 22, action));
        return y + 22;
    }

    private int linkButton(DrawContext ctx, String label, int y, int color, int mx, int my, Runnable action) {
        return linkButton(ctx, label, y, color, mx, my, -1, action);
    }

    private int linkButton(DrawContext ctx, String label, int y, int color, int mx, int my, int centerX, Runnable action) {
        int lw = textRenderer.getWidth(label);
        int lx = (centerX < 0 ? width / 2 : centerX) - lw / 2;
        boolean hover = in(mx, my, lx - 4, y - 2, lw + 8, 13);
        ctx.drawText(textRenderer, label, lx, y, hover ? WHITE : color, false);
        if (hover) ctx.fill(lx, y + 10, lx + lw, y + 11, color);
        hits.add(new Hit(lx - 4, y - 2, lw + 8, 13, action));
        return y + 12;
    }

    private int paragraph(DrawContext ctx, String text, int x, int y, int w, int color, boolean center) {
        for (OrderedText line : textRenderer.wrapLines(Text.literal(text), w)) {
            int lx = center ? x + (w - textRenderer.getWidth(line)) / 2 : x;
            ctx.drawText(textRenderer, line, lx, y, color, false);
            y += 10;
        }
        return y;
    }

    private void centered(DrawContext ctx, String text, int y, int color, float scale) {
        ctx.getMatrices().pushMatrix();
        ctx.getMatrices().translate(width / 2f, y);
        ctx.getMatrices().scale(scale, scale);
        ctx.drawText(textRenderer, text, -textRenderer.getWidth(text) / 2, 0, color, false);
        ctx.getMatrices().popMatrix();
    }

    private static void round(DrawContext ctx, int x, int y, int w, int h, int r, int color) {
        r = Math.min(r, Math.min(w, h) / 2);
        ctx.fill(x, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            double d = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt(r * r - d * d));
            ctx.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
            ctx.fill(x + inset, y + h - i - 1, x + w - inset, y + h - i, color);
        }
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private void copy(String key, String value) {
        if (value == null || client == null) return;
        client.keyboard.setClipboard(value);
        copied = key;
        copiedAt = System.currentTimeMillis();
    }

    private boolean copiedRecently(String key) {
        return key.equals(copied) && System.currentTimeMillis() - copiedAt < 1500;
    }

    // ----------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            for (Hit hit : List.copyOf(hits)) {
                if (hit.contains(click.x(), click.y())) {
                    hit.action().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scroll -= vertical * 16;
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (AquaSession.OPEN_KEY.matchesKey(input)) {
            close();
            return true;
        }
        return super.keyPressed(input);
    }
}

//#endif