package games.strategy.triplea.ai.proplus;

import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.google.gson.JsonObject;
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
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * CHIUDI STRADA: off by default; the reach through closed roads; the fewest troops retake the weak
 * territory the tanks would drive through; nobody is sent when a strong stack is already next to
 * the capital or when the capital is safe.
 */
class ChiudiStradaTest extends AbstractClientSettingTestCase {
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
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "chiudi_strada");
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInNoBoxOnlyForItsNation() {
    final StrategaInterruttori s = StrategaInterruttori.CHIUDI_STRADA;
    assertThat(s.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of(s.id())).contains(s);
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(s);
    assertThat(Stratega.ASSE_CONSIGLIATO).doesNotContain(s);
    assertThat(ChiudiStrada.attiva(data, player("Russians"))).isTrue();
    assertThat(ChiudiStrada.attiva(data, player("British"))).isFalse();
    assertThat(ChiudiStrada.attiva(data, player("Germans"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "ucraina_presidio");
    assertThat(ChiudiStrada.attiva(data, player("Russians"))).isFalse();
  }

  @Test
  void thePureRules() {
    assertThat(ChiudiStrada.minimo(List.of(1, 1, 1, 1), 60, f -> 25 * f.size()))
        .contains(List.of(1, 1, 1));
    assertThat(ChiudiStrada.minimo(List.of(1, 1), 60, f -> 25 * f.size())).isEmpty();
    assertThat(ChiudiStrada.attesa(0.8, 0, 90)).isCloseTo(18, within(0.001));
  }

  /** One infantry holds the door for twelve tanks: the fewest troops take it back. */
  @Test
  void theWeakDoorIsTakenWithTheFewestTroops() {
    position(1);
    final ProData pd = proData(player("Russians"), 5);
    final MoveDelegate del = move("Russians", "CombatMove");
    final Set<Unit> moved = ChiudiStrada.combattimento(pd, calc(), del, x -> List.of());
    del.end();
    assertThat(codes()).as(rows()).containsExactly("STRADA_CHIUSA");
    assertThat(moved).hasSizeBetween(1, 5);
    assertThat(territory("Smolensk").getUnits()).containsAll(moved);
    final JsonObject p = LeveP15.righe(data, ChiudiStrada.TIPO).get(0).getAsJsonObject("parametri");
    assertThat(p.get("vittoria_nemica_dopo").getAsDouble())
        .isLessThan(p.get("vittoria_nemica_prima").getAsDouble() - 15);
  }

  @Test
  void theFastUnitsStopAtTheClosedRoad() {
    position(1);
    final Territory from = territory("Belarus");
    final Territory moscow = territory("Russia");
    final Unit tank = from.getMatches(Matches.unitCanBlitz()).get(0);
    assertThat(ChiudiStrada.arriva(data, tank, from, moscow, Set.of())).isTrue();
    assertThat(ChiudiStrada.arriva(data, tank, from, moscow, Set.of(territory("Smolensk"))))
        .isFalse();
    final Unit infantry = territory("Smolensk").getMatches(Matches.unitIsLand()).get(0);
    assertThat(ChiudiStrada.arriva(data, infantry, territory("Smolensk"), moscow, Set.of()))
        .isTrue();
  }

  /** The strong stack is already next to the capital: no road to close, nobody given up. */
  @Test
  void aStrongStackNextToTheCapitalIsLeftAlone() {
    position(1);
    add(territory("Smolensk"), "armour", 30, player("Germans"));
    final ProData pd = proData(player("Russians"), 5);
    final MoveDelegate del = move("Russians", "CombatMove");
    assertThat(ChiudiStrada.combattimento(pd, calc(), del, x -> List.of())).isEmpty();
    del.end();
    assertThat(codes()).as(rows()).containsExactly("STRADA_RINUNCIA");
  }

  @Test
  void aSafeCapitalGivesUpNobody() {
    position(1);
    add(territory("Russia"), "infantry", 40, player("Russians"));
    final ProData pd = proData(player("Russians"), 5);
    final MoveDelegate del = move("Russians", "CombatMove");
    assertThat(ChiudiStrada.combattimento(pd, calc(), del, x -> List.of())).isEmpty();
    del.end();
    assertThat(codes()).as(rows()).containsExactly("STRADA_NIENTE");
  }

  /** The troops bought this turn count as defenders of the capital: they alone make it safe. */
  @Test
  void theTroopsBoughtDefendTheCapital() {
    position(1);
    final List<Unit> bought =
        data.getUnitTypeList().getUnitTypeOrThrow("infantry").create(40, player("Russians"));
    final ProData pd = proData(player("Russians"), 5);
    final MoveDelegate del = move("Russians", "CombatMove");
    assertThat(
            ChiudiStrada.combattimento(
                pd, calc(), del, t -> t.equals(territory("Russia")) ? bought : List.of()))
        .isEmpty();
    del.end();
    assertThat(codes()).as(rows()).containsExactly("STRADA_NIENTE");
  }

  /** Tanks two steps from the capital, {@code door} infantry between, the other roads held. */
  private void position(final int door) {
    atWar();
    clearRussianLand();
    final GamePlayer ru = player("Russians");
    final GamePlayer de = player("Germans");
    for (final String n : List.of("Smolensk", "Belarus")) {
      data.performChange(ChangeFactory.changeOwner(territory(n), de));
    }
    add(territory("Smolensk"), "infantry", door, de);
    add(territory("Belarus"), "armour", 14, de);
    add(territory("Bryansk"), "infantry", 1, ru);
    add(territory("Archangel"), "infantry", 1, ru);
    add(territory("Vologda"), "infantry", 1, ru);
    add(territory("Russia"), "infantry", 10, ru);
  }

  private List<String> codes() {
    return LeveP15.righe(data, ChiudiStrada.TIPO).stream()
        .map(o -> o.get("scelta").getAsString())
        .toList();
  }

  private String rows() {
    return LeveP15.righe(data, ChiudiStrada.TIPO).toString();
  }

  private void clearRussianLand() {
    final GamePlayer ru = player("Russians");
    for (final Territory t : data.getMap().getTerritories()) {
      final List<Unit> mine =
          t.getMatches(
              Matches.unitIsOwnedBy(ru)
                  .and(Matches.unitIsLand())
                  .and(Matches.unitIsNotInfrastructure()));
      if (!mine.isEmpty()) {
        data.performChange(ChangeFactory.removeUnits(t, new ArrayList<>(mine)));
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
