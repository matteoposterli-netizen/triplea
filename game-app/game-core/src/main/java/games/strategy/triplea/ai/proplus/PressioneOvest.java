package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.delegate.Matches;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * Step PRESSIONE A OVEST (20/12): two switches of the Allies, off by default and in no box.
 *
 * <ul>
 *   <li>{@code rete_pesata} (with {@code rete_sbarchi}): the important targets weigh differently
 *       ({@code pesi}, the others {@code peso_altri}) and the network value of a minor territory
 *       decays with the land distance from them ({@code decadimento}^(d-1) up to {@code
 *       distanza_massima}) instead of vanishing beyond 2 steps; after the longest wait the force
 *       lands only on important targets or territories with weighted network value, chosen by
 *       exchange + weighted network value.
 *   <li>{@code minaccia_ovest} (with {@code sbarco_concentrato}): from the nation's first round the
 *       shuttle of the chain loads the empty transports with the troops idle at the ports, and the
 *       gathering of {@link SbarcoConcentrato} takes them toward the zones of highest value (no
 *       fixed base); the USA buy no new transport while at least {@code max_trasporti_vuoti} of
 *       their empty transports lie next to their own factories (the PUs stay with Hard).
 * </ul>
 *
 * No territory name in the code (only in the data file).
 */
public final class PressioneOvest {
  private PressioneOvest() {}

  public static final String RESOURCE = "proplus/strategia/pressione-ovest.json";
  static final String TIPO = "minaccia_ovest";

