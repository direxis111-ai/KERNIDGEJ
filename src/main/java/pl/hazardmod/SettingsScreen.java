package pl.hazardmod;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.List;
import java.util.Locale;

/** Menu pod klawiszem U: nazwa linijki kasy na scoreboardzie, czas, podatek, wyplata... */
public class SettingsScreen extends Screen {
    private final Screen parent;
    private TextFieldWidget label, seconds, tax, minPl, payCmd, regex;
    private ButtonWidget bEnabled, bAuto, bReq, bHud;
    private boolean enabled, auto, req, hud;
    private List<String> lines = List.of();

    public SettingsScreen(Screen parent) {
        super(Text.literal("Hazard - ustawienia"));
        this.parent = parent;
    }

    private static String onOff(String n, boolean b) { return n + ": " + (b ? "\u00a7aTAK" : "\u00a7cNIE"); }

    @Override
    protected void init() {
        Config c = Config.I;
        enabled = c.enabled; auto = c.autoPayout; req = c.requireScoreboard; hud = c.hud;
        int x = width / 2 - 205, w = 200, y = 44;
        label = field(x, y, w, c.scoreboardLabel, 40); y += 36;
        seconds = field(x, y, 96, String.valueOf(c.drawSeconds), 6);
        tax = field(x + 104, y, 96, String.valueOf(c.taxPercent), 6); y += 36;
        minPl = field(x, y, 96, String.valueOf(c.minPlayers), 4);
        payCmd = field(x + 104, y, 96, c.payCommand, 60); y += 36;
        regex = field(x, y, w, c.chatRegex, 300); y += 30;
        bEnabled = addDrawableChild(ButtonWidget.builder(Text.literal(onOff("Mod wlaczony", enabled)), b -> { enabled = !enabled; b.setMessage(Text.literal(onOff("Mod wlaczony", enabled))); })
                .dimensions(x, y, w, 20).build()); y += 24;
        bAuto = addDrawableChild(ButtonWidget.builder(Text.literal(onOff("Auto-wyplata", auto)), b -> { auto = !auto; b.setMessage(Text.literal(onOff("Auto-wyplata", auto))); })
                .dimensions(x, y, w, 20).build()); y += 24;
        bReq = addDrawableChild(ButtonWidget.builder(Text.literal(onOff("Weryfikuj scoreboardem", req)), b -> { req = !req; b.setMessage(Text.literal(onOff("Weryfikuj scoreboardem", req))); })
                .dimensions(x, y, w, 20).build()); y += 24;
        bHud = addDrawableChild(ButtonWidget.builder(Text.literal(onOff("Pasek HUD", hud)), b -> { hud = !hud; b.setMessage(Text.literal(onOff("Pasek HUD", hud))); })
                .dimensions(x, y, w, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Zapisz"), b -> { save(); close(); })
                .dimensions(width / 2 - 105, height - 28, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Wymus losowanie"), b -> { save(); Game.forceDraw(client); close(); })
                .dimensions(width / 2 + 5, height - 28, 100, 20).build());

        // prawa strona: linijki scoreboarda - klik ustawia nazwe
        lines = Game.sidebarLines(client);
        int rx = width / 2 + 15, ry = 66;
        for (int i = 0; i < lines.size() && i < 12; i++) {
            final String line = lines.get(i);
            String shown = line.length() > 30 ? line.substring(0, 30) : line;
            addDrawableChild(ButtonWidget.builder(Text.literal(shown), b -> label.setText(labelFromLine(line)))
                    .dimensions(rx, ry + i * 22, 190, 20).build());
        }
    }

    private static String labelFromLine(String line) {
        String s = line.replaceAll("[\\s:>\u00bb|$0-9.,]+[kKmMbB]?\\s*\\$?\\s*$", "").trim();
        return s.isEmpty() ? line : s;
    }

    private TextFieldWidget field(int x, int y, int w, String val, int max) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, w, 18, Text.literal(""));
        f.setMaxLength(max);
        f.setText(val);
        addDrawableChild(f);
        return f;
    }

    private void save() {
        Config c = Config.I;
        c.scoreboardLabel = label.getText().trim();
        try { c.drawSeconds = Math.max(10, Math.min(86400, Integer.parseInt(seconds.getText().trim()))); } catch (Exception ignored) { }
        try { c.taxPercent = Math.max(0, Math.min(95, Double.parseDouble(tax.getText().trim().replace(',', '.')))); } catch (Exception ignored) { }
        try { c.minPlayers = Math.max(1, Integer.parseInt(minPl.getText().trim())); } catch (Exception ignored) { }
        if (!payCmd.getText().isBlank()) c.payCommand = payCmd.getText().trim();
        if (!regex.getText().isBlank()) c.chatRegex = regex.getText();
        c.enabled = enabled; c.autoPayout = auto; c.requireScoreboard = req; c.hud = hud;
        Config.save();
        if (Game.phase == Game.Phase.IDLE) Game.resetTimer();
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int x = width / 2 - 205;
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("\u00a76\u00a7lHAZARD - ustawienia"), width / 2, 12, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Nazwa linijki z kasa na scoreboardzie (kliknij linijke po prawej):"), x, 32, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Czas losowania (s)      Podatek (%)"), x, 68, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Min. graczy             Komenda wyplaty"), x, 104, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Wzor wiadomosci o przelewie (1=kwota, 2=nick):"), x, 140, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("\u00a7eLinijki scoreboarda:"), width / 2 + 15, 50, 0xFFFFFFFF);
        if (lines.isEmpty())
            ctx.drawTextWithShadow(textRenderer, Text.literal("\u00a7cBrak scoreboarda (wejdz na serwer)"), width / 2 + 15, 70, 0xFFFFFFFF);
        Double b = Game.lastBalance;
        ctx.drawTextWithShadow(textRenderer, Text.literal(b == null ? "\u00a7cSaldo: nie wykryto" : "\u00a7aSaldo wykryte: " + Util.fmt(b) + "$"),
                width / 2 + 15, height - 50, 0xFFFFFFFF);
    }

    @Override
    public void close() { client.setScreen(parent); }
}
