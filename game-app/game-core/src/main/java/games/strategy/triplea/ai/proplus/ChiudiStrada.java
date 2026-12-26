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
import games.strategy.triplea.ai.pro.util.ProUtils;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import javax.annotation.Nullable;

/**
 * CHIUDI STRADA (26/12, Matteo), switch {@code chiudi_strada}, off, in no box, data {@value
 * #RESOURCE}, only for the nation of {@link LeveP15}. A territory retaken next to the capital does
 * not hold, but as long as one unit stands there the fast enemy units behind it cannot drive
 * through: the assault is a turn late. Hard counts a territory it attacks as open road, so it drops
 * these attacks. After Hard's combat move: among the enemy territories next to the capital, the
 * combination that lowers most the enemy's win on the capital, each taken with the fewest troops
 * that win; those troops are counted as lost.
 */
final class ChiudiStrada {
  private ChiudiStrada() {}

  static final String RESOURCE = "proplus/strategia/chiudi-strada.json";
  static final String TIPO = "chiudi_strada";

  /** The territories attacked this turn, by game: their outcome at the non-combat move. */
  private static final Map<GameState, List<String>> TENTATI =
      Collections.synchronizedMap(new WeakHashMap<>());

  record Config(double pericolo, double miglioramento, double vittoria, int strade) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = ChiudiStrada.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject p =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject()
                  .getAsJsonObject("parametri");
          cache =
              new Config(
                  numero(p, "pericolo_minimo_pct"),
                  numero(p, "miglioramento_minimo_punti"),
                  numero(p, "vittoria_sufficiente_pct"),
                  (int) numero(p, "strade_massime"));
        } catch (final IOException e) {
          throw new IllegalStateException("File della strada non valido: " + e, e);
        }
      }
      return cache;
    }

    private static double numero(final JsonObject p, final String key) {
      return p.getAsJsonObject(key).get("valore").getAsDouble();
    }
  }

  /** The troops for one territory; {@code chiusa}: chance (0-1) that the road is closed. */
  record Presa(List<Unit> truppe, double vittoria, double chiusa) {}

  static boolean attiva(final @Nullable GameState data, final @Nullable GamePlayer player) {
    return LeveP15.attiva(data, player, StrategaInterruttori.CHIUDI_STRADA);
  }

  /** The cheapest force, added in order, whose win reaches {@code enough}; empty: none (pure). */
  static <T> Optional<List<T>> minimo(
      final List<T> order, final double enough, final ToDoubleFunction<List<T>> win) {
    for (int i = 1; i <= order.size(); i++) {
      final List<T> force = order.subList(0, i);
      if (win.applyAsDouble(force) >= enough) {
        return Optional.of(List.copyOf(force));
      }
    }
    return Optional.empty();
  }

  /** The enemy's expected win: all the roads closed with chance {@code p}, else open (pure). */
  static double attesa(final double p, final double closed, final double open) {
    return p * closed + (1 - p) * open;
  }

  /**
   * Whether the land unit {@code u} in {@code from} still reaches {@code to} next turn when nobody
   * drives through {@code closed}.
   */
  static boolean arriva(
      final GameState data,
      final Unit u,
      final Territory from,
      final Territory to,
      final Set<Territory> closed) {
    if (closed.contains(from)) {
      return false; // it is in the territory taken
    }
    final GamePlayer owner = u.getOwner();
    int left = u.getUnitAttachment().getMovement(owner);
    Set<Territory> edge = Set.of(from);
    final Set<Territory> seen = new HashSet<>(edge);
    while (left-- > 0) {
      final Set<Territory> next = new LinkedHashSet<>();
      for (final Territory t : edge) {
        for (final Territory n : data.getMap().getNeighbors(t, Matches.territoryIsLand())) {
          if (n.equals(to)) {
            return true;
          }
          if (!closed.contains(n)
              && !seen.contains(n)
              && (Matches.isTerritoryAllied(owner).test(n)
                  || (Matches.unitCanBlitz().test(u)
                      && Matches.territoryIsBlitzable(owner).test(n)))) {
            seen.add(n);
            next.add(n);
          }
        }
      }
      edge = next;
    }
    return false;
  }

  /** After Hard's combat move. Returns the units sent. Never throws. */
  static Set<Unit> combattimento(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Function<Territory, List<Unit>> bought) {
    final Set<Unit> moved = new LinkedHashSet<>();
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      TENTATI.remove(data);
      final Optional<Territory> cap = LeveP15.capitale(data, player);
      if (cap.isEmpty() || !LeveP15.inGuerra(data, player)) {
        return moved;
      }
      final Config c = Config.get();
      final Territory capital = cap.get();
      final LeveItalia.Minaccia threat = LeveItalia.minaccia(proData, calc, capital);
      if (threat.vuota()) {
        return moved;
      }
      final Map<Unit, Territory> where = new HashMap<>();
      for (final Territory t : data.getMap().getTerritories()) {
        t.getUnits().forEach(u -> where.put(u, t));
      }
      // the enemy territories next to the capital: those Hard already attacks well are closed
      final Set<Territory> closedByHard = new LinkedHashSet<>();
      final List<Territory> roads = new ArrayList<>();
      for (final Territory t :
          data.getMap().getNeighbors(capital, Matches.territoryIsLand()).stream()
              .filter(t -> UcrainaContrattacco.dellAsse(data, player, t))
              .sorted(Comparator.comparing(Territory::getName))
              .toList()) {
        final List<Unit> ours =
            t.getMatches(
                Matches.unitIsOwnedBy(player)
                    .and(Matches.unitIsLand())
                    .and(Matches.unitIsNotInfrastructure()));
        if (ours.isEmpty()) {
          roads.add(t);
        } else if (vittoria(proData, calc, t, ours) >= c.vittoria()) {
          closedByHard.add(t);
        }
      }
      final List<Unit> garrison = riserva(data, player, capital);
      // the troops bought this turn stand in the capital when the enemy comes
      final List<Unit> placed =
          bought.apply(capital).stream()
              .filter(Matches.unitIsNotInfrastructure().and(Matches.unitIsNotSea()))
              .toList();
      garrison.addAll(placed);
      final double before =
          vittoriaNemica(proData, calc, capital, threat, where, closedByHard, garrison);
      final JsonObject row = new JsonObject();
      row.addProperty("vittoria_nemica_prima", LeveP15.r1(before));
      row.addProperty("minaccia_unita", threat.attaccanti().size());
      row.addProperty("difensori_capitale", garrison.size());
      row.addProperty("da_piazzare", placed.size());
      row.add("chiuse_da_hard", nomi(closedByHard));
      row.add("strade", nomi(roads));
      if (roads.isEmpty() || before < c.pericolo()) {
        row.addProperty("motivo", roads.isEmpty() ? "nessuna strada" : "capitale non in pericolo");
        registra(data, player, "STRADA_NIENTE", "nessuna strada da chiudere", row);
        return moved;
      }

      // every combination of the roads, the troops of each taken from those left
      final List<Territory> tried = roads.subList(0, Math.min(roads.size(), c.strade()));
      final Map<Territory, List<Unit>> early = primaDelColpo(data, player, threat, where, tried);
      final Map<Territory, Map<Unit, Route>> routes = new HashMap<>();
      for (final Territory t : tried) {
        final Map<Unit, Route> r = new LinkedHashMap<>();
        UcrainaContrattacco.candidati(
            data, player, t, capital, Set.of(), r, new ArrayList<>(), new ArrayList<>());
        routes.put(t, r);
      }
      Map<Territory, Presa> best = Map.of();
      double bestWin = before;
      final JsonArray tries = new JsonArray();
      int bestCost = 0;
      for (int mask = 1; mask < 1 << tried.size(); mask++) {
        final Map<Territory, Presa> plan = new LinkedHashMap<>();
        final Set<Unit> used = new HashSet<>();
        double chance = 1;
        for (int i = 0; i < tried.size(); i++) {
          if ((mask & 1 << i) == 0) {
            continue;
          }
          final Territory t = tried.get(i);
          final Optional<Presa> p =
              presa(proData, calc, t, routes.get(t).keySet(), used, early.get(t), c);
          if (p.isEmpty()) {
            plan.clear();
            break;
          }
          plan.put(t, p.get());
          used.addAll(p.get().truppe());
          chance *= p.get().chiusa();
        }
        if (plan.isEmpty()) {
          continue;
        }
        final List<Unit> left = new ArrayList<>(garrison);
        left.removeAll(used);
        final Set<Territory> closed = new LinkedHashSet<>(closedByHard);
        closed.addAll(plan.keySet());
        final double win =
            attesa(
                chance,
                vittoriaNemica(proData, calc, capital, threat, where, closed, left),
                vittoriaNemica(proData, calc, capital, threat, where, closedByHard, left));
        final int cost = LeveP15.tuv(proData, used);
        final JsonObject one = new JsonObject();
        one.add("strade", nomi(plan.keySet()));
        one.addProperty("truppe", used.size());
        one.addProperty("chiusa_pct", LeveP15.r1(100 * chance));
        one.addProperty("vittoria_nemica", LeveP15.r1(win));
        tries.add(one);
        if (win < bestWin - 0.5 || (win <= bestWin + 0.5 && !best.isEmpty() && cost < bestCost)) {
          best = plan;
          bestWin = win;
          bestCost = cost;
        }
      }
      row.addProperty("vittoria_nemica_dopo", LeveP15.r1(bestWin));
      if (best.isEmpty() || before - bestWin < c.miglioramento()) {
        row.add("prove", tries);
        row.addProperty(
            "motivo",
            tries.isEmpty()
                ? "nessuna strada si riprende con le truppe a portata"
                : "chiudere non rende la capitale abbastanza piu' sicura");
        registra(data, player, "STRADA_RINUNCIA", "la capitale non migliora abbastanza", row);
        return moved;
      }
      final JsonArray made = new JsonArray();
      final List<String> names = new ArrayList<>();
      for (final var e : best.entrySet()) {
        final Territory t = e.getKey();
        final JsonObject o = new JsonObject();
        o.addProperty("territorio", t.getName());
        o.add(
            "difensori",
            TrasportiProtetti.perTipo(
                t.getMatches(Matches.enemyUnit(player).and(Matches.unitIsNotInfrastructure()))));
        o.addProperty("vittoria", LeveP15.r1(e.getValue().vittoria()));
        o.addProperty("strada_chiusa_pct", LeveP15.r1(100 * e.getValue().chiusa()));
        final List<Unit> sent = new ArrayList<>();
        for (final Unit u : e.getValue().truppe()) {
          final Optional<String> err =
              del.performMove(new MoveDescription(List.of(u), routes.get(t).get(u)));
          if (err.isEmpty()) {
            sent.add(u);
          } else {
            o.addProperty("rifiutata", err.get());
          }
        }
        o.add("truppe", TrasportiProtetti.perTipo(sent));
        o.addProperty("dalla_capitale", sent.stream().filter(garrison::contains).count());
        made.add(o);
        moved.addAll(sent);
        if (!sent.isEmpty()) {
          names.add(t.getName());
        }
      }
      row.add("attacchi", made);
      row.addProperty("tuv_sacrificato", bestCost);
      registra(data, player, "STRADA_CHIUSA", "truppe sacrificate per chiudere la strada", row);
      if (!names.isEmpty()) {
        TENTATI.put(data, names);
      }
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] chiudi strada: " + e);
      final JsonObject row = new JsonObject();
      row.addProperty(
          "errore", e + " " + (e.getStackTrace().length > 0 ? e.getStackTrace()[0] : ""));
      registra(data, player, "STRADA_ERRORE", "errore", row);
    }
    return moved;
  }

  /** At the non-combat move: which territories were taken. Never throws. */
  static void esiti(final GameState data, final GamePlayer player) {
    try {
      final List<String> names = TENTATI.remove(data);
      if (names == null) {
        return;
      }
      final JsonArray out = new JsonArray();
      for (final String n : names) {
        final Territory t = data.getMap().getTerritoryOrNull(n);
        final JsonObject o = new JsonObject();
        o.addProperty("territorio", n);
        o.addProperty("preso", t != null && t.isOwnedBy(player));
        o.addProperty(
            "superstiti",
            t == null
                ? 0
                : t.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsLand())).size());
        out.add(o);
      }
      final JsonObject row = new JsonObject();
      row.add("esiti", out);
      registra(data, player, "STRADA_ESITO", "esito degli attacchi", row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] chiudi strada, esiti: " + e);
    }
  }

  // ================================================================================ estimates

  /** The cheapest troops for {@code t}: by cost, or by attack for their cost. */
  private static Optional<Presa> presa(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Collection<Unit> reach,
      final Set<Unit> used,
      final List<Unit> early,
      final Config c) {
    final GamePlayer player = proData.getPlayer();
    final List<Unit> free = reach.stream().filter(u -> !used.contains(u)).toList();
    final Comparator<Unit> cost = Comparator.comparingInt(u -> LeveP15.tuv(proData, List.of(u)));
    final Comparator<Unit> strong =
        Comparator.comparingDouble(
            u ->
                -(double) u.getUnitAttachment().getAttack(player)
                    / Math.max(1, LeveP15.tuv(proData, List.of(u))));
    Optional<List<Unit>> best = Optional.empty();
    for (final Comparator<Unit> by : List.of(cost.thenComparing(strong), strong)) {
      final Optional<List<Unit>> f =
          minimo(
              free.stream().sorted(by.thenComparing(u -> u.getId().toString())).toList(),
              c.vittoria(),
              force -> vittoria(proData, calc, t, force));
      if (f.isPresent()
          && (best.isEmpty() || LeveP15.tuv(proData, f.get()) < LeveP15.tuv(proData, best.get()))) {
        best = f;
      }
    }
    return best.map(
        force -> {
          final ProBattleResult r =
              calc.calculateBattleResults(proData, t, force, difensori(t, player), List.of());
          final boolean empty = difensori(t, player).isEmpty();
          final double win = empty ? 100 : r.getWinPercentage();
          final List<Unit> left = empty ? force : new ArrayList<>(r.getAverageAttackersRemaining());
          // an enemy that plays before the main one may open the road again
          final double reopened =
              early.isEmpty()
                  ? 0
                  : left.isEmpty()
                      ? 100
                      : calc.calculateBattleResults(proData, t, early, left, List.of())
                          .getWinPercentage();
          return new Presa(force, win, win / 100 * (1 - reopened / 100));
        });
  }

  private static List<Unit> difensori(final Territory t, final GamePlayer player) {
    return t.getMatches(Matches.enemyUnit(player).and(Matches.unitIsNotInfrastructure()));
  }

  private static double vittoria(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final List<Unit> force) {
    final List<Unit> def = difensori(t, proData.getPlayer());
    return def.isEmpty()
        ? 100
        : calc.calculateBattleResults(proData, t, force, def, List.of()).getWinPercentage();
  }

  /** The enemy's win on the capital when its land units cannot drive through {@code closed}. */
  private static double vittoriaNemica(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory capital,
      final LeveItalia.Minaccia threat,
      final Map<Unit, Territory> where,
      final Set<Territory> closed,
      final List<Unit> garrison) {
    final List<Unit> att =
        threat.attaccanti().stream()
            .filter(
                u ->
                    !Matches.unitIsLand().test(u)
                        || !where.containsKey(u)
                        || where.get(u).isWater()
                        || arriva(proData.getData(), u, where.get(u), capital, closed))
            .toList();
    if (att.stream().noneMatch(Matches.unitIsLand())) {
      return 0; // planes alone do not take it
    }
    return LeveP15.minaccia(
        proData, calc, capital, new LeveItalia.Minaccia(att, threat.bombardamento()), garrison);
  }

  /** Who can defend the capital next turn: the units there and the own land units next to it. */
  private static List<Unit> riserva(
      final GameState data, final GamePlayer player, final Territory capital) {
    final List<Unit> out = new ArrayList<>(LeveP15.difensori(capital, player));
    for (final Territory n : data.getMap().getNeighbors(capital, Matches.territoryIsLand())) {
      if (Matches.isTerritoryAllied(player).test(n)) {
        out.addAll(
            n.getMatches(
                Matches.unitIsOwnedBy(player)
                    .and(Matches.unitIsLand())
                    .and(Matches.unitIsNotInfrastructure())
                    .and(Matches.unitHasMovementLeft())));
      }
    }
    return out;
  }

  /** For each road, the land units of the enemies that play before the main attacker. */
  private static Map<Territory, List<Unit>> primaDelColpo(
      final GameState data,
      final GamePlayer player,
      final LeveItalia.Minaccia threat,
      final Map<Unit, Territory> where,
      final List<Territory> roads) {
    final Map<GamePlayer, Integer> n = new HashMap<>();
    threat.attaccanti().forEach(u -> n.merge(u.getOwner(), 1, Integer::sum));
    final List<GamePlayer> order = ProUtils.getEnemyPlayersInTurnOrder(player);
    final GamePlayer main =
        order.stream().max(Comparator.comparingInt(p -> n.getOrDefault(p, 0))).orElse(null);
    final Set<GamePlayer> first = new HashSet<>(order.subList(0, Math.max(0, order.indexOf(main))));
    final Map<Territory, List<Unit>> out = new HashMap<>();
    for (final Territory t : roads) {
      out.put(
          t,
          where.entrySet().stream()
              .filter(e -> first.contains(e.getKey().getOwner()))
              .filter(e -> player.isAtWar(e.getKey().getOwner()))
              .filter(e -> !e.getValue().isWater() && !e.getValue().equals(t))
              .filter(
                  e ->
                      Matches.unitIsLand().test(e.getKey())
                          && Matches.unitIsNotInfrastructure().test(e.getKey())
                          && e.getKey().getUnitAttachment().getAttack(e.getKey().getOwner()) > 0)
              .filter(e -> arriva(data, e.getKey(), e.getValue(), t, Set.of()))
              .map(Map.Entry::getKey)
              .sorted(Comparator.comparing(u -> u.getId().toString()))
              .toList());
    }
    return out;
  }

  private static JsonArray nomi(final Collection<Territory> ts) {
    final JsonArray out = new JsonArray();
    ts.forEach(t -> out.add(t.getName()));
    return out;
  }

  private static void registra(
      final GameState data,
      final GamePlayer player,
      final String code,
      final String phrase,
      final JsonObject row) {
    LeveP15.registra(data, player, TIPO, code, phrase, row);
  }
}
