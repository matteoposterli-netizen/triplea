package org.triplea.proplus.autoplay;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.OriginalOwnerTracker;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Step P16: what the block {@code p16} of {@code riepilogo.json} needs from the board, every
 * configuration: per round the German land units in the originally Russian territories (the
 * definition of {@link MonitorP13}) and the fast ones among them (armour, mechanized infantry), the
 * Russian land units, the owners of Germany, Western Germany and France, the wars of Germany and
 * Italy on Russia; the round and the step's player of the first war of each (who declared it).
 */
final class MonitorP16 {
  static final String GERMANIA = "Germans";
  static final String ITALIA = "Italians";
  static final String RUSSIA = "Russians";
  static final Set<String> VELOCI = Set.of("armour", "mech_infantry");
  static final List<String> OVEST = List.of("Germany", "Western Germany", "France");

  private final GameData data;
  private int warGermanyRound;
  private String warGermanyBy = "";
  private int warItalyRound;
  private String warItalyBy = "";

  MonitorP16(final GameData data) {
    this.data = data;
  }

  void afterStep(final String player, final int round) {
    final GamePlayer ru = data.getPlayerList().getPlayerId(RUSSIA);
    if (ru == null) {
      return;
    }
    final GamePlayer de = data.getPlayerList().getPlayerId(GERMANIA);
    final GamePlayer it = data.getPlayerList().getPlayerId(ITALIA);
    if (warGermanyRound == 0 && de != null && de.isAtWar(ru)) {
      warGermanyRound = round;
      warGermanyBy = player;
    }
    if (warItalyRound == 0 && it != null && it.isAtWar(ru)) {
      warItalyRound = round;
      warItalyBy = player;
    }
  }

  JsonObject snapshot() {
    final JsonObject json = new JsonObject();
    int east = 0;
    int eastFast = 0;
    int russians = 0;
    final Predicate<Unit> land = Matches.unitIsLand().and(Matches.unitIsNotInfrastructure());
    for (final Territory t : data.getMap().getTerritories()) {
      if (t.isWater()) {
        continue;
      }
      russians += t.getMatches(land.and(u -> RUSSIA.equals(u.getOwner().getName()))).size();
      final boolean russian =
          OriginalOwnerTracker.getOriginalOwner(t)
              .map(p -> RUSSIA.equals(p.getName()))
              .orElse(false);
      if (russian) {
        for (final Unit u : t.getMatches(land.and(u -> GERMANIA.equals(u.getOwner().getName())))) {
          east++;
          if (VELOCI.contains(u.getType().getName())) {
            eastFast++;
          }
        }
      }
    }
    json.addProperty("tedeschi_est", east);
    json.addProperty("tedeschi_est_veloci", eastFast);
    json.addProperty("russi", russians);
    final JsonObject owners = new JsonObject();
    for (final String n : OVEST) {
      final Territory t = data.getMap().getTerritoryOrNull(n);
      if (t != null) {
        owners.addProperty(n, t.getOwner().getName());
      }
    }
    json.add("proprietari", owners);
    json.addProperty("guerra_germania_round", warGermanyRound);
    json.addProperty("guerra_germania_da", warGermanyBy);
    json.addProperty("guerra_italia_round", warItalyRound);
    json.addProperty("guerra_italia_da", warItalyBy);
    return json;
  }
}
