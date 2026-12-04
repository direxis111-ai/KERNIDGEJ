package pl.hazardmod;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.scoreboard.*;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;

/** Cala logika: wykrywanie wplat, pula, losowanie, animacja kola, wyplata. */
public final class Game {
    private Game() { }

    public enum Phase { IDLE, SPINNING, RESULT }

    public static final int N = 24; // liczba segmentow kola
    public static final double SLOT = Math.PI * 2 / N;

    public static final LinkedHashMap<String, Double> entries = new LinkedHashMap<>();
    private static final LinkedHashMap<String, Double> queued = new LinkedHashMap<>();
    private static final List<Pending> pending = new ArrayList<>();
    private static final List<double[]> confirmedRecent = new ArrayList<>(); // {tick, kwota}
    private static final ArrayDeque<double[]> history = new ArrayDeque<>();  // {tick, saldo}
    private static final Random rnd = new Random();

    public static Phase phase = Phase.IDLE;
    public static long nextDrawMs;
    public static double angle = 0;
    public static Double lastBalance = null;

    // losowanie
    public static Map<String, Double> snapshot = new LinkedHashMap<>();
    public static String[] spinRing;
    public static String winner;
    public static double prize, snapshotTotal;
    public static long resultStartMs;
    public static long lastWinMs = 0;
    public static String lastBanner = "";
    private static long spinStartMs, spinDurMs, resultUntilMs;
    private static double spinFrom, spinTo;
    private static int lastPointerIdx = -1;
    private static long tick = 0;
    private static boolean warnedNoBoard = false;

    static class Pending { String name; double amount; long expireTick; }

    // ===== start =====
    public static void init() {
        Config.load();
        loadState();
        resetTimer();
    }

    public static void resetTimer() { nextDrawMs = System.currentTimeMillis() + Math.max(10, Config.I.drawSeconds) * 1000L; }

    // ===== zapis puli =====
    private static Path stateFile() { return FabricLoader.getInstance().getConfigDir().resolve("hazardmod-state.json"); }
    private static void saveState() {
        try { Files.writeString(stateFile(), new Gson().toJson(entries)); } catch (Exception ignored) { }
    }
    private static void loadState() {
        try {
            if (!Files.exists(stateFile())) return;
            Map<String, Double> m = new Gson().fromJson(Files.readString(stateFile()), new TypeToken<LinkedHashMap<String, Double>>() { }.getType());
            if (m != null) entries.putAll(m);
        } catch (Exception ignored) { }
    }

    // ===== scoreboard =====
    public static List<String> sidebarLines(MinecraftClient mc) {
        List<String> out = new ArrayList<>();
        if (mc.world == null) return out;
        Scoreboard sb = mc.world.getScoreboard();
        ScoreboardObjective obj = sb.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        if (obj == null) return out;
        for (ScoreboardEntry e : sb.getScoreboardEntries(obj)) {
            Team team = sb.getScoreHolderTeam(e.owner());
            String line = Team.decorateName(team, e.name()).getString();
            line = Util.strip(line).trim();
            if (!line.isEmpty()) out.add(line);
        }
        return out;
    }

    /** Czyta saldo z linijki scoreboarda zawierajacej etykiete. null = nie widac. */
    public static Double readBalance(MinecraftClient mc) {
        if (mc.world == null) return null;
        String label = Config.I.scoreboardLabel == null ? "" : Config.I.scoreboardLabel.trim().toLowerCase(Locale.ROOT);
        if (label.isEmpty()) return null;
        Scoreboard sb = mc.world.getScoreboard();
        ScoreboardObjective obj = sb.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        if (obj == null) return null;
        for (ScoreboardEntry e : sb.getScoreboardEntries(obj)) {
            Team team = sb.getScoreHolderTeam(e.owner());
            String line = Util.strip(Team.decorateName(team, e.name()).getString()).trim();
            int idx = line.toLowerCase(Locale.ROOT).indexOf(label);
            if (idx < 0) continue;
            String rest = line.substring(idx + label.length());
            Matcher m = java.util.regex.Pattern.compile("[0-9][0-9.,\\s]*[kKmMbB]?").matcher(rest);
            if (m.find()) {
                double v = Util.parseMoney(m.group());
                if (!Double.isNaN(v)) return v;
            }
            return (double) e.value();
        }
        return null;
    }

