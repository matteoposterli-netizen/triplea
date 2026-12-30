package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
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
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.OriginalOwnerTracker;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import javax.annotation.Nullable;

/**
 * FRONTE RUSSO (25/12, Matteo), switch {@code fronte_russo_usa}, off, in no box, data {@value
 * #RESOURCE}: the first real landing of the USA goes to a coast from which the eastern ally's
 * cities are reached on foot, then the landed force goes on together toward those cities. The later
 * landings follow the other rules.
 */
public final class FronteRusso {
  private FronteRusso() {}

  public static final String RESOURCE = "proplus/strategia/fronte-russo.json";
  static final String TIPO = "fronte_russo";

  /** The sea zones searched from the home ports. */
  private static final int RAGGIO = 12;

  record Config(
      String nazione,
      String alleato,
      int passi,
      int roundMassimo,
      int unitaMinime,
      double peso,
      int forzaMinima,
      int guardia,
      double sogliaTenuta,
      double sogliaTrasporti,
      double sogliaRipresa) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = FronteRusso.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject o =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject();
          final JsonObject p = o.getAsJsonObject("parametri");
          cache =
              new Config(
                  o.getAsJsonObject("nazione").get("valore").getAsString(),
                  o.getAsJsonObject("alleato").get("valore").getAsString(),
                  (int) v(p, "passi"),
                  (int) v(p, "round_massimo"),
                  (int) v(p, "unita_minime"),
                  v(p, "peso"),
                  (int) v(p, "forza_minima"),
                  (int) v(p, "guardia"),
                  v(p, "soglia_tenuta"),
                  v(p, "soglia_trasporti"),
                  v(p, "soglia_ripresa"));
        } catch (final IOException e) {
          throw new IllegalStateException("File del fronte russo non valido: " + e, e);
        }
      }
      return cache;
    }

    private static double v(final JsonObject p, final String key) {
      return p.getAsJsonObject(key).get("valore").getAsDouble();
    }
  }

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && player.getName().equals(Config.get().nazione())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.FRONTE_RUSSO_USA);
  }

  // ======================================================================== pure rule

  /** The prize of a territory {@code distance} steps from the ally's city (pure). */
  static double premio(final int distance, final Config c) {
    return distance > c.passi() ? 0 : c.peso() * (c.passi() + 1 - distance) / (c.passi() + 1);
  }

  // ======================================================================== the map

  /** The land around the ally's important territories, with the steps to the nearest one. */
  static Map<Territory, Integer> vicinanza(final GameState data) {
    final Config c = Config.get();
    final Map<Territory, Integer> out = new LinkedHashMap<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater()
          && ReteSbarchi.importante(t)
          && OriginalOwnerTracker.getOriginalOwner(t)
              .filter(p -> p.getName().equals(c.alleato()))
              .isPresent()) {
        // the city itself is the goal: the force must be able to enter it
        out.put(t, 0);
        RinforzoATerra.vicini(data, t, c.passi()).forEach((x, d) -> out.merge(x, d, Math::min));
      }
    }
    return out;
  }

  /** The prize of {@code t} for {@code player}; 0 with the switch off. */
  static double premio(final GameState data, final GamePlayer player, final Territory t) {
    if (!attiva(data, player)) {
      return 0;
    }
    final Integer d = vicinanza(data).get(t);
    return d == null ? 0 : premio(d, Config.get());
  }

  /** The exposure of the transports accepted in the first landing (switch off: {@code soglia}). */
  static double sogliaTrasporti(
      final GameState data, final GamePlayer player, final Territory t, final double soglia) {
    return attiva(data, player) && spiagge(data, player).contains(t.getName())
        ? Math.max(soglia, Config.get().sogliaTrasporti())
        : soglia;
  }

  /** The retake accepted in the first landing (switch off: {@code soglia}). */
  static double sogliaRipresa(
      final GameState data, final GamePlayer player, final Territory t, final double soglia) {
    return attiva(data, player) && spiagge(data, player).contains(t.getName())
        ? Math.max(soglia, Config.get().sogliaRipresa())
        : soglia;
  }

  /** Writes why no landing passed the network rule (switch off or no candidate: no row). */
  static void nessunoSbarco(
      final GameState data, final GamePlayer player, final JsonArray candidates) {
    if (!attiva(data, player) || candidates.isEmpty()) {
      return;
    }
    final JsonObject row = new JsonObject();
    row.add("candidati", candidates.deepCopy());
    IndicazioniP6.registra(
        data,
        player,
        TIPO,
        "FRONTE_RUSSO_NESSUNO_SBARCO",
        "nessuna costa passa i controlli: ripresa dell'Asse o trasporti esposti",
        row);
  }

  /** The rule of the mass advance for {@code t}: the first wave is small and leaves no guard. */
  static AvanzataMassa.Config adatta(
      final GameState data,
      final GamePlayer player,
      final Territory t,
      final AvanzataMassa.Config c) {
    if (premio(data, player, t) <= 0) {
      return c;
    }
    final Config f = Config.get();
    return new AvanzataMassa.Config(
        c.nazioni(),
        c.sogliaVittoria(),
        c.sogliaTenuta(),
        c.costoMinimo(),
        f.forzaMinima(),
        f.guardia(),
        c.passiObiettivo(),
        c.valoreMinimo(),
        c.massimo(),
        c.ripresaCerta(),
        c.costoCerto(),
        c.prudente(),
        c.partenzaDifesa(),
        c.fattoreScambio(),
        c.fattoreScambioBasso(),
        c.scambioBasso());
  }

  // ======================================================================== the first landing

  /**
   * The enemy coasts of the first landing that a ship from home can reach; empty with the switch
   * off, after the landing, after the last round or when there is none (then the other rules).
   */
  static Set<String> spiagge(final GameState data, final GamePlayer player) {
    final Set<String> out = new TreeSet<>();
    final Config c = Config.get();
    if (!attiva(data, player) || data.getSequence().getRound() > c.roundMassimo()) {
      return out;
    }
    final Map<Territory, Integer> near = vicinanza(data);
    final List<JsonObject> rows = RegistroDecisioni.righe(data);
    for (int r = 1; r <= data.getSequence().getRound(); r++) {
      for (final String n : IndicazioniP7.sbarchi(rows, c.nazione(), r, c.unitaMinime()).keySet()) {
        if (near.containsKey(data.getMap().getTerritoryOrNull(n))) {
          return out;
        }
      }
    }
    final Map<Territory, Integer> sea =
        SbarcoConcentrato.distanze(
            data,
            ForzaStabile.porti(data, ForzaStabile.Config.get().casa()),
            RAGGIO,
            // enemy ships do not count: the way is cleared later, a submarine must not hide a
            // coast
            Territory::isWater);
    // only the coast nearest to home: a far one takes the fleet into an inner sea. An allied coast
    // counts for the distance: when it is the nearest, the way is open and the other rules decide
    int nearest = Integer.MAX_VALUE;
    for (final Territory t : near.keySet()) {
      // an empty coast on the way, not a city: those are the goal of the march
      if (ReteSbarchi.importante(t)) {
        continue;
      }
      final boolean target = SbarcoConcentrato.bersaglioValido(player, t);
      final int d =
          data.getMap().getNeighbors(t, Matches.territoryIsWater()).stream()
              .mapToInt(z -> sea.getOrDefault(z, Integer.MAX_VALUE))
              .min()
              .orElse(Integer.MAX_VALUE);
      if (d > nearest
          || d == Integer.MAX_VALUE
          || (!target && !Matches.isTerritoryAllied(player).test(t))) {
        continue;
      }
      if (d < nearest) {
        nearest = d;
        out.clear();
      }
      if (target) {
        out.add(t.getName());
      }
    }
    return out;
  }

  // ======================================================================== the advance

  /**
   * The non-combat move: the troops near the ally's cities that did not fight go on, all together,
   * through friendly land one step nearer to the city, when they hold there. Returns the units
   * moved. Empty with the switch off.
   */
  static Set<Unit> nonCombattimento(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final SbarcoConcentrato.Stato st) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> held = new LinkedHashSet<>();
    if (!attiva(data, player)) {
      return held;
    }
    final Config c = Config.get();
    final Map<Territory, Integer> near = vicinanza(data);
    final Comparator<Territory> order =
        Comparator.<Territory>comparingInt(near::get).thenComparing(Territory::getName);
    final List<Territory> starts =
        near.keySet().stream()
            .filter(t -> near.get(t) > 0 && !fermi(player, t, st).isEmpty())
            .sorted(order)
            .toList();
    for (final Territory t : starts) {
      final List<Unit> force = fermi(player, t, st);
      force.removeIf(held::contains);
      if (force.size() < c.forzaMinima()) {
        continue;
      }
      final Optional<Territory> to =
          data.getMap().getNeighbors(t, Matches.territoryIsLand()).stream()
              .filter(
                  n ->
                      near.getOrDefault(n, Integer.MAX_VALUE) < near.get(t)
                          && Matches.isTerritoryAllied(player).test(n)
                          && !n.anyUnitsMatch(Matches.enemyUnit(player)))
              .sorted(order)
              .filter(n -> regge(proData, calc, n, force, c))
              .findFirst();
      if (to.isEmpty()) {
        continue;
      }
      int moved = 0;
      for (final Unit u : force) {
        final Optional<String> err =
            del.performMove(new MoveDescription(List.of(u), new Route(t, List.of(to.get()))));
        if (err.isPresent()) {
          ProLogger.warn("[Pro+] FRONTE RUSSO: " + err.get());
        } else {
          held.add(u);
          moved++;
        }
      }
      final JsonObject row = new JsonObject();
      row.addProperty("da", t.getName());
      row.addProperty("a", to.get().getName());
      row.addProperty("unita_mosse", moved);
      row.addProperty("passi_dalla_meta", near.get(to.get()));
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          "FRONTE_RUSSO_AVANZA",
          "la forza sbarcata prosegue unita verso le citta' dell'alleato",
          row);
    }
    return held;
  }

  /** The own land units in {@code t} that are free to move. */
  private static List<Unit> fermi(
      final GamePlayer player, final Territory t, final SbarcoConcentrato.Stato st) {
    return new ArrayList<>(
        t.getMatches(
            Matches.unitIsOwnedBy(player)
                .and(Matches.unitIsLand())
                .and(Matches.unitIsNotInfrastructure())
                .and(Matches.unitHasMovementLeft())
                .and(
                    u ->
                        !u.getWasInCombat()
                            && u.getTransportedBy() == null
                            && !st.comuni.contains(u.getId().toString()))));
  }

  private static boolean regge(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final List<Unit> force,
      final Config c) {
    final List<Unit> def =
        new ArrayList<>(
            t.getMatches(
                Matches.enemyUnit(proData.getPlayer())
                    .negate()
                    .and(Matches.unitIsNotInfrastructure())
                    .and(Matches.unitIsLand().or(Matches.unitIsAir()))));
    def.addAll(force);
    return AvanzataMassa.risposta(proData, calc, t, def).ripresa() <= c.sogliaTenuta();
  }
}
