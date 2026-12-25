package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.Matches;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * SBARCO INSIEME (25/12, Matteo), switch {@code sbarco_insieme_r5}, off, in no box, data {@link
 * SbarcoUk#RESOURCE}: the USA and the UK land on the same beach in the same round, before the enemy
 * moves. The UK prepares and buys as in {@link SbarcoUk}, with one more turn of transports, and
 * follows with {@link SbarcoComune}. The USA land only where the beach then holds the counterattack
 * with the UK's troops too; without one they wait, a limited number of rounds.
 */
final class SbarcoInsieme {
  private final ProData proData;
  private final ProOddsCalculator calc;
  private final SbarcoConcentrato.Stato st;
  private final boolean attivo;
  private final Map<String, Boolean> noti = new HashMap<>();

  SbarcoInsieme(
      final ProData proData, final ProOddsCalculator calc, final SbarcoConcentrato.Stato st) {
    this.proData = proData;
    this.calc = calc;
    this.st = st;
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    this.attivo =
        attiva(data, player)
            && player.getName().equals(SpiaggiaComune.Config.get().usa())
            && inTempo(data.getSequence().getRound());
  }

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.SBARCO_INSIEME_R5);
  }

  /** The round of the landing. */
  static int round() {
    return SpiaggiaComune.Config.get().round().get(StrategaInterruttori.SBARCO_INSIEME_R5.id());
  }

  /** The rule chooses the beach (pure): from the date, for the rounds of wait allowed. */
  static boolean inTempo(final int round) {
    return round >= round() && round <= round() + SbarcoUk.Config.get().attesaInsieme();
  }

  /**
   * Removes the beaches that do not hold with the cargo ({@code carico}) and the troops of the ally
   * that follows. Nothing with the switch off or once the USA have landed this round.
   */
  void filtra(
      final List<SbarcoConcentrato.Stima> est, final Function<Territory, List<Unit>> carico) {
    if (!attivo || !st.sbarchi.isEmpty() || est.isEmpty()) {
      return;
    }
    final JsonArray rows = new JsonArray();
    est.removeIf(s -> !noti.computeIfAbsent(s.bersaglio(), n -> regge(s, n, carico, rows)));
    if (rows.isEmpty()) {
      return;
    }
    final JsonObject row = new JsonObject();
    row.add("spiagge", rows);
    row.addProperty("reggono", est.size());
    IndicazioniP6.registra(
        proData.getData(),
        proData.getPlayer(),
        SbarcoUk.TIPO,
        "SBARCO_INSIEME_SPIAGGE",
        "gli USA sbarcano solo dove la spiaggia regge con gli inglesi che seguono nel round",
        row);
  }

  private boolean regge(
      final SbarcoConcentrato.Stima s,
      final String name,
      final Function<Territory, List<Unit>> carico,
      final JsonArray rows) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final SbarcoUk.Config c = SbarcoUk.Config.get();
    if (c.escluse().contains(name)) {
      return false;
    }
    final JsonObject o = new JsonObject();
    o.addProperty("territorio", name);
    try {
      final Territory t = data.getMap().getTerritoryOrThrow(name);
      List<Unit> own = carico.apply(t);
      final List<Unit> enemies = t.getMatches(Matches.enemyUnit(player));
      if (enemies.stream().anyMatch(Matches.unitIsNotInfrastructure())) {
        own =
            calc
                .calculateBattleResults(proData, t, own, enemies, List.of())
                .getAverageAttackersRemaining()
                .stream()
                .filter(Matches.unitIsLand())
                .toList();
      }
      final List<Unit> ally = ReteSbarchi.rinforzi(data, player, t);
      final List<Unit> all = new ArrayList<>(own);
      ally.stream().filter(u -> !all.contains(u)).forEach(all::add);
      final Set<GamePlayer> axis = new LinkedHashSet<>();
      data.getPlayerList().getPlayers().stream().filter(player::isAtWar).forEach(axis::add);
      final double alone =
          own.isEmpty()
              ? 100
              : PonteConcentrato.contrattacco(proData, calc, t, own, axis, new JsonObject())[1];
      final double back =
          own.isEmpty() || alone <= c.tenutaInsieme()
              ? alone
              : PonteConcentrato.contrattacco(proData, calc, t, all, axis, new JsonObject())[1];
      o.addProperty("vittoria_pct", AlleatiR5.round1(s.vittoria()));
      o.addProperty("unita_usa", own.size());
      o.addProperty("unita_inglesi", ally.size());
      o.addProperty("ripresa_solo_usa_pct", AlleatiR5.round1(alone));
      o.addProperty("ripresa_insieme_pct", AlleatiR5.round1(back));
      rows.add(o);
      return back <= c.tenutaInsieme();
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] SBARCO INSIEME: " + e);
      return false;
    }
  }
}
