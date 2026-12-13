package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonObject;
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
import games.strategy.triplea.delegate.data.PlaceableUnits;
import games.strategy.triplea.delegate.remote.IAbstractPlaceDelegate;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * Step ALLEATI FORTI, rule {@link StrategaInterruttori#LENINGRADO_FORTEZZA} (the data's nation:
 * Russia). From round {@code dal_round} to {@code al_round}, while the fortress (Novgorod) is
 * Russian: in the non-combat move, before Hard's, every Russian land unit able to defend within
 * {@code distanza_raccolta} land steps of the fortress (the capital's excluded) moves to it, or as
 * far towards it as it can this turn; at the placement, before Hard's, the land units of {@code
 * tipi_piazzamento} bought are placed in the fortress' factory (within its limit); the units in the
 * fortress stay out of Hard's attacks and moves. In every round at war with the data's enemy, after
 * Hard's combat move: the extra attacks on the ISOLATED Axis stacks (Axis land TUV in the
 * neighbouring Axis territories at most {@code sostegno_massimo} x the stack's) within {@code
 * distanza_massima} land steps of Russian land, with the Russian land units Hard did not move
 * (never those of the capital, nor the fortress' during the window), executed at a win of at least
 * {@code soglia_vittoria_pct} and an Axis TUV killed of at least {@code rapporto_tuv} x the Russian
 * TUV lost (the rule of step P15). Off: nothing.
 */
public final class LeningradoFortezza {
  private LeningradoFortezza() {}

  public static boolean attivo(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return player != null
        && LeveAlleatiForti.Config.get().fortezzaNazione().equals(player.getName())
        && LeveAlleatiForti.accesa(data, player, StrategaInterruttori.LENINGRADO_FORTEZZA);
  }

  /** The window of the stack (pure rule). */
  static boolean finestra(final int round, final int from, final int to, final boolean owned) {
    return owned && round >= from && round <= to;
  }

  static Optional<Territory> fortezza(final GameState data, final GamePlayer player) {
    final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
    final Territory t = data.getMap().getTerritoryOrNull(c.fortezza());
    if (t == null
        || !t.isOwnedBy(player)
        || !finestra(
            data.getSequence().getRound(), c.fortezzaDal(), c.fortezzaAl(), t.isOwnedBy(player))) {
      return Optional.empty();
    }
    return Optional.of(t);
  }

  private static Predicate<Unit> difensore(final GamePlayer player) {
    return Matches.unitIsOwnedBy(player)
        .and(Matches.unitIsLand())
        .and(Matches.unitIsNotInfrastructure())
        .and(u -> u.getUnitAttachment().getDefense(player) > 0);
  }

  /**
   * The turns in which the fortress was left to Hard (enemy win at least {@code
   * soglia_ritirata_pct}): game identity, nation, round. Read by the placement of the same turn.
   */
  private static final Set<String> RITIRATE = ConcurrentHashMap.newKeySet();

  private static String chiave(final GameState data, final GamePlayer player) {
    return System.identityHashCode(data)
        + "|"
        + player.getName()
        + "|"
        + data.getSequence().getRound();
  }

  /** The retreat (pure rule): the enemy's estimated win on the stack at least the threshold. */
  static boolean ritirata(final double enemyWin, final double threshold) {
    return enemyWin >= threshold;
  }

  /** In the window: the own land units in the fortress (out of Hard's attacks and moves). */
  public static Set<Unit> trattenute(final GameState data, final GamePlayer player) {
    if (!attivo(data, player) || RITIRATE.contains(chiave(data, player))) {
      return Set.of();
    }
    return fortezza(data, player)
        .map(t -> (Set<Unit>) new LinkedHashSet<>(t.getMatches(difensore(player))))
        .orElse(Set.of());
  }

  // ================================================================================== stack

  /**
   * Non-combat move before Hard's: the gathering at the fortress. Returns the units moved and those
   * already there (Hard leaves them). Never throws.
   */
  public static Set<Unit> raccolta(
      final ProData proData, final ProOddsCalculator calc, final IMoveDelegate del) {
    final Set<Unit> held = new LinkedHashSet<>();
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      final Optional<Territory> fort = fortezza(data, player);
      if (fort.isEmpty()) {
        return held;
      }
      final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
      final Territory f = fort.get();
      final Optional<Territory> capital = LeveP15.capitale(data, player);
      final int before = f.getMatches(difensore(player)).size();
      // step ALLEATI FORTI, calibration: a stack the enemy takes anyway is left to Hard
      final double threat = vittoriaNemica(proData, calc, f, player);
      if (ritirata(threat, c.sogliaRitirata())) {
        RITIRATE.add(chiave(data, player));
        final JsonObject row = new JsonObject();
        row.addProperty("fortezza", f.getName());
        row.addProperty("unita", before);
        row.addProperty("vittoria_nemica_pct", LeveAlleatiForti.r1(threat));
        row.addProperty("soglia_pct", c.sogliaRitirata());
        LeveAlleatiForti.registra(
            data,
            player,
            LeveAlleatiForti.TIPO_FORTEZZA,
            "FORTI_FORTEZZA_RITIRATA",
            "fortezza lasciata a Hard: il nemico la prende comunque",
            row);
        return held;
      }
      final Predicate<Territory> through =
          t ->
              !t.isWater()
                  && Matches.isTerritoryAllied(player).test(t)
                  && !t.anyUnitsMatch(Matches.enemyUnit(player));
      final Predicate<Unit> mobile =
          difensore(player)
              .and(Matches.unitHasMovementLeft())
              .and(u -> !u.getWasInCombat())
              .and(u -> u.getTransportedBy() == null);
      int arrived = 0;
      int towards = 0;
      final List<String> refused = new ArrayList<>();
      final List<Territory> sources = new ArrayList<>();
      for (final Territory from : data.getMap().getTerritories()) {
        if (from.equals(f) || !through.test(from) || capital.map(from::equals).orElse(false)) {
          continue;
        }
        final int d = data.getMap().getLandDistance(from, f);
        if (d >= 1 && d <= c.distanzaRaccolta()) {
          sources.add(from);
        }
      }
      sources.sort(Comparator.comparing(Territory::getName));
      for (final Territory from : sources) {
        for (final Unit u : from.getMatches(mobile)) {
          final Optional<Route> r = data.getMap().getRouteForUnit(from, f, through, u, player);
          if (r.isEmpty()) {
            continue;
          }
          final int left = u.getMovementLeft().intValue();
          final Route route;
          if (r.get().numberOfSteps() <= left) {
            route = r.get();
          } else {
            final List<Territory> all = r.get().getAllTerritories();
            route = new Route(all.subList(0, left + 1));
          }
          final Optional<String> err = del.performMove(new MoveDescription(List.of(u), route));
          if (err.isPresent()) {
            refused.add(u.getType().getName() + ": " + err.get());
            continue;
          }
          held.add(u);
          if (route.getEnd().equals(f)) {
            arrived++;
          } else {
            towards++;
          }
        }
      }
      final List<Unit> now = f.getMatches(difensore(player));
      held.addAll(now);
      final JsonObject row = new JsonObject();
      row.addProperty("fortezza", f.getName());
      row.addProperty("unita_prima", before);
      row.addProperty("arrivate", arrived);
      row.addProperty("avvicinate", towards);
      row.addProperty("unita_dopo", now.size());
      row.addProperty("obiettivo", c.obiettivoUnita());
      if (!refused.isEmpty()) {
        row.addProperty("rifiutate", String.join("; ", refused));
      }
      // the enemy's best attack next turn on the stack (diagnostics only)
      try {
        final LeveItalia.Minaccia m = LeveItalia.minaccia(proData, calc, f);
        row.addProperty(
            "vittoria_nemica_pct",
            LeveAlleatiForti.r1(
                m.vuota()
                    ? 0
                    : LeveItalia.vittoria(proData, calc, f, m, LeveP15.difensori(f, player))));
        row.addProperty("attaccanti_possibili", m.attaccanti().size());
      } catch (final RuntimeException e) {
        row.addProperty("vittoria_nemica_pct", -1);
      }
      LeveAlleatiForti.registra(
          data,
          player,
          LeveAlleatiForti.TIPO_FORTEZZA,
          "FORTI_FORTEZZA_RACCOLTA",
          "raccolta a " + f.getName(),
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] ALLEATI FORTI, raccolta della fortezza: " + e);
    }
    return held;
  }

  /** The enemy's best attack next turn on the stack, win percent (0 with no attacker). */
  private static double vittoriaNemica(
      final ProData proData, final ProOddsCalculator calc, final Territory f, final GamePlayer p) {
    final LeveItalia.Minaccia m = LeveItalia.minaccia(proData, calc, f);
    return m.vuota() ? 0 : LeveItalia.vittoria(proData, calc, f, m, LeveP15.difensori(f, p));
  }

  /** Placement before Hard's: the bought land units of the data's types in the fortress. */
  public static void piazzamento(final ProData proData, final IAbstractPlaceDelegate del) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      final Optional<Territory> fort = fortezza(data, player);
      if (fort.isEmpty()
          || !fort.get().anyUnitsMatch(Matches.unitCanProduceUnits())
          || RITIRATE.contains(chiave(data, player))) {
        return;
      }
      final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
      final Territory f = fort.get();
      final List<Unit> hand =
          new ArrayList<>(
              player
                  .getUnitCollection()
                  .getMatches(u -> c.tipiPiazzamento().contains(u.getType().getName())));
      if (hand.isEmpty()) {
        return;
      }
      final PlaceableUnits placeable = del.getPlaceableUnits(hand, f);
      if (placeable.isError()) {
        return;
      }
      final int max = placeable.getMaxUnits() < 0 ? Integer.MAX_VALUE : placeable.getMaxUnits();
      final List<Unit> can = new ArrayList<>(placeable.getUnits());
      can.retainAll(hand);
      can.sort(
          Comparator.comparingInt((Unit u) -> c.tipiPiazzamento().indexOf(u.getType().getName()))
              .thenComparing(u -> u.getId().toString()));
      int placed = 0;
      for (final Unit u : can.subList(0, Math.min(max, can.size()))) {
        if (del.placeUnits(List.of(u), f, IAbstractPlaceDelegate.BidMode.NOT_BID).isEmpty()) {
          placed++;
        }
      }
      final JsonObject row = new JsonObject();
      row.addProperty("fortezza", f.getName());
      row.addProperty("in_mano", hand.size());
      row.addProperty("posti", max == Integer.MAX_VALUE ? -1 : max);
      row.addProperty("piazzate", placed);
      LeveAlleatiForti.registra(
          data,
          player,
          LeveAlleatiForti.TIPO_FORTEZZA,
          "FORTI_FORTEZZA_PIAZZATE",
          "unita' piazzate nella fortezza",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] ALLEATI FORTI, piazzamento nella fortezza: " + e);
    }
  }

  // ========================================================================= counterattack

  /** Isolated (pure rule): the neighbours' support at most {@code max} x the stack's TUV. */
  static boolean isolato(final int stackTuv, final int supportTuv, final double max) {
    return stackTuv > 0 && supportTuv <= max * stackTuv;
  }

  /** The isolated Axis stacks near Russian land, biggest first. */
  static List<Territory> bersagli(final ProData proData, final GamePlayer player) {
    final GameState data = proData.getData();
    final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
    final Predicate<Unit> axisLand =
        Matches.unitIsLand().and(Matches.unitIsNotInfrastructure()).and(Matches.enemyUnit(player));
    final Map<Territory, Integer> tuv = new LinkedHashMap<>();
    final List<Territory> own = new ArrayList<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater() && t.isOwnedBy(player)) {
        own.add(t);
      }
    }
    for (final Territory t : data.getMap().getTerritories()) {
      if (!UcrainaContrattacco.dellAsse(data, player, t)) {
        continue;
      }
      final List<Unit> stack = t.getMatches(axisLand);
      if (stack.isEmpty()) {
        continue;
      }
      boolean near = false;
      for (final Territory o : own) {
        final int d = data.getMap().getLandDistance(o, t);
        if (d >= 1 && d <= c.contrDistanza()) {
          near = true;
          break;
        }
      }
      if (!near) {
        continue;
      }
      final int stackTuv = LeveP15.tuv(proData, stack);
      int support = 0;
      for (final Territory n : data.getMap().getNeighbors(t, Matches.territoryIsLand())) {
        if (UcrainaContrattacco.dellAsse(data, player, n)) {
          support += LeveP15.tuv(proData, n.getMatches(axisLand));
        }
      }
      if (isolato(stackTuv, support, c.contrSostegno())) {
        tuv.put(t, stackTuv);
      }
    }
    final List<Territory> out = new ArrayList<>(tuv.keySet());
    out.sort(
        Comparator.comparingInt((Territory t) -> -tuv.get(t)).thenComparing(Territory::getName));
    return out;
  }

  /** After Hard's combat move: the extra attacks on the isolated stacks. Never throws. */
  public static Set<Unit> contrattacco(
      final ProData proData, final ProOddsCalculator calc, final IMoveDelegate del) {
    final Set<Unit> moved = new LinkedHashSet<>();
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      final LeveAlleatiForti.Config c = LeveAlleatiForti.Config.get();
      final GamePlayer enemy = data.getPlayerList().getPlayerId(c.fortezzaNemico());
      if (enemy == null || !player.isAtWar(enemy)) {
        return moved;
      }
      final Territory capital = LeveP15.capitale(data, player).orElse(null);
      final Set<Unit> fortress = new LinkedHashSet<>(trattenute(data, player));
      int done = 0;
      for (final Territory target : bersagli(proData, player)) {
        if (target.anyUnitsMatch(
            Matches.unitIsOwnedBy(player).and(Matches.unitIsNotInfrastructure()))) {
          continue; // already attacked by Hard
        }
        final List<Unit> defenders = target.getMatches(Matches.enemyUnit(player));
        final List<Unit> fighting =
            defenders.stream().filter(Matches.unitIsNotInfrastructure()).toList();
        final Map<Unit, Route> routes = new HashMap<>();
        final List<Unit> outside = new ArrayList<>();
        final List<Unit> inside = new ArrayList<>();
        final Set<Unit> used = new LinkedHashSet<>(moved);
        used.addAll(fortress);
        UcrainaContrattacco.candidati(data, player, target, capital, used, routes, outside, inside);
        final JsonObject row = new JsonObject();
        row.addProperty("bersaglio", target.getName());
        row.addProperty("proprietario", target.getOwner().getName());
        row.addProperty("difensori", fighting.size());
        row.addProperty("tuv_difensori", LeveP15.tuv(proData, fighting));
        row.addProperty("candidati", outside.size());
        if (outside.isEmpty()) {
          continue;
        }
        final List<Unit> force = new ArrayList<>();
        UcrainaContrattacco.Stima est = new UcrainaContrattacco.Stima(0, 0, 0);
        for (int i = 0; i < outside.size(); i++) {
          force.add(outside.get(i));
          final boolean last = i == outside.size() - 1;
          if (force.size() < Math.min(fighting.size(), outside.size()) && !last) {
            continue;
          }
          est = UcrainaContrattacco.stima(proData, calc, target, force, defenders);
          if (est.vittoria() >= c.contrSufficiente()) {
            break;
          }
        }
        row.addProperty("unita", force.size());
        row.addProperty("vittoria_stimata", LeveAlleatiForti.r1(est.vittoria()));
        row.addProperty("tuv_asse_ucciso_stimato", LeveAlleatiForti.r1(est.ucciso()));
        row.addProperty("tuv_russo_perso_stimato", LeveAlleatiForti.r1(est.perso()));
        if (!LeveP15.esegue(
            est.vittoria(), est.ucciso(), est.perso(), c.contrSoglia(), c.contrRapporto())) {
          row.addProperty(
              "motivo",
              est.vittoria() < c.contrSoglia()
                  ? "vittoria stimata sotto la soglia"
                  : "scambio di TUV sfavorevole");
          LeveAlleatiForti.registra(
              data,
              player,
              LeveAlleatiForti.TIPO_CONTRATTACCO,
              "FORTI_CONTR_RINUNCIA",
              row.get("motivo").getAsString(),
              row);
          continue;
        }
        int sent = 0;
        for (final Unit u : force) {
          if (del.performMove(new MoveDescription(List.of(u), routes.get(u))).isEmpty()) {
            moved.add(u);
            sent++;
          }
        }
        row.addProperty("mosse", sent);
        if (sent > 0) {
          done++;
        }
        LeveAlleatiForti.registra(
            data,
            player,
            LeveAlleatiForti.TIPO_CONTRATTACCO,
            sent > 0 ? "FORTI_CONTR_ESEGUITO" : "FORTI_CONTR_RINUNCIA",
            sent > 0 ? "contrattacco su uno stack isolato" : "mosse rifiutate dal motore",
            row);
      }
      if (done > 0) {
        ProLogger.info("[Pro+] ALLEATI FORTI: " + done + " contrattacchi su stack isolati");
      }
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] ALLEATI FORTI, contrattacco: " + e);
    }
    return moved;
  }
}
