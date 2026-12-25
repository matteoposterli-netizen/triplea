package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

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
import games.strategy.triplea.odds.calculator.SeededBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * SPIAGGIA COMUNE and AEREI SULLA SPIAGGIA: off by default, the two dates, what the UK keeps at
 * home, the planes the USA count and the UK keeps for the beachhead.
 */
class SpiaggiaComuneTest extends AbstractClientSettingTestCase {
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
    for (final StrategaInterruttori s :
        List.of(
            StrategaInterruttori.SPIAGGIA_R5,
            StrategaInterruttori.SPIAGGIA_R6,
            StrategaInterruttori.AEREI_SPIAGGIA)) {
      assertThat(s.predefinito()).isFalse();
      assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(s);
    }
    round(3);
    assertThat(SpiaggiaComune.aspettaUsa(data, player("Americans"))).isFalse();
    assertThat(SpiaggiaComune.preparaInglesi(data, player("British"))).isFalse();
    assertThat(AereiSpiaggia.attiva(data, player("British"))).isFalse();
    assertThat(SpiaggiaComune.quotaInglese(data, player("British"), 50)).isEqualTo(50);
    assertThat(RegistroDecisioni.TIPI).contains(SpiaggiaComune.TIPO, AereiSpiaggia.TIPO);
    assertThat(RegistroDecisioni.MOTIVI)
        .contains(
            "SPIAGGIA_COMUNE_ATTESA",
            "SPIAGGIA_COMUNE_PREPARA",
            "AEREI_SPIAGGIA_RISERVA",
            "AEREI_SPIAGGIA_ATTERRATI",
            "AEREI_SPIAGGIA_NESSUNO");
    for (final String f : List.of("SpiaggiaComune", "AereiSpiaggia")) {
      final String src =
          Files.readString(
              Path.of("src/main/java/games/strategy/triplea/ai/proplus/" + f + ".java"),
              StandardCharsets.UTF_8);
      assertThat(src)
          .doesNotContain("Americans", "British\"", "French", "Germans", "London", "Normandy");
    }
  }

  @Test
  void theUsaWaitAndTheUkPreparesUntilTheDate() {
    on("spiaggia_r5");
    round(4);
    assertThat(SpiaggiaComune.aspettaUsa(data, player("Americans"))).isTrue();
    assertThat(SpiaggiaComune.aspettaUsa(data, player("British"))).isFalse();
    assertThat(SpiaggiaComune.preparaInglesi(data, player("British"))).isTrue();
    round(5);
    assertThat(SpiaggiaComune.aspettaUsa(data, player("Americans"))).isFalse();
    // the later date wins
    on("spiaggia_r5,spiaggia_r6");
    assertThat(SpiaggiaComune.aspettaUsa(data, player("Americans"))).isTrue();
    round(6);
    assertThat(SpiaggiaComune.aspettaUsa(data, player("Americans"))).isFalse();
  }

  @Test
  void theUkPreparesFromTheSecondRoundUntilTheAllyLandsOrTheDateIsOver() {
    final SpiaggiaComune.Config c = SpiaggiaComune.Config.get();
    assertThat(SpiaggiaComune.prepara(1, 5, false, c)).isFalse();
    assertThat(SpiaggiaComune.prepara(2, 5, false, c)).isTrue();
    assertThat(SpiaggiaComune.prepara(5, 5, true, c)).isFalse();
    assertThat(SpiaggiaComune.prepara(7, 5, false, c)).isTrue();
    assertThat(SpiaggiaComune.prepara(8, 5, false, c)).isFalse();
    assertThat(SpiaggiaComune.prepara(3, 0, false, c)).isFalse();
    // the larger share only until troops and transports are enough
    assertThat(SpiaggiaComune.quota(50, 4, 6, c)).isEqualTo(80);
    assertThat(SpiaggiaComune.quota(50, 12, 5, c)).isEqualTo(80);
    assertThat(SpiaggiaComune.quota(50, 12, 6, c)).isEqualTo(50);
  }

  @Test
  void theUkKeepsItsTroopsAndTransportsAtHome() {
    on("spiaggia_r6");
    atWar();
    final GamePlayer uk = player("British");
    data.performChange(
        ChangeFactory.addUnits(
            territory("109 Sea Zone"),
            data.getUnitTypeList().getUnitTypeOrThrow("transport").create(2, uk)));
    final ProData proData = proData(uk, 3);
    final SbarcoConcentrato.Stato st = new SbarcoConcentrato.Stato();
    final Set<Unit> kept = SpiaggiaComune.tenute(proData, calc(), st, null);
    assertThat(kept).filteredOn(Matches.unitIsSeaTransport()).hasSizeGreaterThanOrEqualTo(2);
    assertThat(kept)
        .containsAll(
            territory("United Kingdom")
                .getMatches(
                    Matches.unitIsOwnedBy(uk)
                        .and(
                            Matches.unitIsOfType(
                                data.getUnitTypeList().getUnitTypeOrThrow("infantry")))));
    assertThat(st.comuni).hasSameSizeAs(kept);
  }

  @Test
  void theFightersToBuy() {
    final AereiSpiaggia.Config c = AereiSpiaggia.Config.get();
    assertThat(AereiSpiaggia.daComprare(2, 24, 10, c)).isEqualTo(1);
    assertThat(AereiSpiaggia.daComprare(4, 24, 10, c)).isZero();
    assertThat(AereiSpiaggia.daComprare(9, 24, 10, c)).isZero();
    assertThat(AereiSpiaggia.daComprare(0, 9, 10, c)).isZero();
    assertThat(AereiSpiaggia.daComprare(0, 24, 0, c)).isZero();
  }

  @Test
  void theUsaCountTheAlliedPlanesAndTheUkKeepsTheFewestThatHold() {
    atWar();
    final GamePlayer us = player("Americans");
    final GamePlayer uk = player("British");
    final Territory beach = territory("Normandy Bordeaux");
    final Territory home = territory("United Kingdom");
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater() && t.anyUnitsMatch(Matches.unitIsOwnedBy(player("Germans")))) {
        data.performChange(
            ChangeFactory.removeUnits(t, t.getMatches(Matches.unitIsOwnedBy(player("Germans")))));
      }
    }
    data.performChange(ChangeFactory.changeOwner(beach, us));
    data.performChange(ChangeFactory.removeUnits(beach, List.copyOf(beach.getUnits())));
    data.performChange(ChangeFactory.addUnits(beach, create("infantry", 4, us)));
    data.performChange(ChangeFactory.addUnits(home, create("infantry", 20, uk)));
    data.performChange(ChangeFactory.addUnits(home, create("fighter", 6, uk)));
    data.performChange(
        ChangeFactory.addUnits(territory("France"), create("infantry", 8, player("Germans"))));
    data.performChange(ChangeFactory.changeOwner(territory("France"), player("Germans")));

    assertThat(AereiSpiaggia.previsti(proData(us, 5), calc(), beach)).isEmpty();
    assertThat(AereiSpiaggia.riserva(proData(uk, 5), calc(), Map.of())).isEmpty();
    on("aerei_spiaggia");
    assertThat(AereiSpiaggia.previsti(proData(us, 5), calc(), beach))
        .hasSizeGreaterThanOrEqualTo(6)
        .allMatch(u -> !u.isOwnedBy(us) && Matches.unitIsAir().test(u));
    // only for the nation that lands first
    assertThat(AereiSpiaggia.previsti(proData(uk, 5), calc(), beach)).isEmpty();
    assertThat(AereiSpiaggia.riserva(proData(uk, 5), calc(), Map.of()))
        .isNotEmpty()
        .hasSizeLessThan(6)
        .allMatch(u -> u.isOwnedBy(uk) && Matches.unitIsAir().test(u));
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
