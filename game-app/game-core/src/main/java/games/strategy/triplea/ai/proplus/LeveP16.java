package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.triplea.ai.pro.ProWarDecision;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nullable;

/**
 * Step P16: a fast Germany and no war on Russia before round 3. Two switches of the Axis (data
 * {@value #RESOURCE}, default off, not in the panel's box), on top of the commitment and the siege:
 * {@link StrategaInterruttori#GERMANIA_VELOCE} ({@link GermaniaVeloce}: a share Q of the German
 * land purchase in armour and mechanized infantry) and {@link
 * StrategaInterruttori#GUERRA_RUSSIA_R3} (no German declaration on Russia before the German turn of
 * round 3, Italy follows Germany). Both off: nothing of the step runs.
 */
public final class LeveP16 {
  private LeveP16() {}

  public static final String RESOURCE = "proplus/strategia/p16.json";

  /** Game property (per alliance) with the share Q in percent; absent = the data file's. */
  public static final String QUOTA_KEY = "Pro+ germania veloce quota: ";

  static final String TIPO_VELOCE = "p16_veloce";
  static final String TIPO_GUERRA = "p16_guerra";

  static final List<StrategaInterruttori> LEVE =
      List.of(StrategaInterruttori.GERMANIA_VELOCE, StrategaInterruttori.GUERRA_RUSSIA_R3);

  private static final AtomicLong SEQ = new AtomicLong();

