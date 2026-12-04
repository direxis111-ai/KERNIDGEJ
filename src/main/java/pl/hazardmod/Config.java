package pl.hazardmod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Ustawienia moda (plik config/hazardmod.json). Zmieniasz je w grze: klawisz U. */
public class Config {
    public boolean enabled = true;
    /** Fragment tekstu linijki ze scoreboarda, w ktorej jest Twoja kasa, np. "Kasa" albo "Saldo". */
    public String scoreboardLabel = "Kasa";
    /** Wzor wiadomosci o przelewie: grupa 1 = kwota, grupa 2 = nick. */
    public String chatRegex = "Otrzymano\\s+\\$?\\s*([0-9][0-9.,\\s]*[kKmMbB]?)\\s*\\$?\\s+od\\s+([A-Za-z0-9_]{3,16})";
    public int drawSeconds = 60;
    public double taxPercent = 10;
    public int minPlayers = 1;
    public boolean autoPayout = true;
    public String payCommand = "pay {gracz} {kwota}";
    /** Zalicza wplate tylko, gdy saldo na scoreboardzie faktycznie wzroslo o ta kwote. */
    public boolean requireScoreboard = true;
    public boolean hud = true;
    public int spinSeconds = 9;

    public static Config I = new Config();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path path() { return FabricLoader.getInstance().getConfigDir().resolve("hazardmod.json"); }

    public static void load() {
        try {
            if (Files.exists(path())) {
                Config c = GSON.fromJson(Files.readString(path()), Config.class);
                if (c != null) I = c;
            }
        } catch (Exception e) { I = new Config(); }
        save();
    }

    public static void save() {
        try { Files.writeString(path(), GSON.toJson(I)); } catch (Exception ignored) { }
    }

    public Pattern pattern() {
        try { return Pattern.compile(chatRegex, Pattern.CASE_INSENSITIVE); }
        catch (Exception e) { return Pattern.compile(new Config().chatRegex, Pattern.CASE_INSENSITIVE); }
    }
}
