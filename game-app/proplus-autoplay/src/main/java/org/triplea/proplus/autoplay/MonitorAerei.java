package org.triplea.proplus.autoplay;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * SPIAGGIA COMUNE (read only): the planes of the western Allies per round: where they are at the
 * end of the non-combat move and where they flew in the combat move.
 */
final class MonitorAerei {
  static final List<String> NAZIONI = List.of("Americans", "British", "French");

  private final GameData data;
  private final Map<String, String> before = new HashMap<>();
  private final Map<Integer, JsonObject> perRound = new TreeMap<>();

  MonitorAerei(final GameData data) {
    this.data = data;
  }

  private Map<String, String> posizioni(final String player) {
    final Map<String, String> out = new HashMap<>();
    for (final Territory t : data.getMap().getTerritories()) {
      for (final Unit u : t.getMatches(Matches.unitIsAir())) {
        if (player.equals(u.getOwner().getName())) {
          out.put(u.getId().toString() + "|" + u.getType().getName(), t.getName());
        }
      }
    }
    return out;
  }

  private static JsonObject perLuogo(final Map<String, String> where) {
    final Map<String, Map<String, Integer>> m = new TreeMap<>();
    where.forEach(
        (k, t) ->
            m.computeIfAbsent(t, x -> new TreeMap<>())
                .merge(k.substring(k.indexOf('|') + 1), 1, Integer::sum));
    final JsonObject out = new JsonObject();
    m.forEach(
        (t, types) -> {
          final JsonObject o = new JsonObject();
          types.forEach(o::addProperty);
          out.add(t, o);
        });
    return out;
  }

  void beforeStep(final String step, final String player) {
    if (NAZIONI.contains(player) && GameStep.isCombatMoveStepName(step)) {
      before.clear();
      before.putAll(posizioni(player));
    }
  }

  void afterStep(final String step, final String player, final int round) {
    if (!NAZIONI.contains(player)) {
      return;
    }
    final boolean combat = GameStep.isCombatMoveStepName(step);
    if (!combat && !GameStep.isNonCombatMoveStepName(step)) {
      return;
    }
    final Map<String, String> now = posizioni(player);
    if (combat) {
      now.entrySet().removeIf(e -> e.getValue().equals(before.get(e.getKey())));
    }
    final JsonObject o = perRound.computeIfAbsent(round, r -> new JsonObject());
    if (!o.has(player)) {
      o.add(player, new JsonObject());
    }
    o.getAsJsonObject(player).add(combat ? "attacco" : "fermi", perLuogo(now));
  }

  JsonObject snapshot(final int round) {
    final JsonObject o = perRound.get(round);
    return o == null ? new JsonObject() : o.deepCopy();
  }
}