  /** The data file. */
  record Config(
      Map<String, Boolean> diDefault,
      String germania,
      String italia,
      String russia,
      String regnoUnito,
      String capitaleRussa,
      String londra,
      double quota,
      String carro,
      String meccanizzata,
      int meccanizzatePerCarro,
      List<String> territoriMinaccia,
      double sogliaMinaccia,
      int dalRound) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = LeveP16.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello step P16 non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final Map<String, Boolean> def = new LinkedHashMap<>();
      v(o, "acceso_di_default")
          .getAsJsonObject()
          .entrySet()
          .forEach(e -> def.put(e.getKey(), e.getValue().getAsBoolean()));
      final JsonObject n = v(o, "nazioni").getAsJsonObject();
      final JsonObject a = v(o, "veloce").getAsJsonObject();
      final JsonObject g = v(o, "guerra").getAsJsonObject();
      final List<String> threat = new ArrayList<>();
      a.getAsJsonArray("territori_minaccia").forEach(e -> threat.add(e.getAsString()));
      return new Config(
          Map.copyOf(def),
          n.get("germania").getAsString(),
          n.get("italia").getAsString(),
          n.get("russia").getAsString(),
          n.get("regno_unito").getAsString(),
          n.get("capitale_russa").getAsString(),
          n.get("londra").getAsString(),
          a.get("quota_pct").getAsDouble(),
          a.get("carro").getAsString(),
          a.get("meccanizzata").getAsString(),
          a.get("meccanizzate_per_carro").getAsInt(),
          List.copyOf(threat),
          a.get("soglia_minaccia_pct").getAsDouble(),
          g.get("dal_round").getAsInt());
    }

    boolean diDefault(final StrategaInterruttori s) {
      return diDefault.getOrDefault(s.id(), false);
    }

    private static JsonElement v(final JsonObject o, final String key) {
      final JsonElement e = o.get(key);
      return e.isJsonObject() && e.getAsJsonObject().has("valore")
          ? e.getAsJsonObject().get("valore")
          : e;
    }
  }

  // ================================================================================== switches

  /** Switch {@code s} on for the alliance of {@code player} (any nation). */
  static boolean accesa(
      @Nullable final GameState data,
      @Nullable final GamePlayer player,
      final StrategaInterruttori s) {
    return LevePv1.accesa(data, player, s);
  }

  /** Switch {@code s} is on and {@code player} is Germany. */
  static boolean attivaGermania(
      @Nullable final GameState data,
      @Nullable final GamePlayer player,
      final StrategaInterruttori s) {
    return player != null
        && Config.get().germania().equals(player.getName())
        && accesa(data, player, s);
  }

  /** The share Q (percent) of {@code alliance}: the game property, else the data file's. */
  static double quota(final GameProperties props, final String alliance) {
    if (props.get(QUOTA_KEY + alliance) instanceof String s && !s.isBlank()) {
      try {
        final double v = Double.parseDouble(s.strip());
        if (v >= 0 && v <= 100) {
          return v;
        }
      } catch (final NumberFormatException e) {
        // the data file's value below
      }
    }
    return Config.get().quota();
  }

  /** The share Q of {@code player}'s alliance. */
  static double quota(final GameState data, final GamePlayer player) {
    return ProPlusSettings.allianceOf(data, player)
        .map(a -> quota(data.getProperties(), a))
        .orElse(Config.get().quota());
  }

  /** Writes the share of {@code alliance} (autoplay {@code --quota-veloce}); null = the file's. */
  public static void setQuota(
      final GameProperties props, final String alliance, @Nullable final Double pct) {
    if (pct == null) {
      return;
    }
    if (pct < 0 || pct > 100) {
      throw new IllegalArgumentException("Quota veloce non valida: " + pct + " (0-100)");
    }
    props.set(QUOTA_KEY + alliance, String.valueOf(pct));
  }

  // ================================================================================ pure rules

  /**
   * A (pure rule): the next fast unit is an armour when one more mechanized infantry would break
   * "at least one armour every {@code perArmour} mechanized infantry".
   */
  static boolean prossimoCarro(final int armour, final int mech, final int perArmour) {
    return perArmour * armour < mech + 1;
  }

  /** A (pure rule): the share reached (fast PUs at least Q percent of the land PUs). */
  static boolean quotaRaggiunta(final int fastPus, final int landPus, final double quota) {
    return landPus <= 0 || fastPus * 100.0 >= quota * landPus - 1e-9;
  }

  /** A (pure rule): threatened = the enemy's win at the threshold or more. */
  static boolean minacciata(final double win, final double threshold) {
    return win >= threshold;
  }

  /**
   * B (pure rule): the German declaration on Russia forbidden before round {@code from}; Italy's
   * forbidden while Germany is not at war with Russia; no ban once the rule has lapsed.
   */
  static boolean vietataPura(
      final boolean germany,
      final int round,
      final int from,
      final boolean germanyAtWar,
      final boolean lapsed) {
    if (lapsed) {
      return false;
    }
    return germany ? round < from : !germanyAtWar;
  }

  // ============================================================================ B: the war

  /**
   * B: the war decision of {@code proData}'s nation (Germany or Italy) on {@code enemy}, empty when
   * the rule says nothing (switch off, another enemy, another nation, rule not binding).
   */
  static Optional<ProWarDecision> guerra(
      final GameState data, final GamePlayer player, final GamePlayer enemy) {
    final Config c = Config.get();
    if (!c.russia().equals(enemy.getName())
        || !(c.germania().equals(player.getName()) || c.italia().equals(player.getName()))
        || !accesa(data, player, StrategaInterruttori.GUERRA_RUSSIA_R3)) {
      return Optional.empty();
    }
    final boolean germany = c.germania().equals(player.getName());
    final int round = data.getSequence().getRound();
    final GamePlayer de = data.getPlayerList().getPlayerId(c.germania());
    final boolean germanyAtWar = de != null && de.isAtWar(enemy);
    final Optional<String> lapse = decaduta(data, enemy);
    final boolean wouldForbid = vietataPura(germany, round, c.dalRound(), germanyAtWar, false);
    if (!wouldForbid) {
      return Optional.empty();
    }
    final JsonObject p = new JsonObject();
    p.addProperty("nazione", player.getName());
    p.addProperty("round", round);
    p.addProperty("germania_in_guerra", germanyAtWar);
    if (lapse.isPresent()) {
      p.addProperty("motivo", lapse.get());
      registra(data, player, TIPO_GUERRA, "P16_GUERRA_DECADUTA", "regola decaduta", p);
      return Optional.empty();
    }
    final String why =
        germany
            ? "guerra_russia_r3: vietata prima del round " + c.dalRound()
            : "guerra_russia_r3: l'Italia segue la Germania (Germania non in guerra con la Russia)";
    p.addProperty("motivo", germany ? "prima_del_round_" + c.dalRound() : "italia_segue");
    registra(data, player, TIPO_GUERRA, "P16_GUERRA_VIETATA", why, p);
    return Optional.of(new ProWarDecision(ProWarDecision.Kind.FORBIDDEN, why));
  }

  /**
   * The rule's exceptions: Russia already at war with Germany or Italy (it declared first: the Axis
   * never declares while the rule binds), or London not of the United Kingdom's alliance.
   */
  static Optional<String> decaduta(final GameState data, final GamePlayer russia) {
    final Config c = Config.get();
    for (final String n : List.of(c.germania(), c.italia())) {
      final GamePlayer p = data.getPlayerList().getPlayerId(n);
      if (p != null && p.isAtWar(russia)) {
        return Optional.of("russia_in_guerra_con_" + n);
      }
    }
    final Territory london = data.getMap().getTerritoryOrNull(c.londra());
    final GamePlayer uk = data.getPlayerList().getPlayerId(c.regnoUnito());
    if (london != null
        && uk != null
        && !london.getOwner().isNull()
        && uk.isAtWar(london.getOwner())) {
      return Optional.of("londra_caduta");
    }
    return Optional.empty();
  }

  // ================================================================================ register

  static void registra(
      final GameState data,
      final GamePlayer player,
      final String tipo,
      final String codice,
      final String frase,
      final JsonObject parametri) {
    try {
      final int round = data.getSequence().getRound();
      RegistroDecisioni.scrivi(
          data,
          RegistroDecisioni.decisione(
              "R" + round + "-" + player.getName() + "-" + tipo + "-" + SEQ.incrementAndGet(),
              round,
              player.getName(),
              tipo,
              new JsonArray(),
              codice,
              codice,
              frase,
              parametri));
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] P16, registro: " + e);
    }
  }

  /** The register rows of the step of {@code type} (tests). */
  static List<JsonObject> righe(final GameState data, final String type) {
    return LevePv1.righe(data, type);
  }

  static double r1(final double v) {
    return Math.round(v * 10) / 10.0;
  }
}
