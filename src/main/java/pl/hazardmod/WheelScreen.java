package pl.hazardmod;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

import java.util.*;

/** Koło fortuny: obracający się pierścień z głowami graczy, szanse, pula i czas. */
public class WheelScreen extends Screen {
    private static final Map<String, Identifier> SKINS = new HashMap<>();
    private static final Identifier STEVE = Identifier.ofVanilla("textures/entity/player/wide/steve.png");
    private static final int[] PALETTE = {0xFFE74C3C, 0xFF3498DB, 0xFF2ECC71, 0xFFF1C40F, 0xFF9B59B6, 0xFFE67E22,
            0xFF1ABC9C, 0xFFFF6FB5, 0xFF95A5A6, 0xFF16A085, 0xFFC0392B, 0xFF8E44AD};

    private static class Confetti { float x, y, vx, vy; int color; float life; }
    private final List<Confetti> confetti = new ArrayList<>();
    private long lastFrame = System.currentTimeMillis();
    private long confettiFor = 0;

    public WheelScreen() { super(Text.literal("Hazard")); }

    @Override
    protected void init() {
        addDrawableChild(ButtonWidget.builder(Text.literal("Ustawienia (U)"), b -> client.setScreen(new SettingsScreen(this)))
                .dimensions(width / 2 - 105, height - 28, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Zamknij"), b -> close())
                .dimensions(width / 2 + 5, height - 28, 100, 20).build());
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (HazardClient.openKey.matchesKey(keyCode, scanCode)) { close(); return true; }
        if (HazardClient.settingsKey.matchesKey(keyCode, scanCode)) { client.setScreen(new SettingsScreen(this)); return true; }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static int color(String name) { return PALETTE[Math.floorMod(name.hashCode(), PALETTE.length)]; }

    private static int rainbow(float speed, float offset) {
        float h = ((System.currentTimeMillis() * speed) / 1000f + offset) % 1f;
        return 0xFF000000 | MathHelper.hsvToRgb(h, 0.75f, 1f);
    }

    private void head(DrawContext ctx, String name, int x, int y, int size) {
        Identifier id = SKINS.get(name);
        PlayerListEntry e = client.getNetworkHandler() == null ? null : client.getNetworkHandler().getPlayerListEntry(name);
        if (e != null) { id = e.getSkinTextures().texture(); SKINS.put(name, id); }
        if (id == null) id = STEVE;
        ctx.drawTexture(RenderLayer::getGuiTextured, id, x, y, 8f, 8f, size, size, 8, 8, 64, 64);
        ctx.drawTexture(RenderLayer::getGuiTextured, id, x, y, 40f, 8f, size, size, 8, 8, 64, 64);
    }

    private void bigText(DrawContext ctx, String s, int cx, int y, float scale, int color) {
        TextRenderer tr = textRenderer;
        ctx.getMatrices().push();
        ctx.getMatrices().translate(cx, y, 0);
        ctx.getMatrices().scale(scale, scale, 1f);
        ctx.drawTextWithShadow(tr, s, -tr.getWidth(s) / 2, 0, color);
        ctx.getMatrices().pop();
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        MinecraftClient mc = client;
        Game.updateSpin(mc);
        super.render(ctx, mouseX, mouseY, delta);

        long now = System.currentTimeMillis();
        float dt = Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        boolean spin = Game.phase == Game.Phase.SPINNING;
        boolean result = Game.phase == Game.Phase.RESULT;

        Map<String, Double> map = Game.displayMap();
        double total = 0; for (double v : map.values()) total += v;
        double prizeNow = total * (100 - Config.I.taxPercent) / 100.0;
        long left = Math.max(0, (Game.nextDrawMs - now + 999) / 1000);

        // tytul
        bigText(ctx, "\u2605 KOLO FORTUNY \u2605", width / 2, 8, 2.0f, rainbow(spin ? 1.5f : 0.4f, 0));

        int cx = (int) (width * 0.36), cy = height / 2 + 6;
        int R = Math.min((int) (height * 0.34), 120);
        int cell = Math.max(16, Math.min(26, R / 4));

        // swiecace kropki wokol kola
        int dots = 72;
        for (int i = 0; i < dots; i++) {
            double a = i * Math.PI * 2 / dots;
            float speed = spin ? 2.2f : 0.3f;
            int col = rainbow(speed, i / (float) dots);
            int r1 = R + cell / 2 + 8, r2 = R - cell / 2 - 8;
            boolean on = !spin && !result || ((i + now / (spin ? 60 : 140)) % 2 == 0);
            if (on) {
                ctx.fill(cx + (int) (r1 * Math.sin(a)) - 1, cy - (int) (r1 * Math.cos(a)) - 1, cx + (int) (r1 * Math.sin(a)) + 2, cy - (int) (r1 * Math.cos(a)) + 2, col);
                ctx.fill(cx + (int) (r2 * Math.sin(a)) - 1, cy - (int) (r2 * Math.cos(a)) - 1, cx + (int) (r2 * Math.sin(a)) + 1, cy - (int) (r2 * Math.cos(a)) + 1, col);
            }
        }

        String[] ring = Game.displayRing();
        int ptr = Game.pointerIndex();
        if (ring == null) {
            for (int i = 0; i < Game.N; i++) {
                double a = i * Game.SLOT + Game.angle;
                int x = cx + (int) (R * Math.sin(a)), y = cy - (int) (R * Math.cos(a));
                ctx.fill(x - cell / 2, y - cell / 2, x + cell / 2, y + cell / 2, 0x55444444);
            }
            bigText(ctx, "Brak graczy", cx, cy - 12, 1.4f, 0xFFAAAAAA);
            ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("Wyslij komus komende /pay - kasa wpada do puli"), cx, cy + 6, 0xFF888888);
        } else {
            for (int i = 0; i < Game.N; i++) {
                double a = i * Game.SLOT + Game.angle;
                int x = cx + (int) (R * Math.sin(a)), y = cy - (int) (R * Math.cos(a));
                String nm = ring[i];
                boolean hl = (spin || result) && i == ptr;
                boolean win = result && nm.equals(Game.winner) && (now / 180) % 2 == 0;
                int half = cell / 2;
                int bc = color(nm);
                if (hl || win) {
                    int g = rainbow(3f, i / 24f);
                    ctx.fill(x - half - 4, y - half - 4, x + half + 4, y + half + 4, g);
                }
                ctx.fill(x - half - 2, y - half - 2, x + half + 2, y + half + 2, bc);
                head(ctx, nm, x - half, y - half, cell);
            }
            // srodek: aktualna glowa pod wskaznikiem
            String cur = (spin || result) ? ring[ptr] : null;
            if (cur != null) {
                int s = 40;
                ctx.fill(cx - s / 2 - 3, cy - s / 2 - 3, cx + s / 2 + 3, cy + s / 2 + 3, rainbow(2f, 0.3f));
                head(ctx, cur, cx - s / 2, cy - s / 2, s);
                ctx.drawCenteredTextWithShadow(textRenderer, Text.literal(cur), cx, cy + s / 2 + 6, 0xFFFFFFFF);
            } else {
                bigText(ctx, Util.fmt(total) + "$", cx, cy - 10, 1.8f, 0xFF55FF55);
                ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("PULA"), cx, cy + 8, 0xFFFFD700);
            }
        }

        // wskaznik (trojkat) u gory
        int py = cy - R - cell / 2 - 26;
        int pulse = (int) (Math.sin(now / 120.0) * 2);
        for (int i = 0; i < 12; i++)
            ctx.fill(cx - (12 - i), py + i * 2 + pulse, cx + (12 - i) + 1, py + i * 2 + 2 + pulse, 0xFFFFD700);

        // pasek czasu
        int bw = 220, bx = cx - bw / 2, by = cy + R + cell / 2 + 16;
        ctx.fill(bx - 1, by - 1, bx + bw + 1, by + 11, 0xFF000000);
        double frac = spin || result ? 1.0 : Math.max(0, Math.min(1, left / (double) Math.max(10, Config.I.drawSeconds)));
        ctx.fill(bx, by, bx + (int) (bw * frac), by + 10, rainbow(0.5f, 0.0f));
        String tt = spin ? "LOSOWANIE TRWA..." : result ? "WYNIK" : "Losowanie za " + Util.time(left);
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal(tt), cx, by + 1, 0xFF000000);
        ctx.drawCenteredTextWithShadow(textRenderer,
                Text.literal("Do wygrania: " + Util.fmt(prizeNow) + "$   |   Podatek: " + Util.pct(Config.I.taxPercent) + "%"),
                cx, by + 16, 0xFFFFD700);

