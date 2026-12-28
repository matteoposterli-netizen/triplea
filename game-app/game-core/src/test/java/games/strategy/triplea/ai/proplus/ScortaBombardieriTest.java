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
import games.strategy.triplea.delegate.MoveDelegate;
import games.strategy.triplea.odds.calculator.SeededBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The fighters go where they can escort the bombers, and stay out of the other attacks. */
class ScortaBombardieriTest extends AbstractClientSettingTestCase {
  private static final long SEED = 20261227L;
  private static final String RAIDS = "bombardamento_germania";
  private static final String ON = RAIDS + ",scorta_bombardieri";
  private static final String TARGET = "Western Germany";
  private static final String BASE = "Normandy Bordeaux";

  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private final GamePlayer british = data.getPlayerList().getPlayerId("British");
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
    for (final String n : List.of("Americans", "British", "Germans")) {
      Stratega.registra(data, data.getPlayerList().getPlayerId(n));
    }
    if (!british.isAtWar(germans)) {
      data.performChange(
          ChangeFactory.relationshipChange(
              british,
              germans,
              data.getRelationshipTracker().getRelationshipType(british, germans),
              data.getRelationshipTypeList().getDefaultWarRelationship()));
    }
    // two interceptors, one own bomber and two own fighters at home, a base beside the target
    for (final Territory t : data.getMap().getTerritories()) {
      final List<Unit> planes =
          t.getUnits().stream()
              .filter(
                  u ->
                      (u.isOwnedBy(british) || t.getName().equals(TARGET))
                          && games.strategy.triplea.delegate.Matches.unitIsAir().test(u))
              .toList();
      data.performChange(ChangeFactory.removeUnits(t, planes));
    }
    add(TARGET, "fighter", 2, germans);
    add("United Kingdom", "bomber", 1, british);
    add("Scotland", "fighter", 2, british);
    data.performChange(
        ChangeFactory.removeUnits(territory(BASE), List.copyOf(territory(BASE).getUnits())));
    data.performChange(ChangeFactory.changeOwner(territory(BASE), british));
    add(BASE, "infantry", 60, british);
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInTheAlliesBoxAndOnlyWithTheRaids() {
    final StrategaInterruttori s = StrategaInterruttori.SCORTA_BOMBARDIERI;
    assertThat(s.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of(s.id())).contains(s);
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
    assertThat(Stratega.ASSE_CONSIGLIATO).doesNotContain(s);
    on(RAIDS);
    assertThat(ScortaBombardieri.attiva(data, british)).isFalse();
    assertThat(ScortaBombardieri.trattenute(proData())).isEmpty();
    on(ON);
    assertThat(ScortaBombardieri.attiva(data, british)).isTrue();
    assertThat(ScortaBombardieri.attiva(data, germans)).isFalse();
  }

  @Test
  void oneEscortForEachInterceptorAndNoneForARaidThatIsSkipped() {
    assertThat(ScortaBombardieri.voluti(1, 0, 3)).isZero();
    assertThat(ScortaBombardieri.voluti(0, 2, 3)).isZero();
    assertThat(ScortaBombardieri.voluti(1, 2, 3)).isEqualTo(2);
    assertThat(ScortaBombardieri.voluti(1, 2, 1)).isEqualTo(1);
    assertThat(ScortaBombardieri.voluti(1, 4, 2)).isZero();
  }

