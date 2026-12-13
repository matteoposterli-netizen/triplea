package org.triplea.proplus.autoplay;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import java.util.List;
import java.util.Set;

/**
 * Step ALLEATI FORTI: what the block {@code forti} of {@code riepilogo.json} needs from the board,
 * every configuration, at the end of each round: the Russian land units in Novgorod, the owner of
 * Norway, the bombing raids of the British and the Americans on Germany and Western Germany in the
 * round (battle records of type BOMBING_RAID), the bombers of the two nations and the damage on the
 * two German factories.
 */
final class MonitorForti {
  static final String RUSSIA = "Russians";
  static final String FORTEZZA = "Novgorod";
  static final String NORVEGIA = "Norway";
  static final Set<String> BOMBARDIERI = Set.of("British", "Americans");
  static final List<String> BERSAGLI = List.of("Germany", "Western Germany");

  private final GameData data;

  MonitorForti(final GameData data) {
    this.data = data;
  }

  JsonObject snapshot(final JsonArray roundBattles) {
    final JsonObject json = new JsonObject();
    final Territory fortress = data.getMap().getTerritoryOrNull(FORTEZZA);
    json.addProperty(
        "russi_novgorod",
        fortress == null
            ? 0
            : fortress
                .getMatches(
                    Matches.unitIsLand()
                        .and(Matches.unitIsNotInfrastructure())
                        .and(u -> RUSSIA.equals(u.getOwner().getName())))
                .size());
    json.addProperty("novgorod_di", fortress == null ? "?" : fortress.getOwner().getName());
    final Territory norway = data.getMap().getTerritoryOrNull(NORVEGIA);
    json.addProperty("norvegia_di", norway == null ? "?" : norway.getOwner().getName());
    int raids = 0;
    for (final JsonElement e : roundBattles) {
      final JsonObject b = e.getAsJsonObject();
      // the record's type is Lombok's toString: "IBattle.BattleType.BOMBING_RAID(type=...)"
      if (b.get("tipo").getAsString().contains("BOMBING_RAID")
          && BOMBARDIERI.contains(b.get("attaccante").getAsString())
          && BERSAGLI.contains(b.get("territorio").getAsString())) {
        raids++;
      }
    }
    json.addProperty("incursioni_germania", raids);
    int bombers = 0;
    for (final Territory t : data.getMap().getTerritories()) {
      bombers +=
          t.getMatches(
                  u ->
                      "bomber".equals(u.getType().getName())
                          && BOMBARDIERI.contains(u.getOwner().getName()))
              .size();
    }
    json.addProperty("bombardieri_alleati", bombers);
    int damage = 0;
    for (final String n : BERSAGLI) {
      final Territory t = data.getMap().getTerritoryOrNull(n);
      if (t != null) {
        damage += t.getUnits().stream().mapToInt(Unit::getUnitDamage).sum();
      }
    }
    json.addProperty("danno_fabbriche_germania", damage);
    return json;
  }
}
