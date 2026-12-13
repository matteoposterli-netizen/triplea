package games.strategy.triplea.ai.pro;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.data.ProOtherMoveOptions;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.proplus.Ablazione;
import games.strategy.triplea.ai.proplus.ProPlusAi;
import games.strategy.triplea.ai.proplus.ProPlusTuning;
import games.strategy.triplea.ai.proplus.Stratega;
import games.strategy.triplea.ai.proplus.StrategaInterruttori;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.odds.calculator.SeededBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Fix "non combattenti soli" (Matteo's game of 12/12: 3 Italian AA guns alone in Belarus next to
 * Russian armies). Global 1940 (same unit as Europe 1940: the AA gun has defense 0 and is not
 * infrastructure). A German AA gun in Poland, which a Russian land attack can reach.
 */
class NonCombattentiAlSicuroTest extends AbstractClientSettingTestCase {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;
  private GamePlayer germans;
  private Territory poland;
  private Territory germany;
  private Unit aa;
  private ProData proData;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
    germans = data.getPlayerList().getPlayerId("Germans");
    poland = data.getMap().getTerritoryOrNull("Poland");
    germany = data.getMap().getTerritoryOrNull("Germany");
    aa = data.getUnitTypeList().getUnitTypeOrThrow("aaGun").create(1, germans).get(0);
    poland.getUnitCollection().add(aa);
    data.getSequence().setRoundAndStep(1, "Non Combat Move", germans);
    proData = new ProData(false, ProTuning.DEFAULT);
    final SeededBattleCalculator calculator = new SeededBattleCalculator(1L);
    proData.initializeSimulation(
        new AbstractProAi("Germans", calculator, proData, ProPlusAi.PLAYER_LABEL) {
          @Override
          protected void prepareData(final GameData gameData) {}
        },
        data,
        germans);
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void theAaGunIsANonCombatantTheInfantryIsNot() {
    assertThat(ProNonCombatantGuard.nonCombatant(germans).test(aa)).isTrue();
    final Unit infantry = germanInfantry();
    assertThat(ProNonCombatantGuard.nonCombatant(germans).test(infantry)).isFalse();
    assertThat(ProNonCombatantGuard.fights(infantry)).isTrue();
    assertThat(ProNonCombatantGuard.fights(aa)).isFalse();
  }

  @Test
  void anAaGunAloneUnderALandThreatMovesToTheDefendedTerritory() {
    final Map<Territory, ProTerritory> moveMap = moveMap();
    moveMap.get(germany).addUnit(germanInfantry());
    final Map<Unit, Set<Territory>> unassigned = new HashMap<>();
    unassigned.put(aa, Set.of(poland, germany));

    final List<ProNonCombatantGuard.Move> moves =
        ProNonCombatantGuard.apply(
            proData, false, options(), moveMap, unassigned, russianThreatOn(poland));

    assertThat(moves).hasSize(1);
    assertThat(moves.get(0).from()).isEqualTo(poland);
    assertThat(moves.get(0).to()).isEqualTo(germany);
    assertThat(moveMap.get(germany).getUnits()).contains(aa);
    assertThat(unassigned).doesNotContainKey(aa);
  }

  @Test
  void anAaGunWithAUnitAbleToFightStays() {
    final Map<Territory, ProTerritory> moveMap = moveMap();
    moveMap.get(poland).addUnit(germanInfantry());
    moveMap.get(germany).addUnit(germanInfantry());

    final List<ProNonCombatantGuard.Move> moves =
        ProNonCombatantGuard.apply(
            proData, false, options(), moveMap, new HashMap<>(), russianThreatOn(poland));

    assertThat(moves).isEmpty();
  }

  @Test
  void anAaGunAloneWithoutThreatStays() {
    final Map<Territory, ProTerritory> moveMap = moveMap();
    moveMap.get(germany).addUnit(germanInfantry());

    final List<ProNonCombatantGuard.Move> moves =
        ProNonCombatantGuard.apply(
            proData, false, options(), moveMap, new HashMap<>(), new ProOtherMoveOptions());

    assertThat(moves).isEmpty();
  }

