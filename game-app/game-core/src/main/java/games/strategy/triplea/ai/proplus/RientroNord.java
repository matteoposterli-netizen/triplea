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
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * RIENTRO NORD (26/12, Matteo), switch {@code rientro_nord}, off, in no box, data {@value
 * #RESOURCE}, only for the nation of {@link LeveP15}. While the capital is at risk (enemy land
 * troops within some steps worth more than ours in it and next to it) Hard does not attack the
 * data's far territories, and before Hard's non-combat move the troops of the data's region go back
 * toward the territories next to the capital, stopping where they hold (anywhere closer, if they do
 * not hold where they are either).
 */
final class RientroNord {
  private RientroNord() {}

  static final String RESOURCE = "proplus/strategia/rientro-nord.json";
  static final String TIPO = "rientro_nord";

  /** The far targets already written, by game: one row per turn. */
  private static final Map<GameState, Set<String>> SCRITTI =
      Collections.synchronizedMap(new WeakHashMap<>());

  record Config(
      Set<String> lontani,
      List<String> regione,
      int raggio,
      double rapporto,
      double sicurezza,
      int guardia) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = RientroNord.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject o =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject();
          final JsonObject p = o.getAsJsonObject("parametri");
          cache =
              new Config(
                  Set.copyOf(nomi(o, "territori_lontani")),
                  nomi(o, "regione"),
                  (int) numero(p, "raggio_nemico"),
                  numero(p, "rapporto_rischio"),
                  numero(p, "sicurezza_pct"),
                  (int) numero(p, "guardia"));
        } catch (final IOException e) {
          throw new IllegalStateException("File del rientro non valido: " + e, e);
        }
      }
      return cache;
    }

    private static List<String> nomi(final JsonObject o, final String key) {
      final List<String> out = new ArrayList<>();
      o.getAsJsonObject(key).getAsJsonArray("valore").forEach(e -> out.add(e.getAsString()));
      return List.copyOf(out);
    }

    private static double numero(final JsonObject p, final String key) {
      return p.getAsJsonObject(key).get("valore").getAsDouble();
    }
  }

  static boolean attiva(final @Nullable GameState data, final @Nullable GamePlayer player) {
    return LeveP15.attiva(data, player, StrategaInterruttori.RIENTRO_NORD);
  }

  /** Enemy and own land value around the capital; {@code vero}: at risk. */
  record Rischio(int nemici, int nostri, boolean vero) {}

  /** The risk (pure rule). */
  static Rischio rischio(final int enemies, final int ours, final double ratio) {
    return new Rischio(enemies, ours, enemies > ratio * ours);
  }

  static Rischio rischio(final ProData proData, final Territory capital) {
    final Config c = Config.get();
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Predicate<Unit> land = Matches.unitIsLand().and(Matches.unitIsNotInfrastructure());
    int enemies = 0;
    int ours = 0;
    for (final Territory t : data.getMap().getTerritories()) {
      if (t.isWater()) {
        continue;
      }
      final int d = data.getMap().getLandDistance(t, capital);
      if (d < 0 || d > c.raggio()) {
        continue;
      }
      enemies += LeveP15.tuv(proData, t.getMatches(land.and(Matches.enemyUnit(player))));
      if (d <= 1) {
        ours += LeveP15.tuv(proData, t.getMatches(land.and(Matches.isUnitAllied(player))));
      }
    }
    return rischio(enemies, ours, c.rapporto());
  }

  /** Whether Hard's combat move leaves {@code target} out. Never throws. */
  static boolean escluso(final ProData proData, final Territory target) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!attiva(data, player) || !Config.get().lontani().contains(target.getName())) {
      return false;
    }
    try {
      final Optional<Territory> capital = LeveP15.capitale(data, player);
      if (capital.isEmpty() || !LeveP15.inGuerra(data, player)) {
        return false;
      }
      final Rischio r = rischio(proData, capital.get());
      if (r.vero()
          && !proData.isSimulation()
          && SCRITTI
              .computeIfAbsent(data, k -> Collections.synchronizedSet(new LinkedHashSet<>()))
              .add(data.getSequence().getRound() + "|" + target.getName())) {
        final JsonObject row = riga(r);
        row.addProperty("territorio", target.getName());
        registra(data, player, "RIENTRO_ESCLUSO", "bersaglio lontano: capitale a rischio", row);
      }
      return r.vero();
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] rientro nord, bersagli: " + e);
      return false;
    }
  }

  /**
   * Before Hard's non-combat move. Returns the units Hard must leave: those sent and the guards.
   * Never throws.
   */
  static Set<Unit> nonCombattimento(
      final ProData proData, final ProOddsCalculator calc, final IMoveDelegate del) {
    final Set<Unit> held = new LinkedHashSet<>();
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      final Optional<Territory> cap = LeveP15.capitale(data, player);
      if (cap.isEmpty() || !LeveP15.inGuerra(data, player)) {
        return held;
      }
      final Territory capital = cap.get();
      final Config c = Config.get();
      final Rischio r = rischio(proData, capital);
      final JsonObject row = riga(r);
      if (!r.vero()) {
        registra(data, player, "RIENTRO_NIENTE", "capitale non a rischio", row);
        return held;
      }
      // the troops of the region, less the guards, and where each can go closer to the capital
      final Map<Territory, Map<Unit, Route>> reach = new HashMap<>();
      final Map<Unit, Territory> from = new LinkedHashMap<>();
      final JsonObject there = new JsonObject();
      for (final String n : c.regione()) {
        final Territory t = data.getMap().getTerritoryOrNull(n);
        if (t == null || !Matches.isTerritoryAllied(player).test(t)) {
          continue;
        }
        final List<Unit> all = truppe(proData, t);
        if (!all.isEmpty()) {
          there.addProperty(n, all.size());
        }
        held.addAll(all.subList(0, Math.min(c.guardia(), all.size())));
        for (final Unit u : all.subList(Math.min(c.guardia(), all.size()), all.size())) {
          if (u.getMovementLeft().intValue() > 0 && !u.getWasInCombat()) {
            from.put(u, t);
            mete(data, player, capital, t, u, reach);
          }
        }
      }
      row.add("truppe_regione", there);
      final Map<Territory, LeveItalia.Minaccia> threat = new HashMap<>();
      final Map<Territory, Double> withAll = new HashMap<>();
      for (final Territory to : reach.keySet()) {
        threat.put(to, LeveItalia.minaccia(proData, calc, to));
        withAll.put(to, vittoria(proData, calc, to, threat.get(to), reach.get(to).keySet()));
      }
      // how the troops fare where they are: no safer there, they come back anyway
      final Map<Territory, Double> staying = new HashMap<>();
      for (final Territory t : new LinkedHashSet<>(from.values())) {
        staying.put(
            t, vittoria(proData, calc, t, LeveItalia.minaccia(proData, calc, t), List.of()));
      }
      final List<Territory> order =
          reach.keySet().stream()
              .sorted(
                  Comparator.comparingInt((Territory t) -> rango(distanza(data, t, capital)))
                      .thenComparing(withAll::get)
                      .thenComparing(Territory::getName))
              .toList();
      final Set<Unit> gone = new LinkedHashSet<>();
      final JsonArray moves = new JsonArray();
      final JsonArray refused = new JsonArray();
      for (final Territory to : order) {
        List<Unit> group = reach.get(to).keySet().stream().filter(u -> !gone.contains(u)).toList();
        if (group.isEmpty()) {
          continue;
        }
        final double win = vittoria(proData, calc, to, threat.get(to), group);
        final int waiting = group.size();
        if (win >= c.sicurezza()) {
          group = group.stream().filter(u -> staying.get(from.get(u)) >= c.sicurezza()).toList();
        }
        final JsonObject o = new JsonObject();
        o.addProperty("verso", to.getName());
        o.addProperty("passi_dalla_capitale", distanza(data, to, capital));
        o.addProperty("vittoria_nemica", LeveP15.r1(win));
        if (group.isEmpty()) {
          o.addProperty("unita", waiting);
          refused.add(o);
          continue;
        }
        final List<Unit> sent = new ArrayList<>();
        for (final Unit u : group) {
          final Optional<String> err =
              del.performMove(new MoveDescription(List.of(u), reach.get(to).get(u)));
          if (err.isEmpty()) {
            sent.add(u);
          } else {
            o.addProperty("rifiutata", err.get());
          }
        }
        gone.addAll(sent);
        o.add("unita", TrasportiProtetti.perTipo(sent));
        moves.add(o);
      }
      held.addAll(gone);
      row.addProperty("spostate", gone.size());
      row.addProperty("ferme", from.size() - gone.size());
      row.add("mosse", moves);
      row.add("non_sicuri", refused);
      registra(
          data,
          player,
          gone.isEmpty() ? "RIENTRO_FERMO" : "RIENTRO_SPOSTATE",
          gone.isEmpty() ? "nessuna truppa da far rientrare" : "truppe del nord verso la capitale",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] rientro nord: " + e);
      final JsonObject row = new JsonObject();
      row.addProperty(
          "errore", e + " " + (e.getStackTrace().length > 0 ? e.getStackTrace()[0] : ""));
      registra(data, player, "RIENTRO_ERRORE", "errore", row);
    }
    return held;
  }

  /** The enemies' win on {@code t} next turn, with {@code more} beside those already there. */
  private static double vittoria(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final LeveItalia.Minaccia threat,
      final Collection<Unit> more) {
    final List<Unit> def = new ArrayList<>(LeveP15.difensori(t, proData.getPlayer()));
    def.addAll(more);
    return LeveP15.minaccia(proData, calc, t, threat, def);
  }

  /** Next to the capital first, then the capital, then the nearest (pure). */
  static int rango(final int distance) {
    return distance == 1 ? 0 : distance == 0 ? 1 : distance;
  }

  private static int distanza(final GameData data, final Territory t, final Territory capital) {
    return t.equals(capital) ? 0 : data.getMap().getLandDistance(t, capital);
  }

  /** Own land units of {@code t} that can fight, the cheapest first. */
  private static List<Unit> truppe(final ProData proData, final Territory t) {
    final GamePlayer player = proData.getPlayer();
    final List<Unit> out =
        new ArrayList<>(
            t.getMatches(
                Matches.unitIsOwnedBy(player)
                    .and(Matches.unitIsLand())
                    .and(Matches.unitIsNotInfrastructure())
                    .and(u -> u.getTransportedBy() == null)
                    .and(u -> u.getUnitAttachment().getDefense(player) > 0)));
    out.sort(
        Comparator.comparingInt((Unit u) -> LeveP15.tuv(proData, List.of(u)))
            .thenComparing(u -> u.getId().toString()));
    return out;
  }

  /** The territories closer to the capital that {@code u} reaches, with their routes. */
  private static void mete(
      final GameData data,
      final GamePlayer player,
      final Territory capital,
      final Territory start,
      final Unit u,
      final Map<Territory, Map<Unit, Route>> reach) {
    final Predicate<Territory> through =
        t ->
            !t.isWater()
                && Matches.isTerritoryAllied(player).test(t)
                && !t.anyUnitsMatch(Matches.enemyUnit(player));
    final int now = distanza(data, start, capital);
    final int steps = u.getMovementLeft().intValue();
    for (final Territory to : data.getMap().getNeighbors(start, steps, through)) {
      final int d = distanza(data, to, capital);
      if (d < 0 || d >= now) {
        continue;
      }
      data.getMap()
          .getRouteForUnit(start, to, through, u, player)
          .filter(route -> route.numberOfSteps() <= steps)
          .ifPresent(route -> reach.computeIfAbsent(to, k -> new LinkedHashMap<>()).put(u, route));
    }
  }

  private static JsonObject riga(final Rischio r) {
    final JsonObject row = new JsonObject();
    row.addProperty("tuv_nemico_vicino", r.nemici());
    row.addProperty("tuv_nostro_vicino", r.nostri());
    return row;
  }

  private static void registra(
      final GameState data,
      final GamePlayer player,
      final String code,
      final String text,
      final JsonObject row) {
    LeveP15.registra(data, player, TIPO, code, text, row);
  }
}
