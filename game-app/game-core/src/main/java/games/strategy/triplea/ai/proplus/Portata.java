package games.strategy.triplea.ai.proplus;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.Properties;
import games.strategy.triplea.delegate.Matches;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Step PORTATA (21/12, Matteo: "il +1 dei porti va contato in tutti i ragionamenti"): the movement
 * a unit has in a turn that starts in a territory, the facilities' bonus included exactly as {@code
 * MoveDelegate.giveBonusMovementToUnits} gives it at the start of the move: allied givers (not
 * disabled, not on board) in the same territory; for a sea unit also the land givers next to its
 * zone (the harbour), for a land unit the sea givers next to its land. The best bonus counts; a
 * negative one never below zero movement. Every estimate of the levers that asks "how far can it go
 * from there" uses it; the real moves always had the bonus (the engine gives it).
 */
public final class Portata {
  private Portata() {}

  /** The bonus {@code unit} gets starting a turn in {@code t} (0 without one). */
  public static int bonus(final GameState data, final Unit unit, final Territory t) {
    final GamePlayer player = unit.getOwner();
    if (t == null
        || !Properties.getUnitsMayGiveBonusMovement(data.getProperties())
        || !Matches.unitCanBeGivenBonusMovementByFacilitiesInItsTerritory(t, player).test(unit)) {
      return 0;
    }
    final List<Unit> givers = new ArrayList<>(t.getUnits());
    if (Matches.unitIsSea().test(unit)) {
      for (final Territory n : data.getMap().getNeighbors(t, Matches.territoryIsLand())) {
        n.getUnits().stream().filter(Matches.unitIsLand()).forEach(givers::add);
      }
    } else if (Matches.unitIsLand().test(unit)) {
      for (final Territory n : data.getMap().getNeighbors(t, Matches.territoryIsWater())) {
        n.getUnits().stream().filter(Matches.unitIsSea()).forEach(givers::add);
      }
    }
    int best = Integer.MIN_VALUE;
    for (final Unit g : givers) {
      if (g == unit
          || !Matches.alliedUnit(player).test(g)
          || Matches.unitIsDisabled().test(g)
          || Matches.unitIsBeingTransported().test(g)) {
        continue;
      }
      final int b = g.getUnitAttachment().getGivesMovement().getInt(unit.getType());
      if (b != 0 && b > best) {
        best = b;
      }
    }
    if (best == Integer.MIN_VALUE) {
      return 0;
    }
    return Math.max(best, -unit.getUnitAttachment().getMovement(player));
  }

  /** The movement of {@code unit} in a turn that starts in {@code t}: its own + the bonus there. */
  public static int movimento(final GameState data, final Unit unit, final Territory t) {
    return Math.max(
        0, unit.getUnitAttachment().getMovement(unit.getOwner()) + bonus(data, unit, t));
  }

  /** The movement of a unit of {@code type} of {@code player} starting a turn in {@code t}. */
  public static int movimento(
      final GameState data, final GamePlayer player, final UnitType type, final Territory t) {
    final Optional<Unit> sample = type.createTemp(1, player).stream().findFirst();
    return sample
        .map(u -> movimento(data, u, t))
        .orElse(type.getUnitAttachment().getMovement(player));
  }
}