        // prawy panel: szanse
        int px = (int) (width * 0.66), pw = (int) (width * 0.31);
        ctx.fill(px - 6, 44, px + pw + 6, height - 40, 0x90000000);
        ctx.drawTextWithShadow(textRenderer, Text.literal("\u00a76\u00a7lSzanse graczy"), px, 50, 0xFFFFFFFF);
        List<Map.Entry<String, Double>> sorted = new ArrayList<>(map.entrySet());
        sorted.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        int rows = Math.max(1, (height - 40 - 72) / 22);
        for (int i = 0; i < sorted.size() && i < rows; i++) {
            Map.Entry<String, Double> e = sorted.get(i);
            int y = 66 + i * 22;
            double ch = total <= 0 ? 0 : e.getValue() / total * 100.0;
            boolean w = result && e.getKey().equals(Game.winner);
            ctx.fill(px, y, px + pw, y + 20, w ? 0x80FFD700 : 0x40FFFFFF);
            head(ctx, e.getKey(), px + 2, y + 2, 16);
            ctx.drawTextWithShadow(textRenderer, e.getKey(), px + 22, y + 2, 0xFFFFFFFF);
            ctx.drawTextWithShadow(textRenderer, Util.fmt(e.getValue()) + "$", px + 22, y + 11, 0xFFAAAAAA);
            String cs = Util.pct(ch) + "%";
            ctx.drawTextWithShadow(textRenderer, cs, px + pw - textRenderer.getWidth(cs) - 3, y + 2, 0xFF55FF55);
            ctx.fill(px + pw - 62, y + 14, px + pw - 62 + (int) (58 * ch / 100.0), y + 17, color(e.getKey()));
        }
        if (sorted.size() > rows)
            ctx.drawTextWithShadow(textRenderer, Text.literal("... i " + (sorted.size() - rows) + " wiecej"), px, 66 + rows * 22 + 2, 0xFF888888);
        Double bal = Game.lastBalance;
        ctx.drawTextWithShadow(textRenderer,
                Text.literal(bal == null ? "\u00a7cScoreboard: nie widze linijki \"" + Config.I.scoreboardLabel + "\" (U)"
                        : "\u00a77Twoje saldo: \u00a7a" + Util.fmt(bal) + "$"), px, height - 54, 0xFFFFFFFF);

