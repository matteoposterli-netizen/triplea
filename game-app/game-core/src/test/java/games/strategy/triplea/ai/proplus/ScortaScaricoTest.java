package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.ai.pro.AbstractProAi;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.UndoableMove;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.odds.calculator.SeededBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SCORTA SCARICO: British transports in the Channel, warships next to them, the Luftwaffe. */
class ScortaScaricoTest extends AbstractClientSettingTestCase {
  private static final long SEED = 20261229L;
  private static final String CHANNEL = "110 Sea Zone";
  private static final String NEAR = "109 Sea Zone";

  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private final GamePlayer british = data.getPlayerList().getPlayerId("British");
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private @TempDir Path profile;
  private final Map<Unit, Territory> moved = new LinkedHashMap<>();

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
    own("Normandy Bordeaux", germans);
    data.getSequence().setRoundAndStep(5, "Non Combat Move", british);
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInTheAlliesBoxAndOnlyForTheBritish() {
    final StrategaInterruttori s = StrategaInterruttori.SCORTA_SCARICO;
    assertThat(s.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
    assertThat(ScortaScarico.attiva(data, british)).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "scorta_scarico");
    assertThat(ScortaScarico.attiva(data, british)).isTrue();
    assertThat(ScortaScarico.attiva(data, data.getPlayerList().getPlayerId("Americans"))).isFalse();
  }

  @Test
  void theShareTakesOneUnitInTwoOrInFourAndNeverNone() {
    assertThat(ScortaScarico.quota(List.of(1, 2, 3, 4), 1)).hasSize(4);
    assertThat(ScortaScarico.quota(List.of(1, 2, 3, 4), 0.5)).hasSize(2);
    assertThat(ScortaScarico.quota(List.of(1, 2, 3, 4), 0.25)).hasSize(1);
    assertThat(ScortaScarico.quota(List.of(1), 0.25)).containsExactly(1);
    assertThat(ScortaScarico.quota(List.of(), 0.25)).isEmpty();
  }

  @Test
  void theShipsGoWhereTheLossFallsMostAndNoMoreThanNeeded() {
    final Map<String, String> from = Map.of("a", "home", "b", "home", "c", "home");
    final Set<String> all = Set.of("near", "far");
    // near: 20 PU lost, nothing with two ships; far: 5 PU lost, nothing with one ship
    final Map<String, String> plan =
        ScortaScarico.assegna(
            from,
            Map.of("a", all, "b", all, "c", all),
            all,
            (z, ships) ->
                switch (z) {
                  case "near" -> ships.size() >= 2 ? 0 : 20;
                  case "far" -> ships.isEmpty() ? 5 : 0;
                  default -> 0;
                },
            3);
    assertThat(plan.values()).contains("near", "near");
    assertThat(plan.values().stream().filter("near"::equals)).hasSize(2);
  }

  @Test
  void aGainBelowTheMinimumMovesNobody() {
    assertThat(
            ScortaScarico.assegna(
                Map.of("a", "home"),
                Map.of("a", Set.of("near")),
                Set.of("near"),
                (z, ships) -> z.equals("near") && ships.isEmpty() ? 2.0 : 0.0,
                3))
        .isEmpty();
  }

  @Test
  void theFreeShipsCoverTheTransportsAgainstOnePlane() {
    add(CHANNEL, "transport", 3, british);
    final List<Unit> ships = add(NEAR, "destroyer", 3, british);
    add("Normandy Bordeaux", "fighter", 1, germans);
    assertThat(cover(ships)).hasSizeLessThan(3);
    assertThat(moved).isNotEmpty().allSatisfy((u, t) -> assertThat(t.getName()).isEqualTo(CHANNEL));
  }

  @Test
  void withNoEnemyInReachTheShipsGoBackToHard() {
    add(CHANNEL, "transport", 3, british);
    final List<Unit> ships = add(NEAR, "destroyer", 3, british);
    assertThat(cover(ships)).containsExactlyInAnyOrderElementsOf(ships);
    assertThat(moved).isEmpty();
  }

  @Test
  void theReserveIsTheFreeWarshipsWithinReachOfTheTransports() {
    add(CHANNEL, "transport", 1, british);
    add("United Kingdom", "infantry", 2, british);
    final List<Unit> ships = add(NEAR, "destroyer", 2, british);
    add(NEAR, "submarine", 1, british);
    add(NEAR, "carrier", 1, british);
    assertThat(ScortaScarico.riserva(proData(), Set.of(ships.get(0))))
        .containsExactly(ships.get(1));
  }