  @Test
  void anAaGunAssignedToAThreatenedEmptyTerritoryStaysHomeInstead() {
    // Hard sends the AA gun from Germany (defended) to Poland, alone: it stays in Germany
    poland.getUnitCollection().remove(aa);
    germany.getUnitCollection().add(aa);
    proData.initializeSimulation(proData.getProAi(), data, germans);
    final Map<Territory, ProTerritory> moveMap = moveMap();
    moveMap.get(poland).addUnit(aa);
    moveMap.get(germany).addUnit(germanInfantry());

    final List<ProNonCombatantGuard.Move> moves =
        ProNonCombatantGuard.apply(
            proData, false, options(), moveMap, new HashMap<>(), russianThreatOn(poland));

    assertThat(moves).hasSize(1);
    assertThat(moves.get(0).to()).isEqualTo(germany);
    assertThat(moveMap.get(poland).getUnits()).doesNotContain(aa);
  }

  @Test
  void noSafeTerritoryInReachTheGunStays() {
    final Map<Territory, ProTerritory> moveMap = moveMap();
    // Germany has no unit able to fight and is threatened too
    final ProOtherMoveOptions threat = russianThreatOn(poland, germany);

    final List<ProNonCombatantGuard.Move> moves =
        ProNonCombatantGuard.apply(proData, false, options(), moveMap, new HashMap<>(), threat);

    assertThat(moves).isEmpty();
  }

  @Test
  void theSwitchIsOnByDefaultForTheStrategistsNationsAlsoNudoAndHardNever() {
    assertThat(StrategaInterruttori.NON_COMBATTENTI_AL_SICURO.predefinito()).isTrue();
    assertThat(StrategaInterruttori.of("non_combattenti_al_sicuro"))
        .contains(StrategaInterruttori.NON_COMBATTENTI_AL_SICURO);
    assertThat(ProTuning.DEFAULT.protectsNonCombatants(proData)).isFalse();

    final ProPlusTuning plus = new ProPlusTuning();
    final ProData plusData = new ProData(false, plus);
    plus.attach(plusData);
    plusData.initializeSimulation(proData.getProAi(), data, germans);
    // plain "Pro+ (AI)": not a strategist's nation
    assertThat(plus.protectsNonCombatants(plusData)).isFalse();

    Stratega.registra(data, germans);
    assertThat(plus.protectsNonCombatants(plusData)).isTrue();
    Ablazione.set(data.getProperties(), "Axis", Ablazione.NUDO);
    assertThat(plus.protectsNonCombatants(plusData)).isTrue();
    StrategaInterruttori.set(data.getProperties(), "Axis", "non_combattenti_al_sicuro");
    assertThat(plus.protectsNonCombatants(plusData)).isFalse();
  }

  /**
   * Reproduction on a real save (only with the environment variable {@code PROPLUS_SALVATAGGIO} =
   * path of a .tsvg; {@code PROPLUS_SALVATAGGIO_NAZIONI} = nations, default Germans,Italians): the
   * non-combat move of each nation from the saved position, switch off (Hard's moves) and on;
   * printed: the own AA guns (defense 0) that end in a territory with no unit able to fight and an
   * enemy land unit at most 2 territories away.
   */
  @Test
  void reproductionOnASave() {
    final String path = System.getenv("PROPLUS_SALVATAGGIO");
    org.junit.jupiter.api.Assumptions.assumeTrue(path != null && !path.isBlank());
    final String nations =
        java.util.Objects.requireNonNullElse(
            System.getenv("PROPLUS_SALVATAGGIO_NAZIONI"), "Germans,Italians");
    for (final String nation : nations.split(",")) {
      for (final boolean on : List.of(false, true)) {
        final List<String> alone = new java.util.ArrayList<>();
        int round = 0;
        for (int run = 0; run < 3; run++) {
          // a fresh copy of the save every run: the simulated move changes the sequence
          final GameData save =
              games.strategy.engine.framework.GameDataManager.loadGame(Path.of(path)).orElseThrow();
          round = save.getSequence().getRound();
          final GamePlayer player = save.getPlayerList().getPlayerId(nation);
          Stratega.registra(save, player);
          final String alliance =
              games.strategy.triplea.ai.proplus.ProPlusSettings.allianceOf(save, player)
                  .orElseThrow();
          StrategaInterruttori.set(
              save.getProperties(), alliance, on ? "" : "non_combattenti_al_sicuro");
          alone.add(aloneAfterNonCombat(save, player));
        }
        System.out.println(
            "RIPRODUZIONE "
                + nation
                + " round "
                + round
                + " interruttore "
                + (on ? "ACCESO" : "spento")
                + ": "
                + alone);
      }
    }
  }