        // konfetti po wygranej
        if (result && confettiFor != Game.lastWinMs) {
            confettiFor = Game.lastWinMs;
            for (int i = 0; i < 260; i++) {
                Confetti c = new Confetti();
                c.x = cx + (float) ((Math.random() - 0.5) * 60);
                c.y = cy;
                double a = Math.random() * Math.PI * 2, sp = 80 + Math.random() * 380;
                c.vx = (float) (Math.cos(a) * sp);
                c.vy = (float) (Math.sin(a) * sp - 140);
                c.color = rainbow(1f, (float) Math.random());
                c.life = 2.5f + (float) Math.random() * 2.5f;
                confetti.add(c);
            }
            Game.snd(net.minecraft.sound.SoundEvents.ENTITY_FIREWORK_ROCKET_BLAST, 1.0f);
        }
        if (result) {
            String b = "\u2605 " + Game.lastBanner + " \u2605";
            bigText(ctx, b, cx, 34, 1.6f, rainbow(3f, 0));
            if (Math.random() < 0.05) {
                for (int i = 0; i < 40; i++) {
                    Confetti c = new Confetti();
                    c.x = (float) (Math.random() * width); c.y = -5;
                    c.vx = (float) ((Math.random() - 0.5) * 60); c.vy = (float) (Math.random() * 90);
                    c.color = rainbow(1f, (float) Math.random());
                    c.life = 3f;
                    confetti.add(c);
                }
            }
        }
        Iterator<Confetti> it = confetti.iterator();
        while (it.hasNext()) {
            Confetti c = it.next();
            c.life -= dt;
            if (c.life <= 0) { it.remove(); continue; }
            c.vy += 420f * dt; c.vx *= 0.995f;
            c.x += c.vx * dt; c.y += c.vy * dt;
            ctx.fill((int) c.x, (int) c.y, (int) c.x + 3, (int) c.y + 3, c.color);
        }
    }
}
