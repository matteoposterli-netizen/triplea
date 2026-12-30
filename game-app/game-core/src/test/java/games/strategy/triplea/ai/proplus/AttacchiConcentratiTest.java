package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.ai.pro.AbstractProAi;
import games.strategy.triplea.ai.pro.ProAttackWorth;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.ProTuning;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.proplus.AttacchiConcentrati.Config;
import games.strategy.triplea.ai.proplus.AttacchiConcentrati.Partenza;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.odds.calculator.SeededBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ATTACCHI CONCENTRATI: an American force in Normandy, the Axis around it. */
class AttacchiConcentratiTest extends AbstractClientSettingTestCase {
  private static final String FORCE = "Normandy Bordeaux";
  private static final String NEXT = "Southern France";

  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private final GamePlayer americans = data.getPlayerList().getPlayerId("Americans");
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private final ProPlusTuning tuning = new ProPlusTuning();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
    Stratega.registra(data, americans);
    Stratega.registra(data, player("British"));
    for (final Territory t : data.getMap().getTerritories()) {
      final List<Unit> units = t.getMatches(Matches.unitIsNotInfrastructure());
      if (!units.isEmpty()) {
        data.performChange(ChangeFactory.removeUnits(t, units));
      }
    }
    own(FORCE, americans);
    own(NEXT, germans);
    own("France", germans);
    data.getSequence().setRoundAndStep(7, "Combat Move", americans);
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInTheAlliesBoxAndOnlyForTheTwoWesternNations() {
    final StrategaInterruttori s = StrategaInterruttori.ATTACCHI_CONCENTRATI;
    assertThat(s.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
    assertThat(Stratega.ASSE_CONSIGLIATO).doesNotContain(s);
    assertThat(AttacchiConcentrati.attiva(data, americans)).isFalse();
    accendi();
    assertThat(AttacchiConcentrati.attiva(data, americans)).isTrue();
    assertThat(AttacchiConcentrati.attiva(data, player("British"))).isTrue();
    assertThat(AttacchiConcentrati.attiva(data, player("Russians"))).isFalse();
    assertThat(AttacchiConcentrati.attiva(data, germans)).isFalse();
  }

  @Test
  void aDetachmentIsSmallAndLeavesMostOfAForceBehind() {
    final Config c = Config.get();
    assertThat(AttacchiConcentrati.distacco(List.of(new Partenza(3, 10)), c)).isTrue();
    assertThat(AttacchiConcentrati.distacco(List.of(new Partenza(7, 20)), c)).isFalse();
    assertThat(AttacchiConcentrati.distacco(List.of(new Partenza(3, 7)), c)).isFalse();
    assertThat(AttacchiConcentrati.distacco(List.of(new Partenza(5, 10)), c)).isFalse();
    assertThat(AttacchiConcentrati.distacco(List.of(), c)).isFalse();
  }

  @Test
  void theSmallDetachmentIsDroppedOnlyWhenTheEnemyTakesThePlaceBack() {
    accendi();
    final List<Unit> force = add(FORCE, "infantry", 10);
    final ProData proData = proData();
    final ProTerritory attack = attack(proData, NEXT, force.subList(0, 3));
    assertThat(tuning.dropsWeakAttack(proData, attack, worth(attack, 95, 90)))
        .contains(AttacchiConcentrati.DISTACCO);
    assertThat(tuning.dropsWeakAttack(proData, attack, worth(attack, 95, 20))).isEmpty();
    assertThat(tuning.dropsWeakAttack(proData, attack, worth(attack, 95, Double.NaN))).isEmpty();
  }

  @Test
  void theRegisterKnowsBothRows() {
    assertThat(RegistroDecisioni.TIPI).contains(AttacchiConcentrati.TIPO);
    assertThat(RegistroDecisioni.MOTIVI).contains("LOGORAMENTO_FERMATO", "DISTACCO_FERMATO");
  }

  @Test
  void aCapitalAndABigAttackAreLeftToHard() {
    accendi();
    final List<Unit> force = add(FORCE, "infantry", 16);
    final ProData proData = proData();
    final ProTerritory paris = attack(proData, "France", force.subList(0, 3));
    assertThat(tuning.dropsWeakAttack(proData, paris, worth(paris, 95, 90))).isEmpty();
    final ProTerritory big = attack(proData, NEXT, force.subList(0, 7));
    assertThat(tuning.dropsWeakAttack(proData, big, worth(big, 95, 90))).isEmpty();
  }

  @Test
  void aVictoryCityMayBeTakenBackByADetachment() {
    accendi();
    own("Egypt", germans);
    final List<Unit> force = add("Anglo Egyptian Sudan", "infantry", 15);
    final ProData proData = proData();
    final ProTerritory cairo = attack(proData, "Egypt", force.subList(0, 6));
    assertThat(AttacchiConcentrati.cittaChiave(territory("Egypt"))).isTrue();
    assertThat(AttacchiConcentrati.cittaChiave(territory(NEXT))).isFalse();
    assertThat(tuning.dropsWeakAttack(proData, cairo, worth(cairo, 97, 100))).isEmpty();
  }

  @Test
  void theHopelessStrafeIsDroppedWhateverItsSizeAndTheWonOneIsNot() {
    accendi();
    final List<Unit> force = add(FORCE, "infantry", 16);
    final ProData proData = proData();
    final ProTerritory paris = attack(proData, "France", force);
    paris.setStrafing(true);
    assertThat(tuning.dropsWeakAttack(proData, paris, worth(paris, 0, 90)))
        .contains(AttacchiConcentrati.LOGORAMENTO);
    assertThat(tuning.dropsWeakAttack(proData, paris, worth(paris, 80, 90))).isEmpty();
    final ProTerritory empty = attack(proData, "France", List.of());
    empty.setStrafing(true);
    assertThat(tuning.dropsWeakAttack(proData, empty, worth(empty, 0, 90))).isEmpty();
  }

  @Test
  void switchedOffAndForHardNothingChanges() {
    final List<Unit> force = add(FORCE, "infantry", 10);
    final ProData proData = proData();
    final ProTerritory attack = attack(proData, NEXT, force.subList(0, 3));
    attack.setStrafing(true);
    assertThat(tuning.dropsWeakAttack(proData, attack, worth(attack, 0, 90))).isEmpty();
    accendi();
    assertThat(ProTuning.DEFAULT.dropsWeakAttack(proData, attack, worth(attack, 0, 90))).isEmpty();
  }

  private void accendi() {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "attacchi_concentrati");
  }

