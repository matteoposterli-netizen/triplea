package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.ai.pro.ProAi;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.odds.calculator.SeededBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** STIMA DUE NEMICI: a British force in Normandy, the Germans in Paris, the Italians south. */
class StimaDueNemiciTest extends AbstractClientSettingTestCase {
  private static final String ON = "avanzata_massa,stima_due_nemici";

  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private final GamePlayer british = data.getPlayerList().getPlayerId("British");
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private final GamePlayer italians = data.getPlayerList().getPlayerId("Italians");
  private final Territory normandy = data.getMap().getTerritoryOrNull("Normandy Bordeaux");
  private @TempDir Path profile;
  private ProData proData;
  private ProOddsCalculator calc;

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
    own("France", germans);
    own("Southern France", italians);
    add("Normandy Bordeaux", 9, british);
    add("France", 9, germans);
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultAndInNoBox() {
    final StrategaInterruttori s = StrategaInterruttori.STIMA_DUE_NEMICI;
    assertThat(s.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(s);
    assertThat(AvanzataMassa.dueNemici(data, british)).isFalse();
  }

  @Test
  void italyWearsTheForceDownAndGermanyTakesThePlace() {
    add("Southern France", 9, italians);
    turn("avanzata_massa");
    final AvanzataMassa.Portata one = reach();
    assertThat(one.ondate()).isEmpty();
    final AvanzataMassa.Risposta single = answer(one);
    assertThat(single.ripresa()).isLessThan(50);
    assertThat(single.solaPiuForte()).isNull();

    turn(ON);
    final AvanzataMassa.Portata both = reach();
    assertThat(both.attaccanti()).hasSize(9);
    assertThat(both.ondate()).hasSize(2);
    // the turn order: Italy moves right after the British, Germany the round after
    assertThat(both.ondate().get(0).attaccanti()).allMatch(u -> u.isOwnedBy(italians));
    assertThat(both.ondate().get(1).attaccanti()).allMatch(u -> u.isOwnedBy(germans));
    final AvanzataMassa.Risposta two = answer(both);
    assertThat(two.ripresa()).isGreaterThan(80);
    assertThat(two.unita()).isEqualTo(18);
    assertThat(two.solaPiuForte().ripresa()).isLessThan(50);
  }

  @Test
  void theSecondEnemyNeverMakesTheAdvanceBolder() {
    // a weak Italy that throws its units away does not make the German retake dear
    add("Southern France", 3, italians);
    add("France", 8, germans);
    turn(ON);
    final AvanzataMassa.Portata both = reach();
    final AvanzataMassa.Risposta one = answer(both.unNemico());
    final AvanzataMassa.Risposta two = answer(both);
    assertThat(both.ondate()).hasSize(2);
    assertThat(two.ripresa()).isGreaterThanOrEqualTo(one.ripresa());
    assertThat(two.costo()).isLessThanOrEqualTo(one.costo());
  }

  @Test
  void aPlaceThatFallsToTwoEnemiesIsNotLeftOpen() {
    add("Southern France", 9, italians);
    data.performChange(
        ChangeFactory.changeOwner(data.getMap().getTerritoryOrNull("Holland Belgium"), germans));
    add("Holland Belgium", 1, germans);
    final Territory holland = data.getMap().getTerritoryOrNull("Holland Belgium");
    turn(ON + ",partenza_difesa");
    final Map<Unit, Route> force = new LinkedHashMap<>();
    normandy.getMatches(Matches.unitIsOwnedBy(british)).stream()
        .limit(7)
        .forEach(u -> force.put(u, new Route(normandy, holland)));
    final PartenzaDifesa.Esito e =
        PartenzaDifesa.attacco(
            proData, calc, holland, force, List.of(), AvanzataMassa.config(data, british));
    final JsonObject row = e.righe().get(0).getAsJsonObject();
    assertThat(row.get("ripresa_prima_due_nemici").getAsDouble()).isGreaterThan(50);
    assertThat(row.get("ripresa_prima").getAsDouble()).isLessThan(50);
    assertThat(row.get("esito").getAsString()).isNotEqualTo("non_reggeva");
  }

  @Test
  void withOneEnemyInReachNothingChanges() {
    turn("avanzata_massa");
    final AvanzataMassa.Risposta off = answer(reach());
    turn(ON);
    final AvanzataMassa.Portata p = reach();
    assertThat(p.ondate()).isEmpty();
    assertThat(answer(p)).isEqualTo(off);
  }

  private void turn(final String switches) {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", switches);
    data.getSequence().setRoundAndStep(7, "Combat Move", british);
    final ProPlusTuning tuning = new ProPlusTuning();
    proData = new ProData(false, tuning);
    tuning.attach(proData);
    proData.initializeSimulation(new ProAi("test", "test"), data, british);
    final SeededBattleCalculator battles = new SeededBattleCalculator(20261230L);
    battles.setGameData(data).join();
    calc = new ProOddsCalculator(battles);
  }

  private AvanzataMassa.Portata reach() {
    return AvanzataMassa.inPortata(proData, calc, normandy, Set.of());
  }

  private AvanzataMassa.Risposta answer(final AvanzataMassa.Portata p) {
    return AvanzataMassa.risposta(
        proData, calc, normandy, normandy.getMatches(Matches.unitIsOwnedBy(british)), p);
  }

  private void own(final String t, final GamePlayer p) {
    data.performChange(ChangeFactory.changeOwner(data.getMap().getTerritoryOrNull(t), p));
  }

  private void add(final String t, final int n, final GamePlayer p) {
    data.performChange(
        ChangeFactory.addUnits(
            data.getMap().getTerritoryOrNull(t),
            data.getUnitTypeList().getUnitTypeOrThrow("infantry").create(n, p)));
  }
}
