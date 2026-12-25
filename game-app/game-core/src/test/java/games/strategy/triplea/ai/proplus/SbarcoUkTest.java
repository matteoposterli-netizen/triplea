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
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SBARCO UK: off by default, who waits, the choice of the beach, the landing on the real board. */
class SbarcoUkTest extends AbstractClientSettingTestCase {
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
    assertThat(StrategaInterruttori.SBARCO_UK_R4.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(StrategaInterruttori.SBARCO_UK_R4);
    round(4);
    assertThat(SbarcoUk.aspettaUsa(data, player("Americans"))).isFalse();
    assertThat(AereiSpiaggia.attiva(data, player("French"))).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains(SbarcoUk.TIPO);
    assertThat(RegistroDecisioni.MOTIVI).contains("SBARCO_UK_ATTESA", "SBARCO_UK_ESEGUITO");
    assertThat(
            Files.readString(
                Path.of("src/main/java/games/strategy/triplea/ai/proplus/SbarcoUk.java"),
                StandardCharsets.UTF_8))
        .doesNotContain("Americans", "British\"", "French", "Germans", "London", "Normandy");
  }

  @Test
  void theUkPreparesBeforeRoundFourAndTheUsaWaitUntilRoundFive() {
    on("sbarco_uk_r4");
    round(3);
    assertThat(SpiaggiaComune.preparaInglesi(data, player("British"))).isTrue();
    round(4);
    assertThat(SpiaggiaComune.aspettaUsa(data, player("Americans"))).isTrue();
    assertThat(SpiaggiaComune.aspettaUsa(data, player("British"))).isFalse();
    round(5);
    assertThat(SpiaggiaComune.aspettaUsa(data, player("Americans"))).isFalse();
  }

  @Test
  void theBeachThatHoldsAndTheAllyReinforces() {
    final SbarcoUk.Config c = SbarcoUk.Config.get();
    final var rich = new SbarcoUk.Spiaggia("rich", 99, 80, 8, 8, 50);
    final var far = new SbarcoUk.Spiaggia("far", 99, 10, 8, 0, 40);
    final var near = new SbarcoUk.Spiaggia("near", 99, 45, 8, 8, 20);
    final var few = new SbarcoUk.Spiaggia("few", 99, 0, 3, 8, 90);
    assertThat(SbarcoUk.scegli(List.of(rich, far, near, few), 75, c)).contains(near);
    assertThat(SbarcoUk.scegli(List.of(rich, far, few), 75, c)).contains(far);
    assertThat(SbarcoUk.scegli(List.of(rich, few), 75, c)).isEmpty();
  }

  @Test
  void troopsFirstThenTransportsThenBoth() {
    final var costs = java.util.Map.of("transport", 7, "infantry", 3, "artillery", 4, "armour", 6);
    final var turns = SbarcoUk.Config.get().acquisti();
    assertThat(SbarcoUk.spesa(29, 1, turns.get(1), costs)).isEqualTo(new SbarcoUk.Spesa(0, 6));
    assertThat(SbarcoUk.spesa(34, 1, turns.get(2), costs)).isEqualTo(new SbarcoUk.Spesa(3, 3));
    assertThat(SbarcoUk.spesa(28, 4, turns.get(3), costs)).isEqualTo(new SbarcoUk.Spesa(2, 3));
    assertThat(SbarcoUk.spesa(30, 0, turns.get(4), costs).trasporti()).isZero();
    // the ships of the last round only at home, the infantry in the far factory
    assertThat(SbarcoUk.ordini(turns.get(3), new SbarcoUk.Spesa(2, 3)))
        .allMatch(m -> "United Kingdom".equals(m.factory()));
    assertThat(SbarcoUk.ordini(turns.get(1), new SbarcoUk.Spesa(0, 6)))
        .anyMatch(m -> "Union of South Africa".equals(m.factory()) && m.minimum() == 3);
    round(1);
    assertThat(SbarcoUk.turno(data, player("British"))).isEmpty();
    on("sbarco_uk_r4");
    assertThat(SbarcoUk.turno(data, player("British"))).isPresent();
    assertThat(SbarcoUk.turno(data, player("Americans"))).isEmpty();
  }

  @Test
  void onlyTheFrenchPlanesCountForTheBritishBeach() {
    on("sbarco_uk_r4");
    atWar();
    data.performChange(
        ChangeFactory.addUnits(
            territory("United Kingdom"),
            java.util.stream.Stream.of("French", "British", "Americans")
                .flatMap(n -> create("fighter", 2, player(n)).stream())
                .toList()));
    assertThat(
            AereiSpiaggia.previsti(
                proData(player("British"), 4), calc(), territory("Normandy Bordeaux")))
        .isNotEmpty()
        .allMatch(u -> u.isOwnedBy(player("French")));
  }

  @Test
  void theUkLandsWhereTheBeachHoldsAndWaitsWhereItDoesNot() {
    on("sbarco_uk_r4");
    atWar();
    final GamePlayer uk = player("British");
    final GamePlayer ge = player("Germans");
    for (final Territory t : data.getMap().getTerritories()) {
      for (final String n : List.of("Germans", "Italians")) {
        final List<Unit> us = List.copyOf(t.getMatches(Matches.unitIsOwnedBy(player(n))));
        if (!us.isEmpty()) {
          data.performChange(ChangeFactory.removeUnits(t, us));
        }
      }
    }
    final Territory beach = territory("Normandy Bordeaux");
    data.performChange(ChangeFactory.removeUnits(beach, List.copyOf(beach.getUnits())));
    data.performChange(ChangeFactory.changeOwner(beach, ge));
    data.performChange(
        ChangeFactory.addUnits(territory("United Kingdom"), create("infantry", 20, uk)));
    data.performChange(
        ChangeFactory.addUnits(territory("110 Sea Zone"), create("transport", 4, uk)));
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any())).thenReturn(Optional.empty());
    final SbarcoConcentrato.Stato st = new SbarcoConcentrato.Stato();
    // before the round nothing
    assertThat(SbarcoUk.combattimento(proData(uk, 3), calc(), del, st)).isEmpty();
    final Set<Unit> moved = SbarcoUk.combattimento(proData(uk, 4), calc(), del, st);
    assertThat(moved).filteredOn(Matches.unitIsLand()).hasSizeGreaterThanOrEqualTo(4);
    assertThat(st.sbarchi).hasSize(1);
    // the landing is read as the ones of the USA: the preparation is over
    assertThat(SpiaggiaComune.preparaInglesi(data, uk)).isFalse();
  }

  @Test
  void theUkWaitsWhereNoBeachHolds() {
    on("sbarco_uk_r4");
    atWar();
    final GamePlayer uk = player("British");
    final GamePlayer ge = player("Germans");
    data.performChange(
        ChangeFactory.addUnits(territory("110 Sea Zone"), create("transport", 2, uk)));
    for (final String n : SbarcoUk.spiagge(data)) {
      data.performChange(ChangeFactory.addUnits(territory(n), create("infantry", 25, ge)));
    }
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any())).thenReturn(Optional.empty());
    assertThat(SbarcoUk.combattimento(proData(uk, 4), calc(), del, new SbarcoConcentrato.Stato()))
        .isEmpty();
    assertThat(SpiaggiaComune.preparaInglesi(data, uk)).isTrue();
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
