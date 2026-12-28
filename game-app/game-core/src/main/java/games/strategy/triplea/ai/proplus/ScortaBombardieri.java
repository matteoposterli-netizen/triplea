package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;

/**
 * SCORTA BOMBARDIERI (27/12, Matteo), switch {@code scorta_bombardieri}, in the Allies box (28/12);
 * only with {@link BombardamentoGermania} on. It buys nothing: it makes the fighters the nation has
 * available for the raids.
 *
 * <ol>
 *   <li><b>Non-combat move</b> ({@link #basi}): the free fighters land on the safe allied land from
 *       which next turn they reach a target factory and come back, up to the interceptors there.
 *       The fighters a beachhead, the capital or a threatened fleet needs do not move.
 *   <li>The raids go first to the targets the fighters can cover ({@link #ripartisci}).
 *   <li><b>Combat move</b> ({@link #trattenute}): the fighters that reach a defended target
 *       together with a bomber stay out of the other attacks, up to the interceptors.
 *   <li>After the raid they do not go back to a carrier that is safe without them ({@link
 *       #tenuto}).
 * </ol>
 */
final class ScortaBombardieri {
  private ScortaBombardieri() {}

  /** The fighters kept for the raids: nation → its round and their ids. */
  private static final Map<String, Map.Entry<Integer, Set<String>>> TENUTI =
      new ConcurrentHashMap<>();

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && BombardamentoGermania.attivo(data, player)
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.SCORTA_BOMBARDIERI);
  }

  /** The escorts a raid wants (pure): one per interceptor, none if it would be skipped anyway. */
  static int voluti(final int bombers, final int interceptors, final int inReach) {
    if (bombers <= 0 || interceptors <= 0) {
      return 0;
    }
    final int n = Math.min(interceptors, inReach);
    return bombers + n < interceptors ? 0 : n;
  }

  static int intercettori(final GamePlayer player, final Territory target) {
    return target.getMatches(Matches.enemyUnit(player).and(Matches.unitCanIntercept())).size();
  }

  // ======================================================================== combat move

  /**
   * The targets in the order the bombers try them (indexes in {@code b}): first those with no more
   * interceptors than fighters free to escort there, then those the bombers and the fighters
   * together outnumber, then the rest.
   */
  static List<Set<Integer>> ordine(
      final ProData proData,
      final List<BombardamentoGermania.Bersaglio> b,
      final List<Set<Integer>> reach,
      final Set<Unit> committed) {
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> used = new LinkedHashSet<>(committed);
    final Set<Integer> covered = new LinkedHashSet<>();
    final Set<Integer> possible = new LinkedHashSet<>();
    final Set<Integer> rest = new LinkedHashSet<>();
    for (int i = 0; i < b.size(); i++) {
      final int target = i;
      final Territory t = b.get(i).territorio();
      final int n = intercettori(player, t);
      final List<Unit> free =
          n == 0
              ? List.of()
              : BombardamentoMosca.raggiungibili(
                  proData, player, t, LeveAlleatiForti.Config.get().scortaTipo(), used);
      if (n <= free.size()) {
        covered.add(i);
        used.addAll(free.subList(0, n));
      } else if (n <= free.size() + reach.stream().filter(s -> s.contains(target)).count()) {
        possible.add(i);
      } else {
        rest.add(i);
      }
    }
    return List.of(covered, possible, rest);
  }

  /**
   * The bombers over the targets (pure): the {@code groups} in order, each with the bombers that
   * found no place in the ones before. Before (50 games) about 4 skipped raids in 10 left the other
   * factory, without interceptors, alone.
   */
  static int[] ripartisci(
      final List<Set<Integer>> reach,
      final List<Set<Integer>> groups,
      final int[] capacity,
      final double damage,
      final int minimum) {
    final int[] out = new int[reach.size()];
    java.util.Arrays.fill(out, -1);
    for (final Set<Integer> group : groups) {
      final List<Set<Integer>> left = new ArrayList<>();
      for (int i = 0; i < out.length; i++) {
        final Set<Integer> s = new LinkedHashSet<>(reach.get(i));
        s.retainAll(out[i] < 0 ? group : Set.of());
        left.add(s);
      }
      final int[] found = BombardamentoGermania.ripartisci(left, capacity, damage, minimum);
      for (int i = 0; i < out.length; i++) {
        out[i] = out[i] < 0 ? found[i] : out[i];
      }
    }
    return out;
  }

  /** The fighters kept out of the other attacks. Empty with the switch off. */
  static Set<Unit> trattenute(final ProData proData) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!attiva(data, player)) {
      return Set.of();
    }
    final int round = data.getSequence().getRound();
    if (!BombardamentoGermania.incursioni(
        round,
        BombardieriPresto.incursioniDalRound(data, player),
        BombardamentoGermania.inGuerra(data, player))) {
      return Set.of();
    }
    final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
    // once the planes have moved, the answer they moved with (before the combat move the air bases
    // have not given their bonus yet: the range is not the final one)
    final var known = TENUTI.get(player.getName());
    if (known != null
        && known.getKey() == round
        && java.util.stream.Stream.of(c.scortaTipo(), c.bombTipo())
            .flatMap(x -> BombardamentoGermania.proprie(data, player, x).stream())
            .anyMatch(Matches.unitHasMoved())) {
      final Set<Unit> same = new LinkedHashSet<>();
      BombardamentoGermania.proprie(data, player, c.scortaTipo()).stream()
          .filter(u -> known.getValue().contains(u.getId().toString()))
          .forEach(same::add);
      return same;
    }
    final Set<Unit> out = new LinkedHashSet<>();
    final Set<Unit> bombersUsed = new LinkedHashSet<>();
    for (final BombardamentoGermania.Bersaglio b : BombardamentoGermania.bersagli(data, player)) {
      if (b.capacita() < c.capacitaMinima()) {
        continue;
      }
      final Territory t = b.territorio();
      final List<Unit> bombers =
          BombardamentoMosca.raggiungibili(proData, player, t, c.bombTipo(), bombersUsed);
      final List<Unit> fighters =
          BombardamentoMosca.raggiungibili(proData, player, t, c.scortaTipo(), out);
      out.addAll(
          fighters.subList(0, voluti(bombers.size(), intercettori(player, t), fighters.size())));
    }
    final Set<String> ids = new LinkedHashSet<>();
    out.forEach(u -> ids.add(u.getId().toString()));
    TENUTI.put(player.getName(), Map.entry(round, Set.copyOf(ids)));
    return out;
  }

  /** The fighter is kept for the raids this turn: a safe fleet does not take it back. */
  static boolean tenuto(final GameState data, final GamePlayer player, final Unit plane) {
    final var kept = TENUTI.get(player.getName());
    return kept != null
        && kept.getKey() == data.getSequence().getRound()
        && attiva(data, player)
        && kept.getValue().contains(plane.getId().toString());
  }

  /** The sea zones with own carriers where the enemy wins as they stand: they take planes back. */
  static Set<Territory> flotteMinacciate(final ProData proData, final ProOddsCalculator calc) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Territory> out = new LinkedHashSet<>();
    if (!attiva(data, player)) {
      return out;
    }
    final List<Territory> zones =
        data.getMap().getTerritories().stream()
            .filter(Territory::isWater)
            .filter(
                z -> z.anyUnitsMatch(Matches.unitIsOwnedBy(player).and(Matches.unitIsCarrier())))
            .toList();
    if (zones.isEmpty()) {
      return out;
    }
    final Set<GamePlayer> enemies = new LinkedHashSet<>();
    data.getPlayerList().getPlayers().stream().filter(player::isAtWar).forEach(enemies::add);
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(zones, zones);
    for (final Territory z : zones) {
      final List<Unit> def =
          List.copyOf(
              z.getMatches(
                  Matches.isUnitAllied(player).and(Matches.unitIsSea().or(Matches.unitIsAir()))));
      final List<Unit> att = ForzaSbarco.minaccia(tm, z, enemies);
      if (!att.isEmpty()
          && ForzaSbarco.vittoria(proData, calc, z, att, def)
              > ScortaMinaccia.Config.get().soglia()) {
        out.add(z);
      }
    }
    return out;
  }

  // ==================================================================== non-combat move

  /**
   * The free fighters fly to the bases of the escort. {@code busy}: the planes the other rules
   * moved or keep; {@code beach}: those that defend a beachhead. Returns the fighters in position
   * (Hard leaves them there). Never throws.
   */
  static Set<Unit> basi(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Set<Unit> busy,
      final Set<Unit> beach) {
    final Set<Unit> held = new LinkedHashSet<>();
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!attiva(data, player)
        || !BombardamentoGermania.inGuerra(data, player)
        || data.getSequence().getRound() < BombardieriPresto.basiDalRound(data, player)) {
      return held;
    }
    try {
      final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
      final var type = data.getUnitTypeList().getUnitType(c.scortaTipo());
      final var bomber = data.getUnitTypeList().getUnitType(c.bombTipo());
      if (type.isEmpty() || bomber.isEmpty()) {
        return held;
      }
      // the defended targets a bomber raids next turn from where it is now
      final Map<Territory, Integer> targets = new LinkedHashMap<>();
      int wanted = 0;
      for (final BombardamentoGermania.Bersaglio b : BombardamentoGermania.bersagli(data, player)) {
        final Territory t = b.territorio();
        final int n = intercettori(player, t);
        final int back = ritorno(data, player, t);
        final boolean raid =
            BombardamentoGermania.proprie(data, player, c.bombTipo()).stream()
                .anyMatch(
                    u -> {
                      final Territory at = dove(data, u);
                      return at != null && copre(data, at, t, back, Portata.movimento(data, u, at));
                    });
        if (n > 0 && raid) {
          targets.put(t, back);
          wanted += n;
        }
      }
      if (targets.isEmpty()) {
        return held;
      }
      final Map<Territory, Integer> covers = new LinkedHashMap<>();
      for (final Territory x : data.getMap().getTerritories()) {
        if (x.isWater()
            || !Matches.airCanLandOnThisAlliedNonConqueredLandTerritory(player).test(x)) {
          continue;
        }
        final int range = Portata.movimento(data, player, type.get(), x);
        int n = 0;
        for (final var t : targets.entrySet()) {
          n += copre(data, x, t.getKey(), t.getValue(), range) ? 1 : 0;
        }
        if (n > 0) {
          covers.put(x, n);
        }
      }
      // the most targets first, then the safest
      final Map<Territory, Double> risk = new LinkedHashMap<>();
      covers.keySet().forEach(x -> risk.put(x, BombardamentoGermania.rischio(proData, calc, x)));
      final List<Territory> bases =
          covers.keySet().stream()
              .filter(x -> risk.get(x) < c.sogliaBase())
              .sorted(
                  Comparator.comparingInt((Territory x) -> -covers.get(x))
                      .thenComparingDouble(risk::get)
                      .thenComparing(Territory::getName))
              .toList();

      final Set<Unit> atSea = ScortaMinaccia.cacciaLiberi(proData, calc);
      final Set<Unit> capital = AereiSpiaggia.perLaCapitale(proData, calc, player);
      final JsonObject why = new JsonObject();
      final JsonArray moves = new JsonArray();
      final Map<Unit, Territory> free = new LinkedHashMap<>();
      int ready = 0;
      for (final Unit u : BombardamentoGermania.proprie(data, player, c.scortaTipo())) {
        final Territory at = dove(data, u);
        if (at == null) {
          continue;
        }
        // in position on land that does not hold: it looks for a safe base like the others
        if (bases.contains(at) || (covers.containsKey(at) && beach.contains(u))) {
          ready++;
          held.add(u);
        } else if (beach.contains(u)) {
          conta(why, "testa_di_ponte");
        } else if (capital.contains(u)) {
          conta(why, "capitale");
        } else if (at.isWater() && !atSea.contains(u)) {
          conta(why, "flotta");
        } else if (!at.isWater() && busy.contains(u)) {
          conta(why, "altra_regola");
        } else {
          free.put(u, at);
        }
      }
      for (final var e : free.entrySet()) {
        if (ready >= wanted) {
          conta(why, "gia_abbastanza");
          continue;
        }
        final Unit u = e.getKey();
        boolean done = false;
        for (final Territory x : bases) {
          final Optional<Route> r =
              data.getMap()
                  .getRouteForUnit(
                      e.getValue(),
                      x,
                      ProMatches.territoryCanMoveAirUnits(data, player, false),
                      u,
                      player);
          if (r.isPresent()
              && r.get().numberOfSteps() <= u.getMovementLeft().intValue()
              && del.performMove(new MoveDescription(List.of(u), r.get())).isEmpty()) {
            held.add(u);
            ready++;
            moves.add(e.getValue().getName() + " > " + x.getName());
            done = true;
            break;
          }
        }
        if (!done) {
          conta(why, bases.isEmpty() ? "nessuna_base" : "base_lontana");
        }
      }
      final JsonObject row = new JsonObject();
      row.addProperty("caccia_voluti", wanted);
      row.addProperty("caccia_in_posizione", ready);
      row.add("spostati", moves);
      row.add("fermi", why);
      final JsonArray b = new JsonArray();
      bases.forEach(x -> b.add(x.getName()));
      row.add("basi_sicure", b);
      row.addProperty("basi_a_rischio", covers.size() - bases.size());
      LeveAlleatiForti.registra(
          data,
          player,
          LeveAlleatiForti.TIPO_BOMBARDAMENTO,
          "FORTI_BOMB_SCORTA",
          "caccia liberi verso la base da cui accompagnano i bombardieri",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] SCORTA BOMBARDIERI: " + e);
    }
    return held;
  }

  private static void conta(final JsonObject o, final String key) {
    o.addProperty(key, (o.has(key) ? o.get(key).getAsInt() : 0) + 1);
  }

  private static @Nullable Territory dove(final GameState data, final Unit u) {
    return data.getMap().getTerritories().stream()
        .filter(t -> t.getUnits().contains(u))
        .findFirst()
        .orElse(null);
  }

  /** The steps from {@code target} to the nearest allied land; -1 without one. */
  static int ritorno(final GameState data, final GamePlayer player, final Territory target) {
    int best = -1;
    for (final Territory x : data.getMap().getTerritories()) {
      if (!x.isWater() && Matches.airCanLandOnThisAlliedNonConqueredLandTerritory(player).test(x)) {
        final int d = data.getMap().getDistance(target, x);
        if (d >= 1 && (best < 0 || d < best)) {
          best = d;
        }
      }
    }
    return best;
  }

  /** From {@code from} a plane reaches {@code target} and the land {@code back} steps from it. */
  static boolean copre(
      final GameState data,
      final Territory from,
      final Territory target,
      final int back,
      final int range) {
    final int d = data.getMap().getDistance(from, target);
    return back >= 1 && d >= 1 && d + back <= range;
  }
}
