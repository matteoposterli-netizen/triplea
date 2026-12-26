package games.strategy.triplea.ai.proplus;

import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.ai.pro.AbstractProAi;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.MoveDelegate;
import games.strategy.triplea.delegate.OriginalOwnerTracker;
import games.strategy.triplea.odds.calculator.SeededBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * RIENTRO NORD: off by default; while the capital is at risk the far targets are left out and the
 * northern troops go back toward the capital, leaving a guard; nothing when the capital is safe.
 */
class RientroNordTest extends AbstractClientSettingTestCase {
  private static final long SEED = 20261226L;

  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
    ProPlusSettings.setRiskLevel(data.getProperties(), "Axis", RiskLevel.EQUILIBRATO);
    ProPlusSettings.setRiskLevel(data.getProperties(), "Allies", RiskLevel.EQUILIBRATO);
    for (final String n : List.of("Americans", "British", "Russians", "Germans", "Italians")) {
      Stratega.registra(data, player(n));
    }
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater() && !t.getOwner().isNull()) {
        data.performChange(OriginalOwnerTracker.addOriginalOwnerChange(t, t.getOwner()));
      }
    }
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "rientro_nord");
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInNoBoxOnlyForItsNation() {
    final StrategaInterruttori s = StrategaInterruttori.RIENTRO_NORD;
    assertThat(s.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of(s.id())).contains(s);
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(s);
    assertThat(Stratega.ASSE_CONSIGLIATO).doesNotContain(s);
    assertThat(RientroNord.attiva(data, player("Russians"))).isTrue();
    assertThat(RientroNord.attiva(data, player("British"))).isFalse();
    assertThat(RientroNord.attiva(data, player("Germans"))).isFalse();
  }

  @Test
  void thePureRules() {
    assertThat(RientroNord.rischio(11, 10, 1).vero()).isTrue();
    assertThat(RientroNord.rischio(10, 10, 1).vero()).isFalse();
    assertThat(List.of(3, 0, 2, 1).stream().sorted(Comparator.comparingInt(RientroNord::rango)))
        .containsExactly(1, 0, 2, 3);
  }

  @Test
  void theFarTargetIsLeftOutOnlyWhileTheCapitalIsAtRisk() {
    position(14);
    final ProData pd = proData(player("Russians"), 5);
    assertThat(RientroNord.escluso(pd, territory("Finland"))).isTrue();
    assertThat(pd.getTuning().excludesAttackTarget(pd, territory("Finland"))).isTrue();
    assertThat(RientroNord.escluso(pd, territory("Belarus"))).isFalse();
    add(territory("Russia"), "infantry", 60, player("Russians"));
    assertThat(RientroNord.escluso(pd, territory("Finland"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "ucraina_presidio");
    assertThat(RientroNord.escluso(pd, territory("Finland"))).isFalse();
  }

  /**
   * From next door the troops stop beside the capital; the far ones, that would not hold one step
   * closer, are left to Hard.
   */
  @Test
  void theNorthGoesBackLeavingAGuard() {
    position(14);
    final ProData pd = proData(player("Russians"), 5);
    final MoveDelegate del = move("Russians", "NonCombatMove");
    final Set<Unit> held = RientroNord.nonCombattimento(pd, calc(), del);
    del.end();
    assertThat(codes()).as(rows()).containsExactly("RIENTRO_SPOSTATE");
    assertThat(russians("Archangel")).as(rows()).isEqualTo(1);
    assertThat(russians("Vologda")).as(rows()).isEqualTo(24);
    assertThat(russians("Finland")).as(rows()).isEqualTo(6);
    assertThat(russians("Karelia") + russians("Vyborg")).as(rows()).isZero();
    assertThat(held).hasSize(26);
  }

  @Test
  void theFarTroopsComeCloserWhenTheWayIsSafe() {
    position(3, "Bryansk");
    // no enemy planes: they alone beat five infantry
    for (final Territory t : data.getMap().getTerritories()) {
      final List<Unit> planes =
          t.getMatches(Matches.unitIsAir().and(Matches.enemyUnit(player("Russians"))));
      if (!planes.isEmpty()) {
        data.performChange(ChangeFactory.removeUnits(t, new ArrayList<>(planes)));
      }
    }
    final ProData pd = proData(player("Russians"), 5);
    final MoveDelegate del = move("Russians", "NonCombatMove");
    RientroNord.nonCombattimento(pd, calc(), del);
    del.end();
    assertThat(russians("Finland")).as(rows()).isEqualTo(1);
    assertThat(russians("Karelia") + russians("Vyborg")).as(rows()).isEqualTo(5);
  }

  @Test
  void aSafeCapitalLeavesTheNorthToHard() {
    position(0);
    final ProData pd = proData(player("Russians"), 5);
    final MoveDelegate del = move("Russians", "NonCombatMove");
    assertThat(RientroNord.nonCombattimento(pd, calc(), del)).isEmpty();
    del.end();
    assertThat(codes()).as(rows()).containsExactly("RIENTRO_NIENTE");
    assertThat(russians("Finland")).isEqualTo(6);
  }

  /** {@code tanks} two steps from the capital, a Russian army in the north. */
  private void position(final int tanks) {
    position(tanks, "Belarus");
  }

  private void position(final int tanks, final String where) {
    atWar();
    clearLand();
    final GamePlayer ru = player("Russians");
    final GamePlayer de = player("Germans");
    data.performChange(ChangeFactory.changeOwner(territory(where), de));
    data.performChange(ChangeFactory.changeOwner(territory("Finland"), ru));
    add(territory(where), "armour", tanks, de);
    add(territory("Finland"), "infantry", 6, ru);
    add(territory("Archangel"), "infantry", 25, ru);
    add(territory("Russia"), "infantry", 4, ru);
  }

  private long russians(final String name) {
    return territory(name).getMatches(Matches.unitIsOwnedBy(player("Russians"))).stream()
        .filter(Matches.unitIsLand().and(Matches.unitIsNotInfrastructure()))
        .count();
  }

  private List<String> codes() {
    return LeveP15.righe(data, RientroNord.TIPO).stream()
        .map(o -> o.get("scelta").getAsString())
        .toList();
  }

  private String rows() {
    return LeveP15.righe(data, RientroNord.TIPO).toString();
  }

  private void clearLand() {
    for (final Territory t : data.getMap().getTerritories()) {
      final List<Unit> land =
          t.getMatches(Matches.unitIsLand().and(Matches.unitIsNotInfrastructure()));
      if (!land.isEmpty()) {
        data.performChange(ChangeFactory.removeUnits(t, new ArrayList<>(land)));
      }
    }
  }

  private void add(final Territory t, final String type, final int n, final GamePlayer p) {
    data.performChange(
        ChangeFactory.addUnits(
            t, data.getUnitTypeList().getUnitTypeOrThrow(type).createTemp(n, p)));
  }

  // ================================================================================ helpers

  private void atWar() {
    for (final String a : List.of("Americans", "British", "Russians")) {
      for (final String e : List.of("Germans", "Italians")) {
        if (!player(a).isAtWar(player(e))) {
          data.performChange(
              ChangeFactory.relationshipChange(
                  player(a),
                  player(e),
                  data.getRelationshipTracker().getRelationshipType(player(a), player(e)),
                  data.getRelationshipTypeList().getDefaultWarRelationship()));
        }
      }
    }
  }

  private MoveDelegate move(final String nation, final String step) {
    final IDelegateBridge bridge = newDelegateBridge(player(nation));
    advanceToStep(bridge, nation.toLowerCase(java.util.Locale.ROOT) + step);
    final MoveDelegate del = (MoveDelegate) data.getMoveDelegate();
    del.setDelegateBridgeAndPlayer(bridge);
    del.start();
    return del;
  }

  private GamePlayer player(final String name) {
    return data.getPlayerList().getPlayerId(name);
  }

  private Territory territory(final String name) {
    return data.getMap().getTerritoryOrNull(name);
  }

  private ProData proData(final GamePlayer player, final int round) {
    data.getSequence().setRoundAndStep(round, "Purchase", player);
    final ProPlusTuning plus = new ProPlusTuning();
    final ProData proData = new ProData(false, plus);
    plus.attach(proData);
    proData.initializeSimulation(
        new TestAi(player.getName(), proData, new SeededBattleCalculator(SEED)), data, player);
    return proData;
  }

  private ProOddsCalculator calc() {
    final SeededBattleCalculator calculator = new SeededBattleCalculator(SEED);
    calculator.setGameData(data).join();
    return new ProOddsCalculator(calculator);
  }

  private static final class TestAi extends AbstractProAi {
    private final SeededBattleCalculator calculator;

    TestAi(final String name, final ProData proData, final SeededBattleCalculator calculator) {
      super(name, calculator, proData, ProPlusAi.PLAYER_LABEL);
      this.calculator = calculator;
    }

    @Override
    protected void prepareData(final GameData data) {
      calculator.setGameData(data).join();
    }
  }
}