  record Config(
      List<String> nazioni,
      Map<String, Double> pesi,
      double pesoAltri,
      double decadimento,
      int distanzaMassima,
      int maxTrasportiVuoti,
      Map<String, Integer> primoRound) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = PressioneOvest.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello step PRESSIONE A OVEST non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final List<String> nations = new ArrayList<>();
      v(o, "nazioni").getAsJsonArray().forEach(e -> nations.add(e.getAsString()));
      final Map<String, Double> weights = new LinkedHashMap<>();
      v(o, "pesi")
          .getAsJsonObject()
          .entrySet()
          .forEach(e -> weights.put(e.getKey(), e.getValue().getAsDouble()));
      final JsonObject p = o.getAsJsonObject("parametri");
      final Map<String, Integer> first = new LinkedHashMap<>();
      v(p, "primo_round")
          .getAsJsonObject()
          .entrySet()
          .forEach(e -> first.put(e.getKey(), e.getValue().getAsInt()));
      return new Config(
          List.copyOf(nations),
          Map.copyOf(weights),
          v(p, "peso_altri").getAsDouble(),
          v(p, "decadimento").getAsDouble(),
          v(p, "distanza_massima").getAsInt(),
          v(p, "max_trasporti_vuoti").getAsInt(),
          Map.copyOf(first));
    }

    private static JsonElement v(final JsonObject o, final String key) {
      final JsonElement e = o.get(key);
      return e.isJsonObject() && e.getAsJsonObject().has("valore")
          ? e.getAsJsonObject().get("valore")
          : e;
    }
  }

  // ============================================================================== activation

  private static boolean interruttore(
      final GameState data, @Nullable final GamePlayer player, final StrategaInterruttori s) {
    if (player == null || data == null || !Config.get().nazioni().contains(player.getName())) {
      return false;
    }
    return Stratega.gioca(data, player)
        && ProPlusSettings.allianceOf(data, player)
            .map(a -> s.acceso(data.getProperties(), a))
            .orElse(false);
  }

  /** {@code rete_pesata} on for {@code player} (a nation of the data, played by Pro+). */
  static boolean pesata(final GameState data, @Nullable final GamePlayer player) {
    return interruttore(data, player, StrategaInterruttori.RETE_PESATA);
  }

  /** {@code minaccia_ovest} on for {@code player} (a nation of the data, played by Pro+). */
  static boolean minaccia(final GameState data, @Nullable final GamePlayer player) {
    // step ORCHESTRATORE OVEST: in the orchestrator the USA load and stop the transports too
    return interruttore(data, player, StrategaInterruttori.MINACCIA_OVEST)
        || FronteOvest.attivo(data, player);
  }

  /** {@code minaccia_ovest} on and the nation's first round reached: the shuttle runs. */
  static boolean spola(final GameState data, @Nullable final GamePlayer player) {
    return minaccia(data, player)
        && data.getSequence().getRound()
            >= Config.get().primoRound().getOrDefault(player.getName(), 1);
  }

  // ============================================================================== pure rules

  /** The weight of an important target (pure). */
  static double peso(final String territory) {
    final Config cfg = Config.get();
    return cfg.pesi().getOrDefault(territory, cfg.pesoAltri());
  }

  /** The distance factor at {@code d} land steps (pure): decay^(d-1), 0 beyond the maximum. */
  static double fattoreDistanza(final int d) {
    final Config cfg = Config.get();
    if (d <= 0 || d > cfg.distanzaMassima()) {
      return 0;
    }
    return Math.pow(cfg.decadimento(), d - 1);
  }

  /** The purchase rule (pure): new transports only below the empty transports' maximum. */
  static boolean comprareTrasporti(final int vuoti, final int massimo) {
    return vuoti < massimo;
  }

  // ============================================================================== purchases

  /** The own empty transports in the sea zones next to the nation's own factories. */
  static int vuotiAlPorto(final GameState data, final GamePlayer player) {
    final Set<Territory> zones = new LinkedHashSet<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater()
          && t.isOwnedBy(player)
          && ProMatches.territoryHasInfraFactoryAndIsLand().test(t)) {
        zones.addAll(data.getMap().getNeighbors(t, Matches.territoryIsWater()));
      }
    }
    int n = 0;
    for (final Territory z : zones) {
      for (final Unit u :
          z.getMatches(
              Matches.unitIsOwnedBy(player)
                  .and(Matches.unitIsSeaTransportButNotCombatSeaTransport()))) {
        if (!u.isTransporting()) {
          n++;
        }
      }
    }
    return n;
  }

  /**
   * Whether Hard may buy new transports for {@code proData}'s player: always, unless minaccia_ovest
   * is on for the USA and at least {@code max_trasporti_vuoti} empty ones wait at the ports.
   */
  public static boolean compraTrasporti(final ProData proData) {
    final GamePlayer player = proData.getPlayer();
    final GameState data = proData.getData();
    if (player == null || data == null || !"Americans".equals(player.getName())) {
      return true;
    }
    if (!minaccia(data, player)) {
      return true;
    }
    return comprareTrasporti(vuotiAlPorto(data, player), Config.get().maxTrasportiVuoti());
  }

  /** The purchase's row (real game): the empty transports at the ports and the rule's answer. */
  public static void registraAcquisto(final GameState data, final GamePlayer player) {
    if (!minaccia(data, player) || !"Americans".equals(player.getName())) {
      return;
    }
    final int empty = vuotiAlPorto(data, player);
    final int max = Config.get().maxTrasportiVuoti();
    final JsonObject row = new JsonObject();
    row.addProperty("trasporti_vuoti_al_porto", empty);
    row.addProperty("massimo", max);
    final boolean buys = comprareTrasporti(empty, max);
    row.addProperty("trasporti_ammessi", buys);
    IndicazioniP6.registra(
        data,
        player,
        TIPO,
        buys ? "MINACCIA_TRASPORTI_AMMESSI" : "MINACCIA_TRASPORTI_FERMATI",
        buys
            ? "pochi trasporti vuoti al porto: Hard puo' comprarne"
            : "troppi trasporti vuoti al porto: niente trasporti nuovi, i PU restano a Hard",
        row);
  }

  /** The shuttle's row: how many it loaded (logged by the chain's shuttle as well). */
  static void registraSpola(
      final GameState data, final GamePlayer player, final List<Unit> loaded) {
    final JsonObject row = new JsonObject();
    row.addProperty("trasporti_caricati", loaded.size());
    int units = 0;
    for (final Unit tr : loaded) {
      units += tr.getTransporting().size();
    }
    row.addProperty("unita_caricate", units);
    IndicazioniP6.registra(
        data,
        player,
        TIPO,
        "MINACCIA_SPOLA",
        "minaccia a ovest: i trasporti vuoti caricano le truppe ferme ai porti e si radunano verso"
            + " i bersagli di valore",
        row);
  }
}