  /** One non-combat move of {@code player} on {@code save}: the AA guns left alone under threat. */
  private static String aloneAfterNonCombat(final GameData save, final GamePlayer player) {
    final ProPlusTuning plus = new ProPlusTuning();
    final ProData pd = new ProData(false, plus);
    plus.attach(pd);
    final SeededBattleCalculator calculator = new SeededBattleCalculator(20261212L);
    final AbstractProAi ai =
        new AbstractProAi(player.getName(), calculator, pd, ProPlusAi.PLAYER_LABEL) {
          @Override
          protected void prepareData(final GameData gameData) {
            calculator.setGameData(gameData).join();
          }
        };
    save.getSequence().setRoundAndStep(save.getSequence().getRound(), "Non Combat Move", player);
    pd.initializeSimulation(ai, save, player);
    calculator.setGameData(save).join();
    final Map<Unit, Territory> end = new HashMap<>();
    final games.strategy.triplea.delegate.remote.IMoveDelegate moveDel =
        org.mockito.Mockito.mock(games.strategy.triplea.delegate.remote.IMoveDelegate.class);
    org.mockito.Mockito.when(moveDel.performMove(org.mockito.ArgumentMatchers.any()))
        .thenAnswer(
            invocation -> {
              final games.strategy.engine.data.MoveDescription move = invocation.getArgument(0);
              move.getUnits().forEach(u -> end.put(u, move.getRoute().getEnd()));
              return java.util.Optional.empty();
            });
    new ProNonCombatMoveAi(ai).doNonCombatMove(null, null, moveDel);
    final Map<Territory, List<Unit>> finalUnits = new HashMap<>();
    for (final Territory t : save.getMap().getTerritories()) {
      for (final Unit u : t.getUnitCollection().getUnits()) {
        finalUnits.computeIfAbsent(end.getOrDefault(u, t), k -> new java.util.ArrayList<>()).add(u);
      }
    }
    final List<String> result = new java.util.ArrayList<>();
    finalUnits.forEach(
        (t, units) -> {
          if (t.isWater()) {
            return;
          }
          final long aaGuns =
              units.stream()
                  .filter(Matches.unitIsOwnedBy(player))
                  .filter(Matches.unitIsAaForAnything())
                  .count();
          if (aaGuns == 0 || units.stream().anyMatch(ProNonCombatantGuard::fights)) {
            return;
          }
          final boolean threatened =
              save.getMap().getNeighbors(t, 2).stream()
                  .filter(n -> !n.isWater())
                  .anyMatch(
                      n ->
                          n.getUnitCollection().getUnits().stream()
                              .anyMatch(
                                  Matches.unitIsLand()
                                      .and(Matches.unitIsNotInfrastructure())
                                      .and(Matches.enemyUnit(player))));
          if (threatened) {
            result.add(t.getName() + " " + aaGuns + " AA");
          }
        });
    java.util.Collections.sort(result);
    return result.toString();
  }

  private Map<Territory, ProTerritory> moveMap() {
    final Map<Territory, ProTerritory> moveMap = new LinkedHashMap<>();
    for (final Territory t : List.of(poland, germany)) {
      final ProTerritory pt = new ProTerritory(t, proData);
      pt.setValue(t.equals(germany) ? 10 : 5);
      moveMap.put(t, pt);
    }
    return moveMap;
  }

  private Map<Unit, Set<Territory>> options() {
    final Map<Unit, Set<Territory>> options = new LinkedHashMap<>();
    options.put(aa, new LinkedHashSet<>(List.of(poland, germany)));
    return options;
  }

  private Unit germanInfantry() {
    return germany.getUnitCollection().getUnits().stream()
        .filter(Matches.unitIsOwnedBy(germans))
        .filter(u -> u.getType().getName().equals("infantry"))
        .findFirst()
        .orElseThrow();
  }

  private ProOtherMoveOptions russianThreatOn(final Territory... targets) {
    final GamePlayer russians = data.getPlayerList().getPlayerId("Russians");
    final Unit russianInfantry =
        data.getMap().getTerritoryOrNull("Russia").getUnitCollection().getUnits().stream()
            .filter(Matches.unitIsOwnedBy(russians))
            .filter(Matches.unitIsLand())
            .findFirst()
            .orElseThrow();
    final Map<Territory, ProTerritory> enemy = new HashMap<>();
    for (final Territory t : targets) {
      final ProTerritory pt = new ProTerritory(t, proData);
      pt.getMaxUnits().add(russianInfantry);
      enemy.put(t, pt);
    }
    return new ProOtherMoveOptions(List.of(enemy), germans, true);
  }
}
