package games.strategy.triplea.ai.pro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.ai.proplus.GuarnigioniProva;
import games.strategy.triplea.ai.proplus.ProPlusAi;
import games.strategy.triplea.ai.proplus.ProPlusTuning;
import games.strategy.triplea.ai.proplus.Stratega;
import games.strategy.triplea.ai.proplus.StrategaInterruttori;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.odds.calculator.SeededBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * GUARNIGIONI FERME: a British garrison held in Normandy with free transports next to it. Switch
 * off, Hard's transports load it (they choose the cargo by territory); switch on, it stays.
 */
class GuarnigioniFermeTest extends AbstractClientSettingTestCase {
  private static final String SWITCH = "guarnigioni_ferme";

  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private final GamePlayer british = data.getPlayerList().getPlayerId("British");
  private final Territory normandy = data.getMap().getTerritoryOrThrow("Normandy Bordeaux");
  private @TempDir Path profile;
  private Set<Unit> garrison;
  private boolean declared = true;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
    Stratega.registra(data, british);
    // no Axis ship or plane: the transports are free to go anywhere
    for (final Territory t : data.getMap().getTerritories()) {
      final List<Unit> units =
          t.getMatches(
              Matches.unitIsSea()
                  .or(Matches.unitIsAir())
                  .and(Matches.enemyUnit(british).or(Matches.unitIsOwnedBy(british))));
      if (!units.isEmpty()) {
        data.performChange(ChangeFactory.removeUnits(t, units));
      }
    }
    data.performChange(ChangeFactory.removeUnits(normandy, List.copyOf(normandy.getUnits())));
    data.performChange(ChangeFactory.changeOwner(normandy, british));
    garrison = new LinkedHashSet<>(add("Normandy Bordeaux", "infantry", 6));
    add("105 Sea Zone", "transport", 3);
    add("105 Sea Zone", "battleship", 3);
    data.getSequence().setRoundAndStep(5, "Non Combat Move", british);
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultAndNothingForHard() {
    assertThat(StrategaInterruttori.GUARNIGIONI_FERME.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(StrategaInterruttori.GUARNIGIONI_FERME);
    final ProData proData = new ProData(false, ProTuning.DEFAULT);
    assertThat(proData.getTuning().unloadableHeldUnits(proData)).isEmpty();
  }

  @Test
  void switchOffTheTransportsTakeTheHeldGarrisonAway() {
    assertThat(leaving()).isNotEmpty();
  }

  @Test
  void switchOnTheHeldGarrisonStays() {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", SWITCH);
    assertThat(leaving()).isEmpty();
  }

  @Test
  void switchOnTheUnitsNotHeldStillSail() {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", SWITCH);
    final List<Unit> free = add("Normandy Bordeaux", "infantry", 6);
    final List<Unit> moved = moved();
    assertThat(moved).doesNotContainAnyElementsOf(garrison);
    assertThat(moved).containsAnyElementsOf(free);
  }

  @Test
  void theCombatMoveLoadsNoHeldUnitEitherWithTheSwitchOn() {
    final ProPlusTuning tuning = new ProPlusTuning();
    final ProData proData = new ProData(false, tuning);
    proData.initializeSimulation(new TestAi(proData), data, british);
    tuning.holdCombat(data, british, garrison);
    GuarnigioniProva.dichiara(tuning, garrison);
    assertThat(tuning.amphibiousHeldUnits(proData)).isEmpty();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", SWITCH);
    assertThat(tuning.amphibiousHeldUnits(proData)).containsAll(garrison);
  }

  @Test
  void switchOnTheUnitsOtherLeversHoldSailAsInProduction() {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", SWITCH);
    declared = false;
    assertThat(leaving()).isNotEmpty();
    final ProPlusTuning tuning = new ProPlusTuning();
    final ProData proData = new ProData(false, tuning);
    proData.initializeSimulation(new TestAi(proData), data, british);
    tuning.holdCombat(data, british, garrison);
    assertThat(tuning.amphibiousHeldUnits(proData)).isEmpty();
  }

  private List<Unit> leaving() {
    return moved().stream().filter(garrison::contains).toList();
  }

  /** The units Hard's non-combat move moves, with the garrison held. */
  private List<Unit> moved() {
    final ProPlusTuning tuning = new ProPlusTuning();
    final ProData proData = new ProData(false, tuning);
    final TestAi ai = new TestAi(proData);
    proData.initializeSimulation(ai, data, british);
    ai.prepareData(data);
    tuning.hold(data, british, garrison);
    if (declared) {
      GuarnigioniProva.dichiara(tuning, garrison);
    }
    final List<Unit> moved = new ArrayList<>();
    final IMoveDelegate recording = mock(IMoveDelegate.class);
    when(recording.performMove(any()))
        .thenAnswer(
            i -> {
              moved.addAll(((MoveDescription) i.getArgument(0)).getUnits());
              return Optional.empty();
            });
    new ProNonCombatMoveAi(ai).doNonCombatMove(null, null, recording);
    return moved;
  }

  private List<Unit> add(final String territory, final String type, final int count) {
    final List<Unit> units = data.getUnitTypeList().getUnitTypeOrThrow(type).create(count, british);
    data.performChange(ChangeFactory.addUnits(data.getMap().getTerritoryOrThrow(territory), units));
    return units;
  }

  /** A Pro+ AI with seeded battle dice. */
  private static final class TestAi extends AbstractProAi {
    private final SeededBattleCalculator calculator;

    TestAi(final ProData proData) {
      this(proData, new SeededBattleCalculator(20261229L));
    }

    private TestAi(final ProData proData, final SeededBattleCalculator calculator) {
      super("British", calculator, proData, ProPlusAi.PLAYER_LABEL);
      this.calculator = calculator;
    }

    @Override
    protected void prepareData(final GameData gameData) {
      calculator.setGameData(gameData).join();
    }
  }
}