  @Test
  void theAmericanSwitchIsOffInNoBoxAndOnlyForTheUsa() {
    final GamePlayer usa = data.getPlayerList().getPlayerId("Americans");
    final StrategaInterruttori s = StrategaInterruttori.SCORTA_SCARICO_USA;
    assertThat(s.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(s);
    Stratega.registra(data, usa);
    assertThat(ScortaScarico.attiva(data, usa)).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "scorta_scarico_usa");
    assertThat(ScortaScarico.attiva(data, usa)).isTrue();
    assertThat(ScortaScarico.attiva(data, british)).isFalse();
  }

  @Test
  void twoAmericanShipsCoverEmptyTransportsEvenWithManyEnemiesInReach() {
    final GamePlayer usa = americansAtWar();
    add(CHANNEL, "transport", 3, usa);
    final List<Unit> ships = add(NEAR, "destroyer", 2, usa);
    add("Normandy Bordeaux", "fighter", 7, germans);
    redistribute(usa, recorder());
    assertThat(moved.keySet()).containsExactlyInAnyOrderElementsOf(ships);
  }

  @Test
  void theShipsThatSailedWithTheConvoyAreCalledBackAndTheOthersSailAgain() {
    final GamePlayer usa = americansAtWar();
    final Territory far = territory("104 Sea Zone");
    add(CHANNEL, "transport", 3, usa);
    add("Normandy Bordeaux", "fighter", 1, germans);
    final List<Unit> group = new java.util.ArrayList<>(add(far.getName(), "destroyer", 2, usa));
    group.addAll(add(far.getName(), "carrier", 1, usa));
    final UndoableMove made = new UndoableMove(group, new Route(territory(NEAR), far));
    final IMoveDelegate recording = recorder();
    when(recording.getMovesMade()).thenReturn(List.of(made));
    when(recording.undoMove(0))
        .thenAnswer(
            i -> {
              data.performChange(ChangeFactory.moveUnits(far, territory(NEAR), group));
              return null;
            });
    redistribute(usa, recording);
    assertThat(moved.get(group.get(0))).isEqualTo(territory(CHANNEL));
    assertThat(moved.get(group.get(1))).isEqualTo(territory(CHANNEL));
    assertThat(moved.get(group.get(2))).isEqualTo(far);
  }

  private GamePlayer americansAtWar() {
    final GamePlayer usa = data.getPlayerList().getPlayerId("Americans");
    Stratega.registra(data, usa);
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "scorta_scarico_usa");
    data.performChange(
        ChangeFactory.relationshipChange(
            usa,
            germans,
            data.getRelationshipTracker().getRelationshipType(usa, germans),
            data.getRelationshipTypeList().getDefaultWarRelationship()));
    return usa;
  }

  private void redistribute(final GamePlayer usa, final IMoveDelegate recording) {
    final SeededBattleCalculator calculator = new SeededBattleCalculator(SEED);
    calculator.setGameData(data).join();
    ScortaScarico.ridistribuisci(proData(usa), new ProOddsCalculator(calculator), recording);
  }

  private IMoveDelegate recorder() {
    final IMoveDelegate recording = mock(IMoveDelegate.class);
    when(recording.performMove(any()))
        .thenAnswer(
            i -> {
              final MoveDescription m = i.getArgument(0);
              m.getUnits().forEach(u -> moved.put(u, m.getRoute().getEnd()));
              return Optional.empty();
            });
    return recording;
  }

  private Set<Unit> cover(final List<Unit> ships) {
    final SeededBattleCalculator calculator = new SeededBattleCalculator(SEED);
    calculator.setGameData(data).join();
    return ScortaScarico.copri(
        proData(), new ProOddsCalculator(calculator), recorder(), Set.copyOf(ships));
  }

  private ProData proData() {
    return proData(british);
  }

  private ProData proData(final GamePlayer player) {
    final ProPlusTuning tuning = new ProPlusTuning();
    final ProData proData = new ProData(false, tuning);
    tuning.attach(proData);
    proData.initializeSimulation(
        new TestAi(proData, new SeededBattleCalculator(SEED)), data, player);
    return proData;
  }

  private Territory territory(final String name) {
    return data.getMap().getTerritoryOrThrow(name);
  }

  private void own(final String territory, final GamePlayer player) {
    data.performChange(ChangeFactory.changeOwner(territory(territory), player));
  }

  private List<Unit> add(
      final String territory, final String type, final int count, final GamePlayer player) {
    final List<Unit> units = data.getUnitTypeList().getUnitTypeOrThrow(type).create(count, player);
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