  private ProTerritory attack(final ProData proData, final String to, final List<Unit> units) {
    final ProTerritory t = new ProTerritory(territory(to), proData);
    t.addUnits(units);
    return t;
  }

  private static ProAttackWorth worth(final ProTerritory t, final double win, final double back) {
    return new ProAttackWorth(
        t.getTerritory(), win, true, false, false, back < 50, back, 3, 5, 2, 5, false);
  }

  private ProData proData() {
    final ProData proData = new ProData(false, tuning);
    tuning.attach(proData);
    proData.initializeSimulation(
        new TestAi(proData, new SeededBattleCalculator(20261230L)), data, americans);
    return proData;
  }

  private GamePlayer player(final String name) {
    return data.getPlayerList().getPlayerId(name);
  }

  private Territory territory(final String name) {
    return data.getMap().getTerritoryOrThrow(name);
  }

  private void own(final String territory, final GamePlayer player) {
    data.performChange(ChangeFactory.changeOwner(territory(territory), player));
  }

  private List<Unit> add(final String territory, final String type, final int count) {
    final List<Unit> units =
        data.getUnitTypeList().getUnitTypeOrThrow(type).create(count, americans);
    data.performChange(ChangeFactory.addUnits(territory(territory), units));
    return units;
  }

  private static final class TestAi extends AbstractProAi {
    TestAi(final ProData proData, final SeededBattleCalculator calculator) {
      super("Americans", calculator, proData, ProPlusAi.PLAYER_LABEL);
    }

    @Override
    protected void prepareData(final GameData gameData) {}
  }
}
