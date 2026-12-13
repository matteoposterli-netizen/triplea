package games.strategy.triplea.ai.pro;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.data.ProOtherMoveOptions;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.move.validation.MoveValidator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Pro+ (fix "non combattenti soli", from Matteo's game of 12/12: 3 Italian AA guns alone in
 * Belarus, next to Russian armies; the round before 1 Italian AA gun alone lost in Smolensk). Hard
 * moves the land units that cannot fight land units (defense 0: the AA guns of Europe 1940, which
 * are not infrastructure there) like any other land unit: as the cheapest "one defender" of a
 * border territory and to the territories of highest value, so they end alone at the front and the
 * enemy takes the territory and the units for free.
 *
 * <p>After every assignment of the non-combat move, each such own unit that would end in a
 * territory an enemy land attack can reach, either with no unit able to fight there or in a
 * territory Hard judged it cannot hold (factories excepted, like Hard's own AA rule), moves to the
 * reachable territory of highest value that is safe: no enemy land attack can reach it, or units
 * able to fight stay there and Hard judged it can be held. With no safe territory in reach the unit
 * stays where Hard put it.
 */
public final class ProNonCombatantGuard {

  /** A unit moved to safety: from the territory where Hard put it to {@code to}. */
  public record Move(Unit unit, Territory from, Territory to) {}

  private ProNonCombatantGuard() {}

  /** Own land units that cannot fight land units: not infrastructure, defense 0. */
  public static Predicate<Unit> nonCombatant(final GamePlayer player) {
    return Matches.unitIsOwnedBy(player)
        .and(Matches.unitIsLand())
        .and(Matches.unitIsNotInfrastructure())
        .and(u -> u.getUnitAttachment().getDefense(u.getOwner()) <= 0);
  }

  /** Units able to fight a land attack: not infrastructure, not sea, defense above 0. */
  static boolean fights(final Unit u) {
    return Matches.unitIsNotInfrastructure().test(u)
        && Matches.unitIsNotSea().test(u)
        && u.getUnitAttachment().getDefense(u.getOwner()) > 0;
  }

  /**
   * Moves the non-combatants to safety.
   *
   * @param options the territories each own non-combatant could reach, taken before the assignments
   *     (the assignments remove the units from the move options)
   * @param moveMap the non-combat assignments (changed: units moved to safety)
   * @param unassigned the units not assigned yet (changed: a unit moved to safety leaves it)
   */
  public static List<Move> apply(
      final ProData proData,
      final boolean isCombatMove,
      final Map<Unit, Set<Territory>> options,
      final Map<Territory, ProTerritory> moveMap,
      final Map<Unit, Set<Territory>> unassigned,
      final ProOtherMoveOptions enemyAttackOptions) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Map<Unit, Territory> placed = new LinkedHashMap<>();
    for (final Map.Entry<Territory, ProTerritory> e : moveMap.entrySet()) {
      for (final Unit u : e.getValue().getUnits()) {
        placed.put(u, e.getKey());
      }
    }
    final MoveValidator validator = new MoveValidator(data, !isCombatMove);
    final List<Move> moves = new ArrayList<>();
    for (final Map.Entry<Unit, Set<Territory>> e : options.entrySet()) {
      final Unit u = e.getKey();
      final Territory start = proData.getUnitTerritory(u);
      if (start == null) {
        continue;
      }
      final Territory end = placed.getOrDefault(u, start);
      if (end.isWater() || safe(moveMap, enemyAttackOptions, end, false)) {
        continue;
      }
      final Optional<Territory> to =
          bestSafe(
              proData,
              isCombatMove,
              validator,
              u,
              start,
              e.getValue(),
              moveMap,
              enemyAttackOptions);
      if (to.isEmpty() || to.get().equals(end)) {
        ProLogger.debug(u + " stays alone in " + end + ": no safe territory in reach");
        continue;
      }
      final ProTerritory from = moveMap.get(end);
      if (from != null) {
        from.getUnits().remove(u);
      }
      unassigned.remove(u);
      proData.getProTerritory(moveMap, to.get()).addUnit(u);
      placed.put(u, to.get());
      moves.add(new Move(u, end, to.get()));
      ProLogger.info(
          "Pro+ non-combatant " + u.getType().getName() + " moved from " + end + " to " + to.get());
    }
    return moves;
  }

  /**
   * {@code t} is safe for a non-combatant: no enemy land attack reaches it, or units able to fight
   * stay there and (when {@code destination}, or {@code t} has no factory) Hard judged it can be
   * held.
   */
  static boolean safe(
      final Map<Territory, ProTerritory> moveMap,
      final ProOtherMoveOptions enemyAttackOptions,
      final Territory t,
      final boolean destination) {
    if (!threatened(enemyAttackOptions, t)) {
      return true;
    }
    final ProTerritory pt = moveMap.get(t);
    if (pt == null || pt.getAllDefenders().stream().noneMatch(ProNonCombatantGuard::fights)) {
      return false;
    }
    if (pt.isCanHold()) {
      return true;
    }
    // Like Hard's AA rule: the units in a factory territory stay with its defense
    return !destination && ProMatches.territoryHasInfraFactoryAndIsLand().test(t);
  }

  /** An enemy attack with land units (the only ones that take a territory) can reach {@code t}. */
  static boolean threatened(final ProOtherMoveOptions enemyAttackOptions, final Territory t) {
    final ProTerritory max = enemyAttackOptions.getMax(t);
    if (max == null) {
      return false;
    }
    return max.getMaxUnits().stream().anyMatch(Matches.unitIsLand())
        || max.getMaxAmphibUnits().stream().anyMatch(Matches.unitIsLand());
  }

  private static Optional<Territory> bestSafe(
      final ProData proData,
      final boolean isCombatMove,
      final MoveValidator validator,
      final Unit u,
      final Territory start,
      final Collection<Territory> reachable,
      final Map<Territory, ProTerritory> moveMap,
      final ProOtherMoveOptions enemyAttackOptions) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Predicate<Territory> canMoveThrough =
        ProMatches.territoryCanMoveLandUnitsThrough(player, u, start, isCombatMove, List.of());
    Territory best = null;
    double bestValue = Double.NEGATIVE_INFINITY;
    final List<Territory> candidates = new ArrayList<>(reachable);
    if (!candidates.contains(start)) {
      candidates.add(start);
    }
    for (final Territory t : candidates) {
      if (t.isWater() || !safe(moveMap, enemyAttackOptions, t, true)) {
        continue;
      }
      if (!t.equals(start)) {
        final Optional<Route> route =
            data.getMap().getRouteForUnit(start, t, canMoveThrough, u, player);
        if (route.isEmpty()
            || !validator
                .validateMove(new MoveDescription(List.of(u), route.get()), player)
                .isMoveValid()) {
          continue;
        }
      }
      final ProTerritory pt = moveMap.get(t);
      double value = pt == null ? 0 : pt.getValue();
      // Spread them: a territory that already has an AA gun is worth less (as in Hard's AA rule)
      if (pt != null
          && pt.getAllDefenders().stream()
              .anyMatch(x -> x != u && Matches.unitIsAaForAnything().test(x))) {
        value = value > 0 ? value * 0.5 : value - 1;
      }
      if (value > bestValue) {
        bestValue = value;
        best = t;
      }
    }
    return Optional.ofNullable(best);
  }
}
