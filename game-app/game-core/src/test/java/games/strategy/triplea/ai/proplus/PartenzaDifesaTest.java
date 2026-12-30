package games.strategy.triplea.ai.proplus;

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
import games.strategy.triplea.ai.pro.AbstractProAi;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.odds.calculator.SeededBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PARTENZA DIFESA: a British force in Normandy, a weak Holland to take, the Germans in Paris who
 * take back what is left empty.
 */
class PartenzaDifesaTest extends AbstractClientSettingTestCase {
  private static final long SEED = 20261229L;
  private static final String BOTH = "avanzata_massa,partenza_difesa";

  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private final GamePlayer british = data.getPlayerList().getPlayerId("British");
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private @TempDir Path profile;
  private Set<Unit> kept;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
    Stratega.registra(data, british);
    for (final Territory t : data.getMap().getTerritories()) {
      final List<Unit> units = t.getMatches(Matches.unitIsNotInfrastructure());
      if (!units.isEmpty()) {
        data.performChange(ChangeFactory.removeUnits(t, units));
      }
    }
    own("Normandy Bordeaux", british);
    own("Holland Belgium", germans);
    own("France", germans);
    add("Holland Belgium", 1, germans);
    add("France", 8, germans);
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultAndInTheAlliesBox() {
    final StrategaInterruttori s = StrategaInterruttori.PARTENZA_DIFESA;
    assertThat(s.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "avanzata_massa");
    assertThat(AvanzataMassa.config(data, british)).isEqualTo(AvanzataMassa.Config.get());
    StrategaInterruttori.accendi(data.getProperties(), "Allies", BOTH);
    assertThat(AvanzataMassa.config(data, british).partenzaDifesa()).isTrue();
    assertThat(AvanzataMassa.config(data, british).prudente()).isFalse();
  }

  @Test
  void theTradeIsWorthItOnlyForMuchMore() {
    assertThat(PartenzaDifesa.conviene(63, 6, 2)).isTrue();
    assertThat(PartenzaDifesa.conviene(12, 6, 2)).isTrue();
    assertThat(PartenzaDifesa.conviene(9, 6, 2)).isFalse();
    assertThat(PartenzaDifesa.conviene(9, 0, 2)).isTrue();
    // Paris and Germany are, the neighbours of Normandy are not
    final double normandy = PartenzaDifesa.valore(territory("Normandy Bordeaux"));
    assertThat(PartenzaDifesa.valore(territory("France"))).isGreaterThan(2 * normandy);
    assertThat(PartenzaDifesa.valore(territory("Southern France"))).isLessThan(2 * normandy);
    assertThat(PartenzaDifesa.valore(territory("Holland Belgium"))).isLessThan(2 * normandy);
  }

  @Test
  void switchOffTheWholeForceLeavesTwoUnitsBehind() {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "avanzata_massa");
    final List<Unit> force = add("Normandy Bordeaux", 11, british);
    assertThat(moved()).hasSize(9).isSubsetOf(force);
  }

  @Test
  void switchOnTheGuardThatHoldsStays() {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", BOTH);
    final List<Unit> force = add("Normandy Bordeaux", 11, british);
    final List<Unit> moved = moved();
    assertThat(moved).isNotEmpty().isSubsetOf(force);
    // eight infantry attack: more than two hold Normandy, fewer than all
    assertThat(force.size() - moved.size()).isBetween(4, 8);
    // the guard is out of the other moves too, the two units the advance always leaves are not
    assertThat(kept).hasSize(9).containsAll(moved).isSubsetOf(force);
  }

  @Test
  void switchOnASmallForceDoesNotSwapNormandyForHolland() {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", BOTH);
    add("France", 3, germans);
    add("Normandy Bordeaux", 11, british);
    assertThat(moved()).isEmpty();
  }

  @Test
  void theLowTradeAcceptsSouthernFranceForNormandyAndNotHolland() {
    final StrategaInterruttori s = StrategaInterruttori.SCAMBIO_BASSO;
    assertThat(s.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(s);
    StrategaInterruttori.accendi(data.getProperties(), "Allies", BOTH);
    assertThat(AvanzataMassa.config(data, british).fattoreScambio()).isEqualTo(2);
    StrategaInterruttori.accendi(data.getProperties(), "Allies", BOTH + ",scambio_basso");
    final AvanzataMassa.Config all = AvanzataMassa.config(data, british);
    // only where the new place holds
    assertThat(all.perRipresa(85).fattoreScambio()).isEqualTo(2);
    final AvanzataMassa.Config c = all.perRipresa(50);
    assertThat(c.fattoreScambio()).isEqualTo(1.5);
    assertThat(c.partenzaDifesa()).isTrue();
    final double normandy = PartenzaDifesa.valore(territory("Normandy Bordeaux"));
    final double south = PartenzaDifesa.valore(territory("Southern France"));
    final double holland = PartenzaDifesa.valore(territory("Holland Belgium"));
    assertThat(PartenzaDifesa.conviene(south, normandy, c.fattoreScambio())).isTrue();
    assertThat(PartenzaDifesa.conviene(holland, normandy, c.fattoreScambio())).isFalse();
  }

  @Test
  void switchOnTheWholeForceGoesFromAPlaceNobodyCanTakeBack() {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", BOTH);
    final Territory paris = territory("France");
    data.performChange(ChangeFactory.removeUnits(paris, List.copyOf(paris.getUnits())));
    own("France", british);
    add("France", 20, british);
    assertThat(moved()).hasSize(18);
  }

  /** The land units the mass attack moves. */
  private List<Unit> moved() {
    data.getSequence().setRoundAndStep(7, "Combat Move", british);
    final ProPlusTuning tuning = new ProPlusTuning();
    final ProData proData = new ProData(false, tuning);
    tuning.attach(proData);
    proData.initializeSimulation(
        new TestAi(proData, new SeededBattleCalculator(SEED)), data, british);
    final SeededBattleCalculator calculator = new SeededBattleCalculator(SEED);
    calculator.setGameData(data).join();
    final List<Unit> moved = new ArrayList<>();
    final IMoveDelegate recording = mock(IMoveDelegate.class);
    when(recording.performMove(any()))
        .thenAnswer(
            i -> {
              moved.addAll(((MoveDescription) i.getArgument(0)).getUnits());
              return Optional.empty();
            });
    kept =
        AvanzataMassa.combattimento(
            proData, new ProOddsCalculator(calculator), recording, tuning.p6a());
    return moved;
  }

  private Territory territory(final String name) {
    return data.getMap().getTerritoryOrThrow(name);
  }

  private void own(final String territory, final GamePlayer player) {
    data.performChange(ChangeFactory.changeOwner(territory(territory), player));
  }

  private List<Unit> add(final String territory, final int count, final GamePlayer player) {
    final List<Unit> units =
        data.getUnitTypeList().getUnitTypeOrThrow("infantry").create(count, player);
    data.performChange(ChangeFactory.addUnits(territory(territory), units));
    return units;
  }

  private static final class TestAi extends AbstractProAi {
    TestAi(final ProData proData, final SeededBattleCalculator calculator) {
      super("British", calculator, proData, ProPlusAi.PLAYER_LABEL);
    }

    @Override
    protected void prepareData(final GameData gameData) {}
  }
}
