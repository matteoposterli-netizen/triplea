package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.ai.pro.AbstractProAi;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.OriginalOwnerTracker;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.odds.calculator.SeededBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FRONTE RUSSO and EGITTO UK: off by default, the first landing, the advance, the factory. */
class AllaMatteoTest extends AbstractClientSettingTestCase {
  private static final long SEED = 20261225L;

  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
    for (final String n : List.of("Americans", "British", "French", "Germans")) {
      Stratega.registra(data, player(n));
    }
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater() && !t.getOwner().isNull()) {
        data.performChange(OriginalOwnerTracker.addOriginalOwnerChange(t, t.getOwner()));
      }
    }
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInNoBoxWithoutNamesInTheCode() throws Exception {
    for (final StrategaInterruttori i :
        List.of(
            StrategaInterruttori.FRONTE_RUSSO_USA,
            StrategaInterruttori.EGITTO_UK,
            StrategaInterruttori.EGITTO_LEGGERO)) {
      assertThat(i.predefinito()).isFalse();
      assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(i);
    }
    assertThat(RegistroDecisioni.TIPI).contains(FronteRusso.TIPO, EgittoUk.TIPO);
    atWar();
    round(4);
    final GamePlayer usa = player("Americans");
    final GamePlayer uk = player("British");
    assertThat(FronteRusso.spiagge(data, usa)).isEmpty();
    assertThat(FronteRusso.premio(data, usa, territory("Norway"))).isZero();
    assertThat(EgittoUk.ordini(data, uk)).isEmpty();
    assertThat(EgittoUk.nuovaFabbrica(proData(uk, 1), calc())).isEmpty();
    for (final String f : List.of("FronteRusso", "EgittoUk")) {
      assertThat(
              Files.readString(
                  Path.of("src/main/java/games/strategy/triplea/ai/proplus/" + f + ".java"),
                  StandardCharsets.UTF_8))
          .doesNotContain("Americans", "British", "Russians", "Norway", "Egypt");
    }
  }

  @Test
  void theFirstLandingGoesTowardTheEasternAlly() {
    on("fronte_russo_usa");
    atWar();
    round(5);
    originalOwners();
    data.performChange(ChangeFactory.changeOwner(territory("Finland"), player("Germans")));
    final GamePlayer usa = player("Americans");
    assertThat(FronteRusso.spiagge(data, usa)).containsExactly("Norway");
    // the first landing accepts more risk, only there
    assertThat(FronteRusso.sogliaRipresa(data, usa, territory("Norway"), 50)).isEqualTo(80);
    assertThat(FronteRusso.sogliaRipresa(data, usa, territory("Normandy Bordeaux"), 50))
        .isEqualTo(50);
    assertThat(FronteRusso.spiagge(data, player("British"))).isEmpty();
    // nearer to the ally's city, higher prize
    assertThat(FronteRusso.premio(data, usa, territory("Novgorod")))
        .isGreaterThan(FronteRusso.premio(data, usa, territory("Norway")));
    round(6);
    assertThat(FronteRusso.spiagge(data, usa)).isEmpty();
  }

  @Test
  void theLandedForceGoesOnTogether() {
    on("fronte_russo_usa");
    atWar();
    final GamePlayer usa = player("Americans");
    originalOwners();
    final Territory from = territory("Vyborg");
    final Territory to = territory("Novgorod");
    for (final Territory t : List.of(from, to)) {
      data.performChange(ChangeFactory.changeOwner(t, usa));
    }
    final List<Unit> force = create("infantry", 9, usa);
    data.performChange(ChangeFactory.addUnits(from, force));
    data.performChange(ChangeFactory.addUnits(to, create("infantry", 60, usa)));
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any())).thenReturn(Optional.empty());
    assertThat(
            FronteRusso.nonCombattimento(
                proData(usa, 6), calc(), del, new SbarcoConcentrato.Stato()))
        .containsAll(force);
  }

  @Test
  void theFactoryInTheFirstTurnThenInfantryUntilTheBaseIsSafe() {
    on("egitto_uk");
    atWar();
    final GamePlayer uk = player("British");
    final Territory base = territory("Egypt");
    data.performChange(
        ChangeFactory.addUnits(territory("Libya"), create("armour", 30, player("Italians"))));
    data.performChange(
        ChangeFactory.addUnits(territory("Alexandria"), create("armour", 30, player("Italians"))));
    // the first turn only, whatever the estimate
    assertThat(EgittoUk.nuovaFabbrica(proData(uk, 1), calc())).contains(base);
    assertThat(EgittoUk.nuovaFabbrica(proData(uk, 2), calc())).isEmpty();
    data.performChange(ChangeFactory.addUnits(base, create("infantry", 80, uk)));
    // the troops of the start of the turn count also when the simulated turn has moved them away
    round(1);
    EgittoUk.prepara(data, uk);
    final List<Unit> garrison = List.copyOf(EgittoUk.ferme(data, uk));
    data.performChange(ChangeFactory.removeUnits(base, garrison));
    assertThat(EgittoUk.nuovaFabbrica(proData(uk, 1), calc())).contains(base);
    data.performChange(ChangeFactory.addUnits(base, garrison));
    assertThat(EgittoUk.ferme(data, uk)).hasSizeGreaterThanOrEqualTo(80);
    assertThat(EgittoUk.ordini(data, uk)).isEmpty();
    data.performChange(ChangeFactory.addUnits(base, create("factory_minor", 1, uk)));
    assertThat(EgittoUk.nuovaFabbrica(proData(uk, 2), calc())).isEmpty();
    // with the factory a garrison stays after the gathering, the rest is free
    final ProData later = proData(uk, 3);
    final var stay = EgittoUk.combattimento(later, calc(), mock(IMoveDelegate.class));
    assertThat(stay).isNotEmpty().hasSizeLessThan(80);
    assertThat(EgittoUk.ferme(data, uk)).containsExactlyInAnyOrderElementsOf(stay);
    final var orders = EgittoUk.ordini(data, uk);
    assertThat(orders).hasSize(1).allMatch(m -> "Egypt".equals(m.factory()) && m.minimum() == 3);
    assertThat(EgittoUk.spesa(orders, java.util.Map.of("infantry", 3, "armour", 6))).isEqualTo(9);
    // safe: no Axis land unit within two steps at the start of the turn
    EgittoUk.prepara(data, uk);
    assertThat(EgittoUk.ordini(data, uk)).hasSize(1);
    for (final Territory t : data.getMap().getTerritories()) {
      final List<Unit> axis =
          t.getMatches(
              Matches.unitIsLand()
                  .and(u -> List.of("Italians", "Germans").contains(u.getOwner().getName())));
      data.performChange(ChangeFactory.removeUnits(t, axis));
    }
    EgittoUk.prepara(data, uk);
    assertThat(EgittoUk.ordini(data, uk)).isEmpty();
  }

  @Test
  void theGarrisonCountsTheEnemiesNextToTheBase() {
    on("egitto_uk");
    atWar();
    final GamePlayer uk = player("British");
    final Territory base = territory("Egypt");
    for (final Territory t : data.getMap().getTerritories()) {
      final List<Unit> axis =
          t.getMatches(u -> List.of("Italians", "Germans").contains(u.getOwner().getName()));
      data.performChange(ChangeFactory.removeUnits(t, axis));
    }
    final Territory next = territory("Alexandria");
    data.performChange(ChangeFactory.changeOwner(next, player("Italians")));
    data.performChange(ChangeFactory.addUnits(next, create("armour", 10, player("Italians"))));
    data.performChange(ChangeFactory.addUnits(base, create("infantry", 40, uk)));
    data.performChange(ChangeFactory.addUnits(base, create("factory_minor", 1, uk)));
    assertThat(EgittoUk.combattimento(proData(uk, 3), calc(), mock(IMoveDelegate.class)))
        .hasSizeGreaterThanOrEqualTo(10)
        .hasSizeLessThan(40);
  }

  /** A real game writes the original owners at its start. */
  private void originalOwners() {
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater() && !t.getOwner().isNull()) {
        data.performChange(OriginalOwnerTracker.addOriginalOwnerChange(t, t.getOwner()));
      }
    }
  }

  private List<Unit> create(final String type, final int n, final GamePlayer owner) {
    return data.getUnitTypeList().getUnitTypeOrThrow(type).create(n, owner);
  }

  private void on(final String switches) {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", switches);
  }

  private void round(final int round) {
    data.getSequence().setRoundAndStep(round, "Purchase", player("British"));
  }

  private void atWar() {
    final var types = data.getRelationshipTypeList();
    final var tracker = data.getRelationshipTracker();
    for (final String a : List.of("Americans", "British", "French")) {
      for (final String e : List.of("Germans", "Italians")) {
        if (!player(a).isAtWar(player(e))) {
          data.performChange(
              ChangeFactory.relationshipChange(
                  player(a),
                  player(e),
                  tracker.getRelationshipType(player(a), player(e)),
                  types.getDefaultWarRelationship()));
        }
      }
      for (final String b : List.of("Americans", "British", "French")) {
        if (!a.equals(b) && !player(a).isAllied(player(b))) {
          data.performChange(
              ChangeFactory.relationshipChange(
                  player(a),
                  player(b),
                  tracker.getRelationshipType(player(a), player(b)),
                  types.getDefaultAlliedRelationship()));
        }
      }
    }
  }

  private GamePlayer player(final String name) {
    return data.getPlayerList().getPlayerId(name);
  }

  private Territory territory(final String name) {
    return data.getMap().getTerritoryOrThrow(name);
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
