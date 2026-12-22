package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.pro.util.ProUtils;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * Step RINFORZO A TERRA (22/12, Matteo: "rinforzando uno gia' tenuto e poi da terra raggiungere gli
 * obiettivi"): the loaded transports that the concentrated landing leaves on board (no enemy target
 * wins with its threshold) unload on an allied bridgehead instead of waiting at sea. Switch {@code
 * rinforzo_a_terra}, off, in no box until it wins its measurement. For the nations of {@code
 * rinforzo-a-terra.json}, in the non-combat move, before the gathering:
 *
 * <ol>
 *   <li>The bridgeheads: coastal land held by the nation or an ally (no neutral) within {@code
 *       distanza_massima} land steps of at least one valid target of the enemy alliance (Matteo:
 *       near enough, not necessarily next to it); worth the sum of the values of those targets (as
 *       {@link SbarcoConcentrato#valore}), each divided by its distance.
 *   <li>Highest value first: every loaded transport that reaches a sea zone next to it this turn,
 *       and whose zone is safe for the empty transports ({@code soglia_rischio}), unloads there if
 *       the Axis then retakes the bridgehead at most with {@code soglia_tenuta}. Repeated for the
 *       transports left.
 *   <li>No bridgehead in reach: the gathering of today. Never in the pressure phase of the western
 *       orchestrator.
 * </ol>
 *
 * The advance by land is Hard's (and the network already counts the troops next to a target for the
 * take). Every turn with a force on board writes one row (tipo {@code rinforzo_a_terra}).
 */
public final class RinforzoATerra {
  private RinforzoATerra() {}

  public static final String RESOURCE = "proplus/strategia/rinforzo-a-terra.json";
  static final String TIPO = "rinforzo_a_terra";

  record Config(
      List<String> nazioni,
      double sogliaTenuta,
      double sogliaRischio,
      double minimo,
      int distanza) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = RinforzoATerra.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello step RINFORZO A TERRA non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final List<String> nations = new ArrayList<>();
      v(o, "nazioni").getAsJsonArray().forEach(e -> nations.add(e.getAsString()));
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          List.copyOf(nations),
          v(p, "soglia_tenuta").getAsDouble(),
          v(p, "soglia_rischio").getAsDouble(),
          v(p, "valore_minimo").getAsDouble(),
          v(p, "distanza_massima").getAsInt());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      final JsonElement e = o.get(key);
      return e.isJsonObject() && e.getAsJsonObject().has("valore")
          ? e.getAsJsonObject().get("valore")
          : e;
    }
  }

  /** {@code rinforzo_a_terra} on for {@code player} (a nation of the data, played by Pro+). */
  static boolean attiva(final GameState data, @Nullable final GamePlayer player) {
    if (player == null || data == null || !Config.get().nazioni().contains(player.getName())) {
      return false;
    }
    return Stratega.gioca(data, player)
        && ProPlusSettings.allianceOf(data, player)
            .map(a -> StrategaInterruttori.RINFORZO_A_TERRA.acceso(data.getProperties(), a))
            .orElse(false);
  }

  // ======================================================================== pure rules

  /** A bridgehead's measures: value of the targets next to it, Axis retake % after the unload. */
  record Candidata(String nome, double valore, double ripresa) {}

  /** The order of the bridgeheads: highest value first, then by name (pure). */
  static final Comparator<Candidata> ORDINE =
      Comparator.comparingDouble(Candidata::valore).reversed().thenComparing(Candidata::nome);

  /** A bridgehead worth unloading on: enough value and it holds after the unload (pure). */
  static boolean ammessa(final Candidata c, final Config cfg) {
    return c.valore() >= cfg.minimo() && c.ripresa() <= cfg.sogliaTenuta();
  }

  /**
   * A target's weight for a bridgehead at land distance {@code d} (1 = next to it): its value / d
   * (pure).
   */
  static double peso(final double valore, final int d) {
    return d <= 0 ? 0 : valore / d;
  }

  /** The first admitted bridgehead in {@link #ORDINE} (pure). */
  static Optional<Candidata> scegli(final List<Candidata> cs, final Config cfg) {
    return cs.stream().sorted(ORDINE).filter(c -> ammessa(c, cfg)).findFirst();
  }

  // ======================================================================== the move

  /**
   * The non-combat move (real board): unloads the loaded transports of {@code onBoard} that reach a
   * bridgehead. Returns the transports used (their cargo now ashore, added to {@code held}). Never
   * throws.
   */
  static List<Unit> esegui(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final List<Unit> onBoard,
      final Set<Unit> held) {
    final List<Unit> used = new ArrayList<>();
    if (onBoard.isEmpty()) {
      return used;
    }
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      final Config cfg = Config.get();
      final Set<GamePlayer> axis = new LinkedHashSet<>();
      for (final GamePlayer p : data.getPlayerList().getPlayers()) {
        if (player.isAtWar(p)) {
          axis.add(p);
        }
      }
      final Map<Unit, Territory> where = posizioni(data, onBoard);
      // the bridgeheads and their value
      final Map<Territory, Double> value = new LinkedHashMap<>();
      final Map<Territory, List<String>> nearTargets = new HashMap<>();
      for (final Territory t : data.getMap().getTerritories()) {
        if (t.isWater()
            || t.getOwner().isNull()
            || ProUtils.isNeutralLand(t)
            || !(t.isOwnedBy(player) || player.isAllied(t.getOwner()))
            || data.getMap().getNeighbors(t, Matches.territoryIsWater()).isEmpty()) {
          continue;
        }
        double v = 0;
        final List<String> names = new ArrayList<>();
        for (final var e : vicini(data, t, cfg.distanza()).entrySet()) {
          final Territory n = e.getKey();
          if (SbarcoConcentrato.bersaglioValido(player, n)) {
            v += peso(SbarcoConcentrato.valore(proData, player, n), e.getValue());
            names.add(n.getName() + ":" + e.getValue());
          }
        }
        if (v >= cfg.minimo()) {
          value.put(t, v);
          names.sort(Comparator.naturalOrder());
          nearTargets.put(t, names);
        }
      }
      final List<Territory> order = new ArrayList<>(value.keySet());
      order.sort(
          Comparator.<Territory>comparingDouble(value::get)
              .reversed()
              .thenComparing(Territory::getName));
      final JsonArray examined = new JsonArray();
      int landedTotal = 0;
      int landings = 0;
      int unreachable = 0;
      for (final Territory t : order) {
        // the transports still loaded that reach a zone next to t this turn
        final Map<Unit, Territory> reach = new LinkedHashMap<>();
        for (final Unit tr : onBoard) {
          if (used.contains(tr) || where.get(tr) == null || !tr.isTransporting()) {
            continue;
          }
          CatenaSbarchi.zonaVerso(
                  data, player, where.get(tr), t, tr, new ArrayList<>(tr.getTransporting()))
              .ifPresent(z -> reach.put(tr, z));
        }
        if (reach.isEmpty()) {
          unreachable++;
          continue;
        }
        final Map<Territory, Double> zoneRisk =
            Spola.rischi(proData, calc, new LinkedHashSet<>(reach.values()));
        final double maxRisk = zoneRisk.values().stream().mapToDouble(d -> d).max().orElse(0);
        // only the transports whose unload zone is safe
        reach
            .entrySet()
            .removeIf(e -> zoneRisk.getOrDefault(e.getValue(), 0.0) > cfg.sogliaRischio());
        final JsonObject row = new JsonObject();
        row.addProperty("territorio", t.getName());
        row.addProperty("valore", AlleatiR5.round1(value.get(t)));
        final JsonArray nt = new JsonArray();
        nearTargets.get(t).forEach(nt::add);
        row.add("bersagli_vicini", nt);
        row.addProperty("rischio_zona_max", AlleatiR5.round1(maxRisk));
        if (reach.isEmpty()) {
          row.addProperty("esito", "zona_non_sicura");
          examined.add(row);
          continue;
        }
        final List<Unit> cargoAll = new ArrayList<>();
        reach.keySet().forEach(tr -> cargoAll.addAll(tr.getTransporting()));
        final double before =
            CatenaSbarchi.tenuta(proData, calc, t, List.of(), axis, new JsonObject()).ripresa();
        final double after =
            CatenaSbarchi.tenuta(proData, calc, t, cargoAll, axis, new JsonObject()).ripresa();
        row.addProperty("ripresa_asse_prima", AlleatiR5.round1(before));
        row.addProperty("ripresa_asse_dopo", AlleatiR5.round1(after));
        if (!ammessa(new Candidata(t.getName(), value.get(t), after), cfg)) {
          row.addProperty("esito", "non_regge");
          examined.add(row);
          continue;
        }
        int landed = 0;
        int trs = 0;
        for (final var e : reach.entrySet()) {
          final Unit tr = e.getKey();
          final Territory from = where.get(tr);
          final Territory z = e.getValue();
          final List<Unit> cargo = new ArrayList<>(tr.getTransporting());
          if (!z.equals(from)) {
            final List<Unit> all = new ArrayList<>(List.of(tr));
            all.addAll(cargo);
            final Optional<Route> r = SbarcoConcentrato.rottaVerso(data, player, from, z, all);
            if (r.isEmpty()
                || !r.get().getEnd().equals(z)
                || del.performMove(new MoveDescription(all, r.get())).isPresent()) {
              continue;
            }
          }
          if (del.performMove(new MoveDescription(cargo, new Route(z, t))).isEmpty()) {
            landed += cargo.size();
            trs++;
            used.add(tr);
            held.add(tr);
            held.addAll(cargo);
          }
        }
        row.addProperty("trasporti", trs);
        row.addProperty("unita_sbarcate", landed);
        row.addProperty("esito", landed > 0 ? "scaricato" : "mossa_rifiutata");
        examined.add(row);
        if (landed > 0) {
          landings++;
          landedTotal += landed;
        }
      }
      final JsonObject out = new JsonObject();
      out.addProperty("trasporti_carichi", onBoard.size());
      out.addProperty("teste_di_ponte", value.size());
      out.addProperty("non_raggiungibili", unreachable);
      out.addProperty("scarichi", landings);
      out.addProperty("trasporti_usati", used.size());
      out.addProperty("unita_sbarcate", landedTotal);
      out.add("esaminate", examined);
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          landings > 0 ? "RINFORZO_A_TERRA" : "RINFORZO_A_TERRA_NESSUNO",
          landings > 0
              ? "i trasporti carichi senza bersaglio che vinca scaricano su una testa di ponte"
                  + " alleata confinante con gli obiettivi: da terra avanza Hard"
              : "nessuna testa di ponte raggiungibile, sicura e che regga: la forza resta a bordo",
          out);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] RINFORZO A TERRA: " + e);
    }
    return used;
  }

  /**
   * The land territories within {@code max} land steps of {@code t} (not t), with their distance.
   */
  static Map<Territory, Integer> vicini(final GameState data, final Territory t, final int max) {
    final Map<Territory, Integer> dist = new LinkedHashMap<>();
    dist.put(t, 0);
    final java.util.ArrayDeque<Territory> queue = new java.util.ArrayDeque<>(List.of(t));
    while (!queue.isEmpty()) {
      final Territory x = queue.poll();
      final int d = dist.get(x);
      if (d >= max) {
        continue;
      }
      for (final Territory n : data.getMap().getNeighbors(x, Matches.territoryIsLand())) {
        if (!dist.containsKey(n) && !ProUtils.isNeutralLand(n)) {
          dist.put(n, d + 1);
          queue.add(n);
        }
      }
    }
    dist.remove(t);
    return dist;
  }

  private static Map<Unit, Territory> posizioni(final GameState data, final List<Unit> us) {
    final Set<Unit> wanted = new LinkedHashSet<>(us);
    final Map<Unit, Territory> out = new HashMap<>();
    for (final Territory t : data.getMap().getTerritories()) {
      for (final Unit u : t.getUnits()) {
        if (wanted.contains(u)) {
          out.put(u, t);
        }
      }
    }
    return out;
  }
}
