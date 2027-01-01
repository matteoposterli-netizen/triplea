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
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * LENINGRADO (31/12, Matteo), switch {@code leningrado_non_in_carelia}, off, in no box, only for
 * the nation of {@link LeveP15}, data {@value #RESOURCE}. When the city can fall Hard sends its
 * army into Karelia, that has no other way back: in 105 of 200 games at least 6 units (about 20)
 * were cut off so. While the city can fall Hard does not attack that pocket, and before Hard's
 * non-combat move the army stays where it holds, otherwise it goes where the enemy gains less: the
 * city itself or the open road to the capital.
 */
final class Leningrado {
  private Leningrado() {}

  static final String RESOURCE = "proplus/strategia/leningrado.json";
  static final String TIPO = "leningrado";

  private static final Predicate<Unit> TERRA =
      Matches.unitIsLand().and(Matches.unitIsNotInfrastructure());

  /** The dropped targets already written, by game: one row per turn. */
  private static final Map<GameState, Set<String>> SCRITTI =
      Collections.synchronizedMap(new WeakHashMap<>());

  record Config(
      String citta,
      Set<String> sacca,
      List<String> ritirata,
      int raggio,
      double rapporto,
      double sogliaTenuta,
      int guardia,
      int forzaMinima) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = Leningrado.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject p =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject()
                  .getAsJsonObject("parametri");
          cache =
              new Config(
                  p.getAsJsonObject("citta").get("valore").getAsString(),
                  Set.copyOf(nomi(p, "sacca")),
                  nomi(p, "ritirata"),
                  (int) numero(p, "raggio_nemico"),
                  numero(p, "rapporto_rischio"),
                  numero(p, "soglia_tenuta"),
                  (int) numero(p, "guardia"),
                  (int) numero(p, "forza_minima"));
        } catch (final IOException e) {
          throw new IllegalStateException("File non valido: " + RESOURCE + ": " + e, e);
        }
      }
      return cache;
    }

    private static double numero(final JsonObject p, final String key) {
      return p.getAsJsonObject(key).get("valore").getAsDouble();
    }

    private static List<String> nomi(final JsonObject p, final String key) {
      final List<String> out = new ArrayList<>();
      p.getAsJsonObject(key).getAsJsonArray("valore").forEach(e -> out.add(e.getAsString()));
      return List.copyOf(out);
    }
  }

  static boolean attiva(final @Nullable GameState data, final @Nullable GamePlayer player) {
    return LeveP15.attiva(data, player, StrategaInterruttori.LENINGRADO);
  }

  /** The city can fall (pure): the enemy troops near are worth more than a share of ours. */
  static boolean minacciata(final int enemies, final int ours, final double ratio) {
    return enemies > 0 && enemies >= ratio * ours;
  }

  /** Whether Hard's combat move leaves {@code target} out. Never throws. */
  static boolean escluso(final ProData proData, final Territory target) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!attiva(data, player) || !Config.get().sacca().contains(target.getName())) {
      return false;
    }
    try {
      final Config c = Config.get();
      final Territory city = data.getMap().getTerritoryOrNull(c.citta());
      if (city == null || !city.isOwnedBy(player) || !LeveP15.inGuerra(data, player)) {
        return false;
      }
      int enemies = 0;
      for (final Territory t :
          data.getMap().getNeighbors(city, c.raggio(), Matches.territoryIsLand())) {
        if (!c.sacca().contains(t.getName())) {
          enemies += LeveP15.tuv(proData, t.getMatches(TERRA.and(Matches.enemyUnit(player))));
        }
      }
      final int ours =
          LeveP15.tuv(proData, city.getMatches(TERRA.and(Matches.unitIsOwnedBy(player))));
      if (!minacciata(enemies, ours, c.rapporto())) {
        return false;
      }
      if (!proData.isSimulation()
          && SCRITTI
              .computeIfAbsent(data, k -> Collections.synchronizedSet(new LinkedHashSet<>()))
              .add(data.getSequence().getRound() + "|" + target.getName())) {
        final JsonObject row = new JsonObject();
        row.addProperty("territorio", target.getName());
        row.addProperty("tuv_nemico_vicino", enemies);
        row.addProperty("tuv_in_citta", ours);
        LeveP15.registra(
            data,
            player,
            TIPO,
            "LENINGRADO_ESCLUSO",
            "bersaglio senza rientro: citta' a rischio",
            row);
      }
      return true;
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] leningrado, bersagli: " + e);
      return false;
    }
  }

  /** A place for the army: the enemy's win there and what the enemy gains. */
  private record Posto(Territory terr, double vittoria, double guadagno) {}

  /** Before Hard's non-combat move: the units Hard must leave. Never throws. */
  static Set<Unit> nonCombattimento(
      final ProData proData, final ProOddsCalculator calc, final IMoveDelegate del) {
    final Set<Unit> held = new LinkedHashSet<>();
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      final Config c = Config.get();
      final Territory city = data.getMap().getTerritoryOrNull(c.citta());
      if (city == null || !city.isOwnedBy(player) || !LeveP15.inGuerra(data, player)) {
        return held;
      }
      final List<Unit> army =
          new ArrayList<>(city.getMatches(TERRA.and(Matches.unitIsOwnedBy(player))));
      if (army.size() < c.forzaMinima()) {
        return held;
      }
      army.sort(
          Comparator.comparingInt((Unit u) -> LeveP15.tuv(proData, List.of(u)))
              .thenComparing(u -> u.getId().toString()));
      final LeveItalia.Minaccia threat = LeveItalia.minaccia(proData, calc, city);
      final double alone =
          LeveP15.minaccia(proData, calc, city, threat, army.subList(0, c.guardia()));
      if (alone < c.sogliaTenuta()) {
        // the army is not needed there: Hard's
        return held;
      }
      final Posto stay = posto(proData, calc, city, threat, List.of());
      final JsonObject row = new JsonObject();
      row.add("esercito", TrasportiProtetti.perTipo(army));
      row.add("minaccia", TrasportiProtetti.perTipo(threat.attaccanti()));
      row.addProperty("vittoria_nemica_restando", LeveP15.r1(stay.vittoria()));
      row.addProperty("guadagno_nemico_restando", LeveP15.r1(stay.guadagno()));
      Posto best = stay;
      if (stay.vittoria() >= c.sogliaTenuta()) {
        final List<Unit> walkers = camminano(army, c);
        final JsonArray others = new JsonArray();
        for (final String n : c.ritirata()) {
          final Territory t = data.getMap().getTerritoryOrNull(n);
          if (t == null
              || !Matches.isTerritoryAllied(player).test(t)
              || walkers.isEmpty()
              || !data.getMap().getNeighbors(city).contains(t)) {
            continue;
          }
          final Posto p = posto(proData, calc, t, LeveItalia.minaccia(proData, calc, t), walkers);
          final JsonObject o = new JsonObject();
          o.addProperty("verso", n);
          o.addProperty("vittoria_nemica", LeveP15.r1(p.vittoria()));
          o.addProperty("guadagno_nemico", LeveP15.r1(p.guadagno()));
          others.add(o);
          if (p.guadagno() < best.guadagno()) {
            best = p;
          }
        }
        row.add("ritirate", others);
      }
      if (best == stay) {
        held.addAll(army);
        LeveP15.registra(data, player, TIPO, "LENINGRADO_RESTA", "l'esercito resta in citta'", row);
        return held;
      }
      held.addAll(army.subList(0, c.guardia()));
      int gone = 0;
      for (final Unit u : camminano(army, c)) {
        if (del.performMove(new MoveDescription(List.of(u), new Route(city, best.terr())))
            .isEmpty()) {
          gone++;
        }
        held.add(u);
      }
      row.addProperty("verso", best.terr().getName());
      row.addProperty("spostate", gone);
      LeveP15.registra(
          data,
          player,
          TIPO,
          "LENINGRADO_RITIRATA",
          "l'esercito va verso la capitale, non in Carelia",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] leningrado: " + e);
      final JsonObject row = new JsonObject();
      row.addProperty("errore", String.valueOf(e));
      LeveP15.registra(data, player, TIPO, "LENINGRADO_ERRORE", "errore", row);
    }
    return held;
  }

  /** The troops on foot less the guard: the tanks and the mechanized are Hard's. */
  private static List<Unit> camminano(final List<Unit> army, final Config c) {
    return army.subList(c.guardia(), army.size()).stream()
        .filter(u -> u.getMovementLeft().intValue() == 1 && !u.getWasInCombat())
        .toList();
  }

  private static Posto posto(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final LeveItalia.Minaccia threat,
      final Collection<Unit> more) {
    final List<Unit> def = new ArrayList<>(LeveP15.difensori(t, proData.getPlayer()));
    def.addAll(more);
    if (threat.vuota()) {
      return new Posto(t, 0, 0);
    }
    final ProBattleResult r =
        calc.calculateBattleResults(proData, t, threat.attaccanti(), def, threat.bombardamento());
    return new Posto(t, r.getWinPercentage(), r.getTuvSwing());
  }
}