  @Test
  void theBombersGoFirstWhereTheFightersCoverThem() {
    final List<Set<Integer>> both = List.of(Set.of(0, 1), Set.of(0, 1));
    // the first target is worth more but has too many interceptors
    assertThat(
            ScortaBombardieri.ripartisci(
                both, List.of(Set.of(1), Set.of(0)), new int[] {20, 10}, 5.5, 3))
        .containsExactly(1, 1);
    // no room left at the covered one: the second bomber tries the other
    assertThat(
            ScortaBombardieri.ripartisci(
                both, List.of(Set.of(1), Set.of(0)), new int[] {20, 6}, 5.5, 3))
        .containsExactly(1, 0);
    // both covered, or none: the usual answer
    assertThat(
            ScortaBombardieri.ripartisci(both, List.of(Set.of(0, 1)), new int[] {20, 10}, 5.5, 3))
        .containsExactly(0, 0);
    assertThat(
            ScortaBombardieri.ripartisci(
                both, List.of(Set.of(), Set.of(0, 1)), new int[] {20, 10}, 5.5, 3))
        .containsExactly(0, 0);
  }

  @Test
  void theFightersFlyToTheBaseAndNextTurnAreKeptForTheRaid() {
    on(ON);
    final MoveDelegate del = nonCombat();
    final Set<Unit> held = ScortaBombardieri.basi(proData(), calc(), del, Set.of(), Set.of());
    assertThat(held).hasSize(2);
    // on land from which the target is reached with a way back, and that holds
    for (final Territory t : data.getMap().getTerritories()) {
      if (held.stream().anyMatch(t.getUnits()::contains)) {
        assertThat(t.getName()).isNotEqualTo("Scotland");
        assertThat(BombardamentoGermania.rischio(proData(), calc(), t)).isLessThan(30);
        assertThat(
                ScortaBombardieri.copre(
                    data,
                    t,
                    territory(TARGET),
                    ScortaBombardieri.ritorno(data, british, territory(TARGET)),
                    Portata.movimento(data, british, type("fighter"), t)))
            .isTrue();
      }
    }
    del.end();
    data.getSequence().setRoundAndStep(7, "Combat Move", british);
    assertThat(ScortaBombardieri.trattenute(proData())).containsExactlyInAnyOrderElementsOf(held);
    assertThat(ScortaBombardieri.tenuto(data, british, held.iterator().next())).isTrue();
  }

  @Test
  void noFighterLeavesForABaseThatDoesNotHoldNorOneThatDefendsABeach() {
    on(ON);
    final Set<Unit> fighters = Set.copyOf(BombardamentoGermania.proprie(data, british, "fighter"));
    final MoveDelegate del = nonCombat();
    ScortaBombardieri.basi(proData(), calc(), del, Set.of(), fighters);
    assertThat(territory("Scotland").getUnits()).containsAll(fighters);
    add(TARGET, "bomber", 60, germans);
    assertThat(ScortaBombardieri.basi(proData(), calc(), del, Set.of(), Set.of())).isEmpty();
    del.end();
  }

  // ================================================================================== helpers

  private void add(final String t, final String type, final int n, final GamePlayer owner) {
    data.performChange(
        ChangeFactory.addUnits(
            territory(t), data.getUnitTypeList().getUnitTypeOrThrow(type).create(n, owner)));
  }

  private games.strategy.engine.data.UnitType type(final String n) {
    return data.getUnitTypeList().getUnitTypeOrThrow(n);
  }

  private Territory territory(final String n) {
    return data.getMap().getTerritoryOrThrow(n);
  }

  private void on(final String switches) {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", switches);
  }

  private MoveDelegate nonCombat() {
    final IDelegateBridge bridge = newDelegateBridge(british);
    advanceToStep(bridge, "britishNonCombatMove");
    final MoveDelegate del = (MoveDelegate) data.getMoveDelegate();
    del.setDelegateBridgeAndPlayer(bridge);
    del.start();
    data.getSequence().setRoundAndStep(6, "Non Combat Move", british);
    return del;
  }

  private ProData proData() {
    final ProPlusTuning plus = new ProPlusTuning();
    final ProData proData = new ProData(false, plus);
    plus.attach(proData);
    proData.initializeSimulation(
        new TestAi(british.getName(), proData, new SeededBattleCalculator(SEED)), data, british);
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
      calculator.setGameData(data);
    }
  }
}