    // ===== tick (20x/s) =====
    public static void onTick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null) return;
        tick++;
        Double bal = readBalance(mc);
        lastBalance = bal;
        if (bal != null) {
            history.addLast(new double[]{tick, bal});
            while (!history.isEmpty() && tick - history.peekFirst()[0] > 100) history.removeFirst();
            warnedNoBoard = false;
        }
        confirmedRecent.removeIf(c -> tick - c[0] > 100);
        evaluatePending(mc);
        if (!Config.I.enabled) return;
        long now = System.currentTimeMillis();
        if (phase == Phase.IDLE) {
            angle += 0.004;
            if (now >= nextDrawMs) {
                if (entries.isEmpty()) resetTimer();
                else if (entries.size() < Config.I.minPlayers) {
                    chat(mc, "&6[Hazard] &eZa malo graczy w puli (" + entries.size() + "/" + Config.I.minPlayers + "), losowanie przesuniete.");
                    resetTimer();
                } else startSpin(mc);
            }
        } else updateSpin(mc);
    }

    // ===== wiadomosc z czatu =====
    public static void onChat(MinecraftClient mc, String raw) {
        if (!Config.I.enabled) return;
        String text = Util.strip(raw);
        Matcher m = Config.I.pattern().matcher(text);
        if (!m.find() || m.groupCount() < 2) return;
        double amount = Util.parseMoney(m.group(1));
        String payer = m.group(2);
        if (Double.isNaN(amount) || amount <= 0) return;
        Pending p = new Pending();
        p.name = payer; p.amount = amount; p.expireTick = tick + 160;
        pending.add(p);
        evaluatePending(mc);
    }

    private static void evaluatePending(MinecraftClient mc) {
        if (pending.isEmpty()) return;
        Iterator<Pending> it = pending.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            boolean ok;
            if (!Config.I.requireScoreboard) ok = true;
            else if (lastBalance == null || history.isEmpty()) ok = false;
            else {
                double oldest = history.peekFirst()[1];
                double delta = lastBalance - oldest;
                for (double[] c : confirmedRecent) delta -= c[1];
                ok = delta >= p.amount - 0.011;
            }
            if (ok) { it.remove(); confirm(mc, p.name, p.amount); }
            else if (tick > p.expireTick) {
                it.remove();
                if (lastBalance == null && !warnedNoBoard) {
                    warnedNoBoard = true;
                    chat(mc, "&c[Hazard] Nie widze Twojej kasy na scoreboardzie - wcisnij U i ustaw nazwe linijki.");
                } else {
                    chat(mc, "&c[Hazard] Wiadomosc o przelewie od " + p.name + " nie pokrywa sie z saldem na scoreboardzie - pomijam.");
                }
            }
        }
    }

    private static void confirm(MinecraftClient mc, String name, double amount) {
        confirmedRecent.add(new double[]{tick, amount});
        if (phase == Phase.SPINNING) queued.merge(name, amount, Double::sum);
        else entries.merge(name, amount, Double::sum);
        saveState();
        Map<String, Double> cur = phase == Phase.SPINNING ? queued : entries;
        double total = 0; for (double v : cur.values()) total += v;
        double chance = total <= 0 ? 0 : cur.get(name) / total * 100.0;
        double pr = total * (100 - Config.I.taxPercent) / 100.0;
        chat(mc, "&8&m                                        ");
        chat(mc, "  &6&l\u2605 HAZARD &8\u00bb &e" + name + " &7wplaca &a+" + Util.fmt(amount) + "$");
        chat(mc, "  &7Jego szansa: &a" + Util.pct(chance) + "% &8| &7Wklad: &e" + Util.fmt(cur.get(name)) + "$");
        chat(mc, "  &7Pula: &6" + Util.fmt(total) + "$ &8(&7wygrana: &a" + Util.fmt(pr) + "$&8)");
        chat(mc, "&8&m                                        ");
        mc.inGameHud.setTitleTicks(3, 35, 8);
        mc.inGameHud.setTitle(Text.literal("\u00a7a\u00a7l+" + Util.fmt(amount) + "$"));
        mc.inGameHud.setSubtitle(Text.literal("\u00a77" + name + " \u00a78| \u00a7eszansa " + Util.pct(chance) + "%"));
        snd(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.3f);
        snd(SoundEvents.BLOCK_NOTE_BLOCK_BELL, 1.6f);
    }

    // ===== losowanie =====
    private static void startSpin(MinecraftClient mc) {
        snapshot = new LinkedHashMap<>(entries);
        double total = 0; for (double v : snapshot.values()) total += v;
        snapshotTotal = total;
        double r = rnd.nextDouble() * total, acc = 0;
        winner = null;
        for (Map.Entry<String, Double> e : snapshot.entrySet()) {
            acc += e.getValue();
            if (r < acc) { winner = e.getKey(); break; }
        }
        if (winner == null) winner = snapshot.keySet().iterator().next();
        prize = Math.floor(total * (100 - Config.I.taxPercent) / 100.0 * 100.0) / 100.0;
        spinRing = buildRing(snapshot, winner);
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < N; i++) if (winner.equals(spinRing[i])) idx.add(i);
        int target = idx.get(rnd.nextInt(idx.size()));
        double off = (rnd.nextDouble() - 0.5) * SLOT * 0.7;
        double from = ((angle % (Math.PI * 2)) + Math.PI * 2) % (Math.PI * 2);
        double base = from + Math.PI * 2 * 4;
        double want = ((-(target * SLOT + off)) % (Math.PI * 2) + Math.PI * 2) % (Math.PI * 2);
        double add = ((want - base) % (Math.PI * 2) + Math.PI * 2) % (Math.PI * 2);
        spinFrom = from; spinTo = base + add;
        angle = from;
        spinStartMs = System.currentTimeMillis();
        spinDurMs = Math.max(4, Config.I.spinSeconds) * 1000L;
        lastPointerIdx = -1;
        phase = Phase.SPINNING;
        chat(mc, "&6[Hazard] &eStart losowania! Pula: &a" + Util.fmt(total) + "$ &8| &7graczy: &b" + snapshot.size());
        mc.inGameHud.setTitleTicks(5, 40, 10);
        mc.inGameHud.setTitle(Text.literal("\u00a76\u00a7lLOSOWANIE!"));
        mc.inGameHud.setSubtitle(Text.literal("\u00a77Pula: \u00a7a" + Util.fmt(total) + "$"));
        snd(SoundEvents.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.8f);
        // kolo otwiera sie samo
        if (mc.currentScreen == null) mc.setScreen(new WheelScreen());
    }

    /** Wolane z ticku i z kazdej klatki ekranu - animacja zalezy od czasu, nie od klatek. */
    public static void updateSpin(MinecraftClient mc) {
        long now = System.currentTimeMillis();
        if (phase == Phase.SPINNING) {
            double p = Math.min(1.0, (now - spinStartMs) / (double) spinDurMs);
            double ease = 1.0 - Math.pow(1.0 - p, 4.0);
            angle = spinFrom + (spinTo - spinFrom) * ease;
            int idx = pointerIndex();
            if (idx != lastPointerIdx) {
                lastPointerIdx = idx;
                snd(SoundEvents.BLOCK_NOTE_BLOCK_HAT, 0.7f + (float) p * 1.2f);
            }
            if (p >= 1.0) finishSpin(mc);
        } else if (phase == Phase.RESULT && now >= resultUntilMs) {
            phase = Phase.IDLE;
            spinRing = null;
            resetTimer();
        }
    }

    public static int pointerIndex() {
        return Math.floorMod((int) Math.round(-angle / SLOT), N);
    }

    private static void finishSpin(MinecraftClient mc) {
        phase = Phase.RESULT;
        resultStartMs = System.currentTimeMillis();
        resultUntilMs = resultStartMs + 8000;
        lastWinMs = resultStartMs;
        lastBanner = winner + " wygrywa " + Util.fmt(prize) + "$";
        entries.clear();
        entries.putAll(queued);
        queued.clear();
        saveState();
        double chance = snapshotTotal <= 0 ? 0 : snapshot.get(winner) / snapshotTotal * 100.0;
        chat(mc, "&6[Hazard] &eGracz &a" + winner + " &ewygrywa &a" + Util.fmt(prize) + "$ &e(szansa " + Util.pct(chance)
                + "%, pula " + Util.fmt(snapshotTotal) + "$)");
        mc.inGameHud.setTitleTicks(5, 80, 20);
        mc.inGameHud.setTitle(Text.literal("\u00a76\u00a7l\u2605 " + winner + " \u2605"));
        mc.inGameHud.setSubtitle(Text.literal("\u00a7awygrywa " + Util.fmt(prize) + "$"));
        snd(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f);
        snd(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0f);
        payout(mc);
    }

    private static void payout(MinecraftClient mc) {
        if (!Config.I.autoPayout || prize <= 0 || mc.player == null) return;
        if (winner.equalsIgnoreCase(mc.player.getName().getString())) {
            chat(mc, "&6[Hazard] &eWygral wlasciciel kasyna - wyplata niepotrzebna.");
            return;
        }
        if (lastBalance != null && lastBalance < prize - 0.001) {
            chat(mc, "&c[Hazard] Masz za malo kasy (" + Util.fmt(lastBalance) + "$) na wyplate " + Util.fmt(prize) + "$ dla " + winner + "! Wyplac recznie.");
            return;
        }
        String cmd = Config.I.payCommand.replace("{gracz}", winner).replace("{kwota}", String.format(Locale.ROOT, "%.2f", prize));
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        final String fc = cmd;
        mc.execute(() -> { if (mc.getNetworkHandler() != null) mc.getNetworkHandler().sendChatCommand(fc); });
        chat(mc, "&6[Hazard] &7Wyplacam: &f/" + fc);
    }

    public static void forceDraw(MinecraftClient mc) {
        if (phase == Phase.IDLE && !entries.isEmpty()) startSpin(mc);
    }

    // ===== uklad kola: N segmentow, ilosc ~ szansa =====
    public static String[] buildRing(Map<String, Double> m, String mustContain) {
        List<String> names = new ArrayList<>(m.keySet());
        names.sort((a, b) -> Double.compare(m.get(b), m.get(a)));
        if (names.size() > N) {
            names = new ArrayList<>(names.subList(0, N));
            if (mustContain != null && !names.contains(mustContain)) names.set(N - 1, mustContain);
        }
        int n = names.size();
        double total = 0; for (String s : names) total += m.get(s);
        int[] seg = new int[n]; double[] ideal = new double[n]; int sum = 0;
        for (int i = 0; i < n; i++) {
            ideal[i] = m.get(names.get(i)) / total * N;
            seg[i] = Math.max(1, (int) Math.floor(ideal[i]));
            sum += seg[i];
        }
        while (sum > N) {
            int best = -1; double bd = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) if (seg[i] > 1 && ideal[i] - seg[i] < bd) { bd = ideal[i] - seg[i]; best = i; }
            if (best < 0) break;
            seg[best]--; sum--;
        }
        while (sum < N) {
            int best = 0; double bd = -Double.MAX_VALUE;
            for (int i = 0; i < n; i++) if (ideal[i] - seg[i] > bd) { bd = ideal[i] - seg[i]; best = i; }
            seg[best]++; sum++;
        }
        List<String> flat = new ArrayList<>();
        for (int i = 0; i < n; i++) for (int k = 0; k < seg[i]; k++) flat.add(names.get(i));
        long seed = 17;
        for (String s : names) seed = seed * 31 + s.hashCode();
        Collections.shuffle(flat, new Random(seed));
        for (int pass = 0; pass < 3; pass++)
            for (int i = 0; i < N; i++) {
                int j = (i + 1) % N;
                if (flat.get(i).equals(flat.get(j))) {
                    for (int k = 0; k < N; k++) {
                        if (!flat.get(k).equals(flat.get(i)) && !flat.get(k).equals(flat.get((j + 1) % N))
                                && !flat.get((k + 1) % N).equals(flat.get(i)) && !flat.get((k + N - 1) % N).equals(flat.get(i))) {
                            Collections.swap(flat, j, k);
                            break;
                        }
                    }
                }
            }
        return flat.toArray(new String[0]);
    }

    /** Co rysuje ekran: zamrozony uklad podczas losowania, w przeciwnym razie biezaca pula. */
    public static String[] displayRing() {
        if ((phase == Phase.SPINNING || phase == Phase.RESULT) && spinRing != null) return spinRing;
        if (entries.isEmpty()) return null;
        return buildRing(entries, null);
    }

    public static Map<String, Double> displayMap() {
        return (phase == Phase.SPINNING || phase == Phase.RESULT) && spinRing != null ? snapshot : entries;
    }

    // ===== pomocnicze =====
    public static void chat(MinecraftClient mc, String s) {
        if (mc.player != null) mc.player.sendMessage(Text.literal(s.replace('&', '\u00a7')), false);
    }

    public static void snd(SoundEvent e, float pitch) {
        MinecraftClient mc = MinecraftClient.getInstance();
        mc.getSoundManager().play(PositionedSoundInstance.master(e, pitch, 0.8f));
    }

    public static void snd(RegistryEntry<SoundEvent> e, float pitch) { snd(e.value(), pitch); }
}
